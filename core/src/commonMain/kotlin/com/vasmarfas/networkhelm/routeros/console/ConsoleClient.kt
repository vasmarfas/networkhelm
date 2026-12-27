package com.vasmarfas.networkhelm.routeros.console

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.routeros.api.ApiConnectionClosedException
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.api.ApiReply
import com.vasmarfas.networkhelm.routeros.api.ApiResult
import com.vasmarfas.networkhelm.routeros.api.ApiTrapException
import com.vasmarfas.networkhelm.routeros.api.BigTables
import com.vasmarfas.networkhelm.routeros.api.RouterOsClient
import com.vasmarfas.networkhelm.routeros.api.RouterOsLink
import com.vasmarfas.networkhelm.routeros.api.TableProgress
import com.vasmarfas.networkhelm.routeros.api.outliving
import com.vasmarfas.networkhelm.routeros.api.rounds
import com.vasmarfas.networkhelm.session.SafeMode
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlin.random.Random

private val BOOLEAN = Regex("invalid value of (\\S+), must be either yes or no")
private val REFUSAL = Regex("^(?:bad (?:parameter|command name)|input does not match any value of) (\\S+)")
private const val UNKNOWN_FIELD = "input does not match any value of value-name"
internal const val LINE_LIMIT = 16_000

// RouterOS 6 redraws the line after every key, so a line of n characters costs about n squared
private const val CLASSIC_LINE_LIMIT = 2_500
private const val ROUND_MILLIS = 1_000L
private const val LONGEST_WAIT_MILLIS = 30_000L
private const val SHARED_MOST = 40
private const val CRASHED = "Console has crashed"

// numbers under a scale of which the schema says nothing
private val SCALES = mapOf(
    "/queue/tree" to mapOf("bucket-size" to 1_000),
    "/routing/stats/memory" to mapOf("object-size" to 1_000, "page-slack" to 1_000),
    "/tool/netwatch" to mapOf("loss-percent" to 10),
)

// the figures of a command that the console writes as whole numbers under a scale and the API as decimal ones
private val FIGURES = mapOf(
    "/tool/profile" to mapOf("usage" to 10),
    "/tool/sniffer/quick" to mapOf("time" to 1_000_000),
    "/tool/traceroute" to listOf("last", "avg", "best", "worst", "std-dev", "loss").associateWith { 10 },
)
private const val NO_ANSWER = "4294967295"

// every console is a login of its own, and a server of RADIUS may count them against the sessions it allows an account
const val CONSOLES = 4

class ConsoleClient internal constructor(
    private val size: Int = CONSOLES,
    internal val dialect: Dialect = Dialect.Serialize,
    private val encoding: ApiEncoding = ApiEncoding.Utf8,
    private val alive: () -> Boolean = { true },
    first: ConsoleTerminal? = null,
    shortPages: Boolean = false,
    private val open: suspend () -> ShellChannel,
) : RouterOsClient {
    private val slots = Channel<ConsoleTerminal?>(size, onUndeliveredElement = ::returned).also { pool ->
        pool.trySend(first)
        repeat(size - 1) { pool.trySend(null) }
    }

    private val yesNo = MutableStateFlow(setOf("disabled"))

    // the decimal numbers of each menu by their scale, as the schema of the menu tells them
    private val scales = MutableStateFlow(emptyMap<String, Map<String, Int>>())

    // the switches of each menu and command, as the schema tells them
    private val switches = MutableStateFlow(emptyMap<String, Set<String>>())

    // the states of the rows of each menu that this router prints only by their names
    private val states = MutableStateFlow(emptyMap<String, Set<String>>())

    // a settings menu has no rows to find, and an advertised route found gives nothing but its id
    private val refused = MutableStateFlow(
        if (dialect == Dialect.Classic) {
            listOf("/system resource", "/system identity", "/system clock", "/system license", "/system device-mode", "/system package update", "/ip dns", ADVERTISEMENTS).associateWith { setOf(FIND) }
        } else emptyMap(),
    )
    private val tables = BigTables(earlyPreview = dialect == Dialect.Classic, shortPages = shortPages && dialect == Dialect.Classic)
    private val link = MutableStateFlow(LinkState.Up)
    private val expired = MutableStateFlow(first?.expired == true)

    // Safe Mode is bound to the session that took it, so one console, kept out of the pool, makes every change
    private val held = MutableStateFlow<ConsoleTerminal?>(null)
    private val heldLine = Mutex()
    private val mode = Mutex()
    private val heavyLine = Mutex()

    private class Shared(val call: ConsoleCall) {
        val answer = CompletableDeferred<Answer?>()
    }

    private val sharing = Mutex()
    private val waiting = ArrayList<Shared>()
    private var leaders = 0
    private val separator = "rds" + Random.nextInt(1 shl 30).toString(36)
    private val joint = "; :put \"$separator\"; "
    private val limit = if (dialect == Dialect.Classic) CLASSIC_LINE_LIMIT else LINE_LIMIT

    override val status: Flow<LinkState> = link.asStateFlow()

    override val passwordExpired: Boolean get() = expired.value

    override val safeMode: SafeMode = object : SafeMode {
        override val active: Flow<Boolean> = held.map { it != null }

        override val actions: Flow<Int> = flow {
            while (true) {
                emit(if (held.value == null) 0 else undoable())
                delay(ROUND_MILLIS)
            }
        }

        override suspend fun enter(): Boolean = mode.withLock {
            if (held.value != null) return@withLock true
            // a heavy line counts the consoles it takes by the mode, so none starts while a console has left the pool and does not hold the mode yet
            heavyLine.withLock {
                val console = acquire()
                val taken = try {
                    console.safe()
                } catch (e: Throwable) {
                    release(console, false)
                    throw e
                }
                // a busy console takes the Ctrl+X later, and what went into it then would be rolled back when it is closed
                if (taken) held.value = console else release(console, false)
                taken
            }
        }

        // the console leaves the mode under the line of its changes: one that waited for the line finds the mode left and goes to the pool
        override suspend fun commit() = mode.withLock {
            val console = held.value ?: return@withLock
            heldLine.withLock {
                var released = false
                try {
                    console.safe()
                    released = true
                } finally {
                    held.value = null
                    release(console, released)
                }
            }
        }

        override suspend fun rollback() = mode.withLock {
            val console = held.value ?: return@withLock
            heldLine.withLock {
                held.value = null
                release(console, false)
            }
        }
    }

    override suspend fun call(words: List<String>): ApiResult = read(words, null)

    internal suspend fun comments(line: String, changes: Boolean): String {
        val answer = run(ConsoleCall(line, Reply.Text, changes = changes, quick = !changes && dialect == Dialect.Classic))
        if (!answer.ok) throw trap(answer.text)
        return answer.text.trim()
    }

    override fun printTakes(menu: MenuPath, words: Collection<String>) {
        if ("as-value" !in words) return
        val key = "/" + menu.segments.joinToString("/")
        refused.update { it + (key to it[key].orEmpty() + VIEW_WORDS.filter { word -> word !in words }) }
    }

    override suspend fun table(words: List<String>, progress: TableProgress): List<Map<String, String>> = read(words, progress).rows

    private suspend fun read(words: List<String>, progress: TableProgress?): ApiResult {
        val call = translate(words)
        if (dialect == Dialect.Classic && (call.menu == "/ip service" || call.menu == "/system package")) return whole(words)
        val menu = call.menu?.takeIf { call.reply != Reply.Count && portionable(it) }
        return tables.read(words, menu, progress, { whole(it) }, { whole(words, heavy = true).rows }) { part -> whole(words, part).rows.takeIf { portionable(menu.orEmpty()) } }
    }

    private fun portionable(menu: String) = refused.value[menu].orEmpty().none { it == FIND || it == FROM }

    private suspend fun whole(words: List<String>, portion: IntRange? = null, heavy: Boolean = false): ApiResult {
        var call = translate(words, portion)
        var answer = run(call, heavy)
        if (CRASHED in answer.text && !call.changes) answer = run(call, heavy)
        // the router names one refused flag at a time, and a copy of a wireless security profile sends four
        while (!answer.ok) {
            val name = BOOLEAN.find(answer.text)?.groupValues?.get(1)
            if (name == null || name in yesNo.value || words.none { it == "=$name=true" || it == "=$name=false" }) break
            yesNo.update { it + name }
            call = translate(words, portion)
            answer = run(call, heavy)
        }
        // the older consoles describe no menu: the line stops at the sign of fib=yes, where the word takes no value
        while (!answer.ok && answer.word?.endsWith('=') == true) {
            val name = answer.word.orEmpty().dropLast(1)
            val menu = words.first().substringBeforeLast('/')
            if (name in switches.value[menu].orEmpty()) break
            switches.update { it + (menu to it[menu].orEmpty() + name) }
            call = translate(words, portion)
            answer = run(call, heavy)
        }
        while (!answer.ok) {
            val last = answer.text.substringAfterLast('\n')
            val menu = call.menu
            val stopped = REFUSAL.find(last)?.groupValues?.get(1) ?: answer.word
            // a field of the proplist this version lacks refuses the proplist: RouterOS 7.17 has no available in /system/package
            val word = if (PROPLIST in call.offered && (UNKNOWN_FIELD in last || stopped?.split(',')?.any { it in call.proplist } == true)) PROPLIST else stopped
            call = when {
                menu != null && word != null && word in call.offered -> {
                    refused.update { it + (menu to it[menu].orEmpty() + word) }
                    translate(words, portion)
                }
                stopped == AS_VALUE -> call.fallback ?: if (dialect == Dialect.Classic) throw unavailable(words.first().substringAfterLast('/')) else break
                else -> break
            }
            answer = run(call, heavy)
        }
        if (!answer.ok) {
            val refusal = trap(answer.text.ifBlank { "the console gave no answer" })
            if (!call.probe) throw refusal
            val said = probed(refusal.message.orEmpty())
            val command = refusal.category in 0..1 && !said.startsWith("no such") && call.fallback?.let { trap(run(it).text).category } == 0
            throw trap(if (command) "no such command" else said)
        }
        return result(call, answer.text)
    }

    private fun translate(words: List<String>, portion: IntRange? = null) = try {
        when (dialect) {
            Dialect.Serialize -> consoleCall(words, yesNo.value, refused.value, encoding, portion, switches.value, states.value)
            Dialect.Classic -> classicCall(words, yesNo.value, refused.value, encoding, portion, switches.value)
        }
    } catch (e: IllegalArgumentException) {
        throw DeviceException(ErrorCategory.ArgumentValue, e.message.orEmpty(), e)
    }

    override fun command(words: List<String>, sent: CompletableDeferred<Unit>?): Flow<ApiReply> = flow {
        if (words.first().endsWith("/listen")) throw ApiTrapException(null, "listen is not available over the console")
        sent?.complete(Unit)
        val stream = rounds(words) { asked -> call(asked).rows.map { figures(words.first(), it) } }
        if (stream == null) call(words).rows.forEach { emit(ApiReply("!re", it, null)) } else emitAll(stream)
    }

    private fun figures(command: String, row: Map<String, String>): Map<String, String> {
        val scales = FIGURES[command] ?: return row
        return row.mapValues { (name, value) -> scales[name]?.let { if (value == NO_ANSWER) "timeout" else unscaled(value, it) } ?: value }
    }

    // a watch outlives a lost console, as it does a lost connection of the API
    override fun <T> each(block: suspend FlowCollector<T>.(RouterOsLink) -> Unit): Flow<T> = outliving(link) { block(this@ConsoleClient) }

    fun warm(scope: CoroutineScope) {
        repeat(size - 1) {
            scope.launch {
                val console = try {
                    acquire(fresh = true)
                } catch (e: ApiConnectionClosedException) {
                    return@launch
                } catch (e: DeviceException) {
                    return@launch
                }
                release(console, true)
            }
        }
        scope.launch { keep() }
    }

    // a window that only shows a list asks nothing, so nothing else would notice a dropped connection or open a new one
    internal suspend fun keep() {
        var wait = ROUND_MILLIS
        while (withTimeoutOrNull(wait) { link.first { it == LinkState.Closed } } == null) {
            // the connection may have been opened again since the last round, and the console of Safe Mode stayed with the old one
            held.value?.let { if (!alive() || !it.connected) forget(it) }
            if (link.value == LinkState.Up) {
                wait = ROUND_MILLIS
                if (!alive()) lost(ApiConnectionClosedException("the connection went down"))
                continue
            }
            wait = minOf(wait * 2, LONGEST_WAIT_MILLIS)
            try {
                call(listOf("/system/identity/print"))
            } catch (e: DeviceException) {
                // a refused login does not change by itself, and every failed one lands in the log of the router
                if (e.category == ErrorCategory.PermissionDenied) close()
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
            }
            // a connection that is still down costs the router nothing to try again, and the transport spaces the logins that reach it
            if (!alive()) wait = ROUND_MILLIS
        }
    }

    override fun close() {
        link.value = LinkState.Closed
        held.getAndUpdate { null }?.close()
        slots.close()
        while (true) {
            val slot = slots.tryReceive()
            if (!slot.isSuccess) break
            slot.getOrNull()?.close()
        }
    }

    private suspend fun undoable(): Int = call(listOf("/system/history/print", "=count-only=", "?floating-undo=true")).done["ret"]?.toIntOrNull() ?: 0

    private suspend fun run(call: ConsoleCall, heavy: Boolean = false): Answer {
        if (call.line.length > limit) throw DeviceException(ErrorCategory.ArgumentValue, "the line for the console is ${call.line.length} characters long, longer than the $limit that this router takes")
        if (encoding == ApiEncoding.Windows1251) {
            try {
                encoding.encode(call.line)
            } catch (e: IllegalArgumentException) {
                throw DeviceException(ErrorCategory.ArgumentValue, e.message.orEmpty(), e)
            }
        }
        while (call.changes) {
            val holder = held.value ?: break
            heldLine.withLock {
                if (held.value === holder) {
                    return try {
                        ask(holder, call)
                    } catch (e: ApiConnectionClosedException) {
                        forget(holder)
                        throw e
                    }
                }
            }
        }
        return try {
            attempt(call, heavy)
        } catch (e: ApiConnectionClosedException) {
            // a read goes to another console, a change does not: the router may have run it
            if (call.changes || !call.quick && e !is SilentConsoleException) throw e
            attempt(call, heavy)
        }
    }

    private suspend fun attempt(call: ConsoleCall, heavy: Boolean): Answer = if (call.heavy || heavy) alone { asked(call) } else asked(call)

    // the consoles of a router are one process: a line typed in another one during a long line only stops there for ten seconds with the question of Restart console
    private suspend fun <T> alone(block: suspend () -> T): T = heavyLine.withLock {
        val others = ArrayList<ConsoleTerminal?>()
        try {
            // the console of Safe Mode is out of the pool, and nothing else stands behind it
            repeat(size - 1 - (if (held.value == null) 0 else 1)) { others += slot() }
            block()
        } finally {
            others.forEach(::returned)
        }
    }

    private suspend fun asked(call: ConsoleCall): Answer {
        if (!call.shared) return single(call)
        val mine = Shared(call)
        if (sharing.withLock { waiting += mine; (leaders < maxOf(1, size - 1)).also { if (it) leaders++ } }) lead()
        return mine.answer.await() ?: single(call)
    }

    // inspections use every console but one, and those that wait share a line: one line costs a slow router far less than many
    private suspend fun lead() {
        var done = false
        try {
            val console = acquire()
            var healthy = false
            try {
                while (true) {
                    val taken = sharing.withLock { fitting().also { if (it.isEmpty()) leaders-- } }
                    if (taken.isEmpty()) break
                    together(console, taken)
                }
                healthy = true
                done = true
            } finally {
                release(console, healthy)
            }
        } finally {
            // with no console of inspections left, what still waits is asked alone; a leader cut off steps down all the same
            if (!done) {
                withContext(NonCancellable) { sharing.withLock { leaders--; if (leaders == 0) waiting.toList().also { waiting.clear() } else emptyList() } }.forEach { it.answer.complete(null) }
            }
        }
    }

    private suspend fun single(call: ConsoleCall): Answer {
        val console = acquire()
        var healthy = false
        try {
            return ask(console, call).also { healthy = true }
        } finally {
            release(console, healthy)
        }
    }

    // a highlight inspection carries a whole script, so a line takes as many as fit, and at least one
    private fun fitting(): List<Shared> {
        var length = 0
        var count = 0
        while (count < minOf(waiting.size, SHARED_MOST)) {
            length += waiting[count].call.line.length + joint.length
            if (count > 0 && length > limit) break
            count++
        }
        return waiting.take(count).also { waiting.subList(0, count).clear() }
    }

    private suspend fun together(console: ConsoleTerminal, taken: List<Shared>) {
        try {
            val answer = ask(console, ConsoleCall(taken.joinToString(joint) { it.call.line }, Reply.Rows, quick = taken.all { it.call.quick }))
            if (taken.size == 1) {
                taken.single().answer.complete(answer)
                return
            }
            val parts = answer.text.split('\n').fold(mutableListOf(mutableListOf<String>())) { parts, line ->
                parts.also { if (line == separator) it += mutableListOf<String>() else it.last() += line }
            }.map { it.joinToString("\n") }
            // a line stops at the statement that failed: those before it are answered, that one and the rest go alone
            val kept = if (answer.ok) taken.size.takeIf { it == parts.size } ?: 0 else parts.size - 1
            taken.take(kept).forEachIndexed { at, shared -> shared.answer.complete(Answer(true, parts[at])) }
        } finally {
            taken.forEach { it.answer.complete(null) }
        }
    }

    private suspend fun ask(console: ConsoleTerminal, call: ConsoleCall): Answer {
        if (call.changes && currentCoroutineContext()[SshLink]?.connected == false) {
            throw DeviceException(ErrorCategory.ConnectionLost, "the console connection changed")
        }
        try {
            val answer = console.run(call.line, call.quick)
            link.update { state -> if (state == LinkState.Closed) state else LinkState.Up }
            return answer
        } catch (e: CancellationException) {
            throw e
        } catch (e: DeviceException) {
            throw if (e.category == ErrorCategory.ConnectionLost) dropped(e) else e
        } catch (e: ApiConnectionClosedException) {
            throw lost(e)
        } catch (e: Exception) {
            throw lost(ApiConnectionClosedException(e.message ?: "the console failed", e))
        }
    }

    private fun lost(error: ApiConnectionClosedException): ApiConnectionClosedException {
        link.update { state -> if (state == LinkState.Closed) state else LinkState.Reconnecting }
        // the parked consoles are streams of the connection that went down
        repeat(size) {
            val slot = slots.tryReceive()
            if (!slot.isSuccess) return error
            slot.getOrNull()?.close()
            slots.trySend(null)
        }
        return error
    }

    private fun dropped(error: DeviceException): ApiConnectionClosedException = lost(ApiConnectionClosedException(error.message.orEmpty(), error))

    private fun result(call: ConsoleCall, text: String): ApiResult = when (call.reply) {
        Reply.Rows -> {
            val menu = call.menu
            val rows = try {
                if (call.heavy && call.plain && menu != null) {
                    rows(text) { refused.update { it + (menu to it[menu].orEmpty() + PLAIN) } }
                } else {
                    rows(text)
                }
            } catch (e: SerializationException) {
                throw DeviceException(ErrorCategory.Api, "the router answered with something other than rows")
            }
            ApiResult(asked(call, printed(call.menu.orEmpty(), rows)), emptyMap())
        }
        Reply.Records -> {
            val read = records(text)
            yesNo.update { it + read.flags }
            ApiResult(asked(call, printed(call.menu.orEmpty().replace(' ', '/'), read.rows)), emptyMap())
        }
        Reply.Pairs -> ApiResult(pairs(text), emptyMap())
        Reply.Ping -> ApiResult(pingRows(text), emptyMap())
        Reply.Count, Reply.Id, Reply.Text -> {
            val value = text.trim()
            val result = if (call.reply == Reply.Id) value.consoleId() else value
            ApiResult(emptyList(), if (result.isEmpty()) emptyMap() else mapOf("ret" to result))
        }
        Reply.Nothing -> ApiResult(emptyList(), emptyMap())
    }

    // :serialize gives a decimal number as the integer under its scale: 2437000 for the 2437 MHz of a channel of CAPsMAN
    fun scale(menu: MenuPath, fields: Map<String, Int>) {
        if (fields.isNotEmpty()) scales.update { it + ("/" + menu.segments.joinToString("/") to fields) }
    }

    fun switches(menu: MenuPath, names: Set<String>) {
        if (names.isNotEmpty()) switches.update { it + ("/" + menu.segments.joinToString("/") to names) }
    }

    fun states(menu: MenuPath, names: Set<String>) {
        if (names.isNotEmpty()) states.update { it + ("/" + menu.segments.joinToString("/") to names) }
    }

    private fun printed(menu: String, rows: List<Map<String, String>>): List<Map<String, String>> {
        // get of RouterOS 6 gives a decimal number as it is
        val fields = (if (dialect == Dialect.Classic) emptyMap() else scales.value[menu].orEmpty()) + SCALES[menu].orEmpty()
        fun own(name: String, value: String) = fields[name]?.let { scale -> unscaled(value, scale) } ?: word(menu, name, value)
        return rows.map { raw ->
            val row = if (menu == "/interface/bridge" && raw["admin-mac"] == "00:00:00:00:00:00") raw - "admin-mac" else raw
            if (row.all { (name, value) -> own(name, value) == null }) row else row.mapValues { (name, value) -> own(name, value) ?: value }
        }
    }

    private fun asked(call: ConsoleCall, rows: List<Map<String, String>>) =
        if (call.proplist.isEmpty()) rows else rows.map { row -> row.filterKeys { it == ".id" || it in call.proplist } }

    private suspend fun slot() = try {
        slots.receive()
    } catch (e: ClosedReceiveChannelException) {
        throw ApiConnectionClosedException("the client is closed", e)
    }

    private suspend fun acquire(fresh: Boolean = false): ConsoleTerminal {
        val slot = slot() ?: if (fresh) null else parked()
        if (slot != null) return slot
        return try {
            ConsoleTerminal.open(open, encoding).also { if (it.expired) expired.value = true }
        } catch (e: Throwable) {
            slots.trySend(null)
            throw when {
                e is ApiConnectionClosedException -> lost(e)
                e is DeviceException && e.category == ErrorCategory.ConnectionLost -> dropped(e)
                e is CancellationException || e is DeviceException || e !is Exception -> e
                else -> lost(ApiConnectionClosedException(e.message ?: "the console did not open", e))
            }
        }
    }

    // the free places of the pool stand before the consoles parked behind them, and a new console takes the router about 300 ms to greet
    private fun parked(): ConsoleTerminal? {
        var free = 0
        while (true) {
            val slot = slots.tryReceive()
            if (!slot.isSuccess) break
            val console = slot.getOrNull()
            if (console != null) {
                repeat(free + 1) { slots.trySend(null) }
                return console
            }
            free++
        }
        repeat(free) { slots.trySend(null) }
        return null
    }

    private fun release(console: ConsoleTerminal, healthy: Boolean) {
        val kept = console.takeIf { healthy }
        if (kept == null) console.close()
        returned(kept)
    }

    private fun returned(slot: ConsoleTerminal?) {
        if (!slots.trySend(slot).isSuccess) slot?.close()
    }

    private fun forget(console: ConsoleTerminal) {
        if (held.compareAndSet(console, null)) release(console, false)
    }
}
