package com.vasmarfas.networkhelm.routeros.console

import com.vasmarfas.networkhelm.model.Capabilities
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.SafeModeKind
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.routeros.RouterOsSession
import com.vasmarfas.networkhelm.routeros.api.ApiConnectionClosedException
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.routeros.api.ApiTrapException
import com.vasmarfas.networkhelm.routeros.schema.PrintSchema
import com.vasmarfas.networkhelm.session.NativeObjects
import com.vasmarfas.networkhelm.session.NativeSide
import com.vasmarfas.networkhelm.session.watchSettings
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshLink
import com.vasmarfas.networkhelm.ssh.SshSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PROMPT_TEXT = "\r\r\r\u001b[9999B\u001b[K[\u001b[m\u001b[36mtester\u001b[m@\u001b[m\u001b[32mCHR\u001b[m] > "
private val MARKERS = Regex("^:put \"(rd[0-9a-f]+-\\d+b)\"; (.*); :put \"(rd[0-9a-f]+-\\d+e)\"$")
private val SHARED = Regex("; :put \"(rds[0-9a-z]+)\"; ")

private fun bytes(vararg parts: ByteArray) = parts.flatMap { it.asList() }.joinToString("") { (it.toInt() and 0xFF).toChar().toString() }

private fun latin1(text: String) = ByteArray(text.length) { text[it].code.toByte() }

private class FakeConsole(stale: String = "", banner: Boolean = true, private val bytesOf: (String) -> ByteArray = String::encodeToByteArray, probing: Boolean = false, private val asks: Boolean = true, private val echoes: Boolean = false, private val handler: suspend (String) -> String) : ShellChannel {
    private val out = Channel<ByteArray>(Channel.UNLIMITED)
    var closed = false

    override var connected = true
    var safe = false

    val answers = mutableListOf<String>()

    val history = mutableListOf<String>()

    private fun typed(line: String) {
        if (history.lastOrNull() != line) history += line
    }

    init {
        if (probing) out.trySend(bytesOf("\r\u001b[9999B\u001b[6n"))
        else if (banner) out.trySend(bytesOf("\r\n  MikroTik RouterOS\r\n$PROMPT_TEXT$stale"))
    }

    private var rest = ByteArray(0)

    override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (rest.isEmpty()) rest = out.receiveCatching().getOrNull() ?: return -1
        val size = minOf(length, rest.size)
        rest.copyInto(buffer, offset, 0, size)
        rest = rest.copyOfRange(size, rest.size)
        return size
    }

    override suspend fun write(bytes: ByteArray) {
        if (bytes[0] == 0x1B.toByte()) {
            answers += bytes.decodeToString()
            out.trySend(bytesOf("\r\n  MikroTik RouterOS\r\n$PROMPT_TEXT"))
            return
        }
        if (bytes.contentEquals(byteArrayOf(3))) {
            out.trySend(bytesOf("\rScript Error: action cancelled\n\r\r\r$PROMPT_TEXT"))
            return
        }
        if (bytes.contentEquals(byteArrayOf(0x18))) {
            safe = !safe
            out.trySend(bytesOf("\r\n[tester@CHR] <SAFE> "))
            return
        }
        if (bytes.decodeToString() == "n\r") {
            answers += "n"
            out.trySend(bytesOf("n\r\n$PROMPT_TEXT"))
            return
        }
        var line = bytes.decodeToString().trimEnd('\r')
        var relayed = ""
        if (line.startsWith("$RELAY\r")) {
            line = line.removePrefix("$RELAY\r")
            typed(RELAY)
            relayed = if (asks) "$RELAY\r\n\r$ASKING ${if (echoes) line else ""}\r\n\r\r\r" else "$RELAY\r\n\rbad command name terminal (line 1 column 12)\r\n$PROMPT_TEXT"
            if (!asks) typed(line)
        } else {
            typed(line)
        }
        val script = line.removeSurrounding("{\r", "\r}").replace(";\r", "; ").replace("\r", "")
        val (begin, command, end) = checkNotNull(MARKERS.matchEntire(script)).destructured
        // a column the handler gives as {word} is the one that word starts at in the typed line, and {word=} that of the sign after it
        val text = STOPPED_AT.replace(handler(command)) {
            val (word, sign) = it.destructured
            "column ${line.indexOf(" $word$sign") + 2 + if (sign.isEmpty()) 0 else word.length}"
        }
        val asking = text.startsWith("?")
        if (text == "~echo") {
            out.trySend(bytesOf(line.take(line.length / 2)))
            return
        }
        val silent = text == "~"
        if (text == "~end") {
            out.trySend(bytesOf("\r\n$begin\r\n12\r\n$end\r\n"))
            return
        }
        val body = when {
            asking -> text.drop(1) + ": "
            silent -> ""
            text.startsWith("!") -> text.drop(1) + "\r\n"
            else -> "$text\r\n$end\r\n"
        }
        out.trySend(bytesOf("$relayed$line\u001b[12D\r\n\r$begin\r\n$body${if (asking || silent) "" else PROMPT_TEXT}"))
    }

    override fun resize(columns: Int, rows: Int) = Unit

    override fun close() {
        closed = true
        out.close()
    }
}

private val PICK = Regex("\\[:pick \\[[^\\]]*\\] (\\d+) (\\d+)\\]")

private val STOPPED_AT = Regex("column \\{([a-z-]+)(=?)\\}")

// answers a line one piece at a time, with a pause before each
private class DrippingConsole(private val chunks: Int, private val millis: Long) : ShellChannel {
    private val out = Channel<ByteArray>(Channel.UNLIMITED)

    init {
        out.trySend("\r\n  MikroTik RouterOS\r\n$PROMPT_TEXT".encodeToByteArray())
    }

    override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val chunk = out.receiveCatching().getOrNull() ?: return -1
        if (chunk.size == 1) delay(millis)
        chunk.copyInto(buffer, offset)
        return chunk.size
    }

    override suspend fun write(bytes: ByteArray) {
        val line = bytes.decodeToString().trimEnd('\r').removePrefix("$RELAY\r")
        val (begin, _, end) = checkNotNull(MARKERS.matchEntire(line)).destructured
        out.trySend("$line\r\n\r$begin\r\n".encodeToByteArray())
        repeat(chunks) { out.trySend(".".encodeToByteArray()) }
        out.trySend("\r\n*1\r\n$end\r\n$PROMPT_TEXT".encodeToByteArray())
    }

    override fun resize(columns: Int, rows: Int) = Unit

    override fun close() = out.close().let { }
}

// waits for a busy console as RouterOS 7.25 does: the question comes a second after the line, the line runs when the console is back
private class BusyConsole(private val typed: MutableList<String>, private val reply: String = "*4A", private val pauseMillis: Long = 11_000) : ShellChannel {
    private val out = Channel<ByteArray>(Channel.UNLIMITED)

    init {
        out.trySend("\r\n  MikroTik RouterOS\r\n$PROMPT_TEXT".encodeToByteArray())
    }

    private var rest = ByteArray(0)

    override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (rest.isEmpty()) {
            rest = out.receiveCatching().getOrNull() ?: return -1
            if (rest.isEmpty()) {
                delay(pauseMillis)
                rest = out.receiveCatching().getOrNull() ?: return -1
            }
        }
        val size = minOf(length, rest.size)
        rest.copyInto(buffer, offset, 0, size)
        rest = rest.copyOfRange(size, rest.size)
        return size
    }

    override suspend fun write(bytes: ByteArray) {
        val line = bytes.decodeToString().trimEnd('\r').removePrefix("$RELAY\r")
        typed += line
        val (begin, _, end) = MARKERS.matchEntire(line)?.destructured ?: return
        out.trySend("$line\r\nConsole does not respond.\r\nRestart console (this will terminate all active sessions)? [y/N] ".encodeToByteArray())
        out.trySend(ByteArray(0))
        out.trySend("\r\nConsole responded, action cancelled\r\n\r$begin\r\n$reply\r\n$end\r\n$PROMPT_TEXT".encodeToByteArray())
    }

    override fun resize(columns: Int, rows: Int) = Unit

    override fun close() = out.close().let { }
}

class ConsoleClientTest {
    private val consoles = mutableListOf<FakeConsole>()
    private val deaf = mutableListOf<Deaf>()

    // answers the login and then nothing: a busy process takes what is typed later
    private class Deaf : ShellChannel {
        private val out = Channel<ByteArray>(Channel.UNLIMITED).also { it.trySend("\r\n  MikroTik RouterOS\r\n$PROMPT_TEXT".encodeToByteArray()) }
        var closed = false

        override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val bytes = out.receiveCatching().getOrNull() ?: return -1
            bytes.copyInto(buffer, offset)
            return bytes.size
        }

        override suspend fun write(bytes: ByteArray) = Unit

        override fun resize(columns: Int, rows: Int) = Unit

        override fun close() {
            closed = true
            out.close()
        }
    }

    private fun client(size: Int = 4, handler: suspend (String) -> String) = ConsoleClient(size) { FakeConsole(handler = handler).also { consoles += it } }

    @Test
    fun aPrintBecomesRowsAndTheSettingsAreOneRow() = runTest {
        val client = client { command ->
            when {
                "/ip/address/print" in command -> """[{".id":"*1","address":"192.0.2.1/24","disabled":false}]"""
                "/system/identity/print" in command -> """{"name":"CHR"}"""
                else -> "!unexpected $command"
            }
        }
        assertEquals(listOf(mapOf(".id" to "*1", "address" to "192.0.2.1/24", "disabled" to "false")), client.call(listOf("/ip/address/print", "?disabled=false")).rows)
        assertEquals(listOf(mapOf("name" to "CHR")), client.call(listOf("/system/identity/print")).rows)
    }

    @Test
    fun aConsoleOfARouterThatSerializesIsAskedAgainAfterAMissedLine() = runTest {
        var versioned = false
        val client = client { command ->
            when {
                "/system/identity/print" in command -> if (versioned) """{"name":"CHR"}""" else "!syntax error (line 1 column 30)"
                command == ":put [/system resource get version]" -> "7.25.1 (stable)".also { versioned = true }
                else -> "!unexpected $command"
            }
        }
        assertTrue(understandsSerialize(client))
        assertTrue(versioned)
    }

    @Test
    fun aRouterOlderThanSerializingIsLeftToTheClassicDialect() = runTest {
        val asked = mutableListOf<String>()
        val client = client { command ->
            asked += command
            when {
                "/system/identity/print" in command -> "!syntax error (line 1 column 30)"
                command == ":put [/system resource get version]" -> "7.12.1 (stable)"
                else -> "!unexpected $command"
            }
        }
        assertFalse(understandsSerialize(client))
        assertEquals(":put [/system resource get version]", asked.last())
    }

    private fun router(sent: MutableList<String>, refuses: Set<String>, vararg views: String): suspend (String) -> String = handler@{ command ->
        if ("count-only" in command) return@handler "!bad parameter count-only (line 1 column 25)"
        sent += command
        val parts = command.split("; ")
        val failing = parts.indexOfFirst { part -> part.split(' ', ']').any { it.substringBefore('=') in refuses } }
        if (failing < 0) views.take(parts.size).joinToString("\n")
        else "!" + (views.take(failing) + "bad parameter ${parts[failing].split(' ', ']').first { it.substringBefore('=') in refuses }.substringBefore('=')} (line 1 column 120)").joinToString("\n")
    }

    @Test
    fun theViewsOfARowAreOneRow() = runTest {
        val client = client(handler = router(mutableListOf(), emptySet(),
            "[{\".id\":\"*1\",\"chain\":\"input\"},{\".id\":\"*2\",\"chain\":\"forward\"}]",
            "[{\".id\":\"*1\",\"dst-port\":\"25\"}]",
            "[{\".id\":\"*1\",\"bytes\":10},{\".id\":\"*2\",\"bytes\":0}]",
        ))
        assertEquals(
            listOf(mapOf(".id" to "*1", "chain" to "input", "dst-port" to "25", "bytes" to "10"), mapOf(".id" to "*2", "chain" to "forward", "bytes" to "0")),
            client.call(listOf("/ip/firewall/filter/print")).rows,
        )
    }

    // CHR 7.22.2 answers detail of /system/identity/print with the column the line stopped at, not with the word
    @Test
    fun aWordTheConsoleStopsAtWithoutNamingItIsFoundByItsColumnAndTheDialectHolds() = runTest {
        val sent = mutableListOf<String>()
        val client = client(size = 1) { command ->
            sent += command
            val parts = command.split("; ")
            if (parts.any { " detail" in it }) "!expected end of command (line 1 column {detail})" else parts.joinToString("\n") { "[{\"name\":\"CHR-sber\"}]" }
        }
        assertTrue(understandsSerialize(client))
        assertEquals(1, sent.count { " detail" in it }, sent.joinToString("\n"))
        val before = sent.size
        assertEquals(listOf(mapOf("name" to "CHR-sber")), client.call(listOf("/system/identity/print")).rows)
        assertTrue(sent.drop(before).none { " detail" in it }, sent.joinToString("\n"))
    }

    @Test
    fun aMenuIsAskedAgainWithoutTheWordsItRefusesAndRemembersThem() = runTest {
        val sent = mutableListOf<String>()
        val client = client(size = 1, handler = router(sent, setOf("show-sensitive", "stats-detail"),
            "[{\".id\":\"*2\",\"address\":\"192.0.2.1/24\"}]", "[{\".id\":\"*2\",\"actual-interface\":\"ether1\"}]", "[{\".id\":\"*2\",\"bytes\":5}]",
        ))
        val address = listOf("/ip/address/print")
        val row = mapOf(".id" to "*2", "address" to "192.0.2.1/24", "actual-interface" to "ether1", "bytes" to "5")
        assertEquals(listOf(row), client.call(address).rows)
        assertEquals(3, sent.size)
        assertEquals(listOf(row), client.call(address).rows)
        assertEquals(4, sent.size)
        assertEquals(sent[2], sent[3])
    }

    @Test
    fun theWordsThatPrintTakesSpareTheRefusals() = runTest {
        val sent = mutableListOf<String>()
        val client = client(size = 1, handler = router(sent, setOf("stats-detail", "stats"),
            "[{\".id\":\"*2\",\"name\":\"peer1\"}]", "[{\".id\":\"*2\",\"public-key\":\"key\"}]",
        ))
        client.printTakes(MenuPath.parse("interface/wireguard/peers"), listOf("as-value", "count-only", "detail", "from", "proplist", "show-sensitive", "where"))
        assertEquals(listOf(mapOf(".id" to "*2", "name" to "peer1", "public-key" to "key")), client.call(listOf("/interface/wireguard/peers/print")).rows)
        assertEquals(1, sent.size)
    }

    private fun inspector(sent: MutableList<String>, failing: String? = null): suspend (String) -> String = { command ->
        sent += command
        val separator = SHARED.find(command)?.groupValues?.get(1)
        val paths = command.split(SHARED).map { it.substringAfter("path=").substringBefore(' ') }
        val broken = paths.indexOf(failing)
        val answered = paths.take(if (broken < 0) paths.size else broken).map { "[{\"name\":\"$it\"}]" }
        if (broken < 0) answered.joinToString("\r\n$separator\r\n") else "!" + (answered + "no such item (line 1 column 90)").joinToString("\r\n$separator\r\n")
    }

    @Test
    fun inspectionsThatWaitForAConsoleGoInOneLine() = runTest {
        val sent = mutableListOf<String>()
        val client = client(size = 1, handler = inspector(sent))
        val paths = (1..6).map { "ip,address,add,f$it" }
        val answers = paths.map { path -> async { client.call(listOf("/console/inspect", "=request=syntax", "=path=$path")).rows } }.awaitAll()
        assertEquals(paths.map { listOf(mapOf("name" to it)) }, answers)
        assertEquals(1, sent.size)
    }

    @Test
    fun inspectionsThatWouldNotFitOneLineGoInTwo() = runTest {
        val sent = mutableListOf<String>()
        val client = client(size = 1, handler = inspector(sent))
        val paths = (1..2).map { n -> "ip,address,add," + "f$n".repeat(4500) }
        val answers = paths.map { path -> async { client.call(listOf("/console/inspect", "=request=syntax", "=path=$path")).rows } }.awaitAll()
        assertEquals(paths.map { listOf(mapOf("name" to it)) }, answers)
        assertEquals(2, sent.size)
    }

    @Test
    fun aLineOfInspectionsThatBreaksLeavesTheFailedOneAndTheRestToGoAlone() = runTest {
        val sent = mutableListOf<String>()
        val client = client(size = 1, handler = inspector(sent, failing = "ip,address,add,f3"))
        val paths = (1..5).map { "ip,address,add,f$it" }
        val answers = paths.map { path -> async { runCatching { client.call(listOf("/console/inspect", "=request=syntax", "=path=$path")).rows } } }.awaitAll()
        assertEquals(listOf(mapOf("name" to "ip,address,add,f1")), answers[0].getOrThrow())
        assertEquals(listOf(mapOf("name" to "ip,address,add,f2")), answers[1].getOrThrow())
        assertEquals("no such item (line 1 column 90)", answers[2].exceptionOrNull()?.message)
        assertEquals(listOf(mapOf("name" to "ip,address,add,f5")), answers[4].getOrThrow())
        assertEquals(4, sent.size)
    }

    @Test
    fun aMenuThatRefusesEveryWordIsAskedPlain() = runTest {
        val sent = mutableListOf<String>()
        val client = client(size = 1, handler = router(sent, setOf("detail", "show-sensitive", "stats-detail", "stats"), "{\"name\":\"CHR\"}"))
        val identity = listOf("/system/identity/print")
        assertEquals(listOf(mapOf("name" to "CHR")), client.call(identity).rows)
        assertEquals(5, sent.size)
        assertEquals(listOf(mapOf("name" to "CHR")), client.call(identity).rows)
        assertEquals(6, sent.size)
        assertEquals(":put [:serialize to=json options=json.no-string-conversion [/system/identity/print as-value]]", sent.last())
    }

    @Test
    fun aMenuOfSettingsThatRefusesProplistIsAskedWithoutItAndTheRowIsCutToWhatWasAskedFor() = runTest {
        val sent = mutableListOf<String>()
        val client = client(size = 1, handler = router(sent, setOf("proplist", "detail", "show-sensitive", "stats-detail", "stats"), "{\"uptime\":\"1d\",\"cpu-load\":3,\"version\":\"7.26\"}"))
        val resource = listOf("/system/resource/print", "=.proplist=.id,uptime,cpu-load")
        val row = mapOf("uptime" to "1d", "cpu-load" to "3")
        assertEquals(listOf(row), client.call(resource).rows)
        assertTrue("proplist=uptime,cpu-load" in sent.first())
        assertFalse("proplist" in sent.last())
        val asked = sent.size
        assertEquals(listOf(row), client.call(resource).rows)
        assertEquals(asked + 1, sent.size)
    }

    @Test
    fun aFieldOfTheProplistThatTheVersionLacksLeavesTheMenuToAPrintWithoutTheProplist() = runTest {
        val sent = mutableListOf<String>()
        val client = client(size = 1) { command ->
            if ("count-only" !in command) sent += command
            when {
                "count-only" in command -> "!bad parameter count-only (line 1 column 25)"
                "available" in command -> "!input does not match any value of value-name (line 1 column 98)"
                else -> command.split("; ").joinToString("\n") { "[{\".id\":\"*1\",\"name\":\"routeros\",\"disabled\":false,\"version\":\"7.17.2\"}]" }
            }
        }
        val packages = listOf("/system/package/print", "=.proplist=name,disabled,available")
        assertEquals(listOf(mapOf(".id" to "*1", "name" to "routeros", "disabled" to "false")), client.call(packages).rows)
        assertTrue("available" in sent.first())
        assertFalse("proplist" in sent.last())
    }

    @Test
    fun aRefusalOfAWordThatTheLineDidNotOfferEndsTheAttempts() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            if ("/ip/address" in command) "!bad parameter foo (line 1 column 112)" else "!expected end of command (line 1 column 20)"
        }
        assertEquals(1, assertFailsWith<ApiTrapException> { client.call(listOf("/ip/address/print", "=foo=1")) }.category)
        assertEquals(0, assertFailsWith<ApiTrapException> { client.call(listOf("/ip/route/print")) }.category)
        assertEquals(2, sent.count { "count-only" !in it })
    }

    @Test
    fun theMessagesOfTheLogThatTheRouterPrintsIntoTheConsoleAreNotTakenForAnAnswer() = runTest {
        val message = "22:10:36 echo: system,error,critical login failure for user admin from 192.0.2.9 via winbox"
        val client = ConsoleClient(1) { FakeConsole("\r\n$message\r\n$PROMPT_TEXT") { "$message\r\n[{\"name\":\"CHR\"}]" }.also { consoles += it } }
        assertEquals(listOf(mapOf("name" to "CHR")), client.call(listOf("/system/identity/print")).rows)
        assertEquals(listOf(mapOf("name" to "CHR")), client.call(listOf("/system/identity/print")).rows)
    }

    @Test
    fun anAddAnswersWithItsIdAndACountWithItsNumber() = runTest {
        val client = client { command -> if ("/add " in command) "*4a" else "3" }
        assertEquals(mapOf("ret" to "*4A"), client.call(listOf("/ip/address/add", "=address=192.0.2.1/24")).done)
        assertEquals(mapOf("ret" to "3"), client.call(listOf("/ip/address/print", "=count-only=")).done)
        assertEquals(emptyMap(), client.call(listOf("/ip/address/remove", "=.id=*4A")).done)
    }

    @Test
    fun theRoutersMessagesBecomeTraps() = runTest {
        val client = client { command -> if ("*FF" in command) "!no such item (4)" else "!syntax error (line 1 column 16)" }
        assertEquals(0, assertFailsWith<ApiTrapException> { client.call(listOf("/ip/address/set", "=.id=*FF", "=comment=x")) }.category)
        assertEquals("syntax error (line 1 column 16)", assertFailsWith<ApiTrapException> { client.call(listOf("/nope/print")) }.message)
    }

    @Test
    fun aLineThatLacksAnArgumentIsGivenUpAndTheConsoleGoesOn() = runTest {
        val client = client(size = 1) { command -> if ("/add " in command) "?address" else "[]" }
        val refusal = assertFailsWith<ApiTrapException> { client.call(listOf("/ip/address/add", "=interface=ether1")) }
        assertEquals("missing value(s) of argument(s) address", refusal.message)
        assertEquals(1, refusal.category)
        assertEquals(emptyList(), client.call(listOf("/ip/address/print")).rows)
        assertEquals(1, consoles.size)
    }

    @Test
    fun theHistoryOfTheRouterGetsOneLineHoweverManyCommandsRun() = runTest {
        val client = client(size = 1) { "[]" }
        repeat(3) { client.call(listOf("/ip/address/print")) }
        client.call(listOf("/ip/route/print"))
        assertEquals(listOf(RELAY), consoles.single().history)
    }

    @Test
    fun aRouterThatEchoesTheLineBesideItsQuestionStillGetsItThroughAsk() = runTest {
        val client = ConsoleClient(1) { FakeConsole(echoes = true) { "[]" }.also { consoles += it } }
        repeat(3) { client.call(listOf("/ip/address/print")) }
        assertEquals(listOf(RELAY), consoles.single().history)
    }

    @Test
    fun theClassicDialectGoesThroughAskTooAndLeavesOneLine() = runTest {
        val client = classic { "\u0001.id\u0002id\u0002*1\n\u0003" }
        repeat(3) { client.call(listOf("/ip/address/print")) }
        assertEquals(listOf(RELAY), consoles.single().history)
    }

    @Test
    fun aRouterWithoutAskIsTypedTheLinesAndIsTriedOnlyOnce() = runTest {
        val client = ConsoleClient(1) { FakeConsole(asks = false) { "[]" }.also { consoles += it } }
        repeat(3) { client.call(listOf("/ip/address/print")) }
        val history = consoles.single().history
        assertEquals(1, history.count { it == RELAY })
        assertTrue(history.size > 1)
    }

    @Test
    fun aBooleanTheRouterRefusesIsSentAgainAsYesOrNo() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            when {
                "flag=\"true\"" in command -> "!invalid value of flag, must be either yes or no"
                else -> ""
            }
        }
        client.call(listOf("/ip/x/set", "=.id=*1", "=flag=true"))
        client.call(listOf("/ip/x/set", "=.id=*1", "=flag=false"))
        assertEquals(listOf("/ip/x/set numbers=*1 flag=\"true\"", "/ip/x/set numbers=*1 flag=yes", "/ip/x/set numbers=*1 flag=no"), sent)
    }

    @Test
    fun aDecimalNumberSerializedUnderItsScaleIsReadAsTheConsolePrintsIt() = runTest {
        val client = client { command ->
            if ("/caps-man/channel/print" in command) """[{".id":"*1","name":"a","frequency":[2437000,2462500],"width":20000}]""" else ""
        }
        assertEquals("2437000,2462500", client.call(listOf("/caps-man/channel/print")).rows.single()["frequency"], "the menu is not described yet")
        client.scale(MenuPath.parse("caps-man/channel"), mapOf("frequency" to 1000, "width" to 1000))
        assertEquals(mapOf(".id" to "*1", "name" to "a", "frequency" to "2437,2462.5", "width" to "20"), client.call(listOf("/caps-man/channel/print")).rows.single())
    }

    @Test
    fun aNumberThatStandsForAWordIsReadAsThePrintShowsIt() = runTest {
        val client = client { command ->
            when {
                "/interface/eoip/print" in command -> """[{".id":"*1","name":"0","mtu":0,"dscp":256,"tunnel-id":0},{".id":"*2","name":"b","mtu":1400,"dscp":0,"tunnel-id":7}]"""
                "/interface/wifi/configuration/print" in command -> """[{".id":"*1","datapath.vlan-id":0,"steering.transition-request-count":4294967295}]"""
                "/interface/bridge/filter/print" in command -> """[{".id":"*1","vlan-id":0}]"""
                "/interface/bridge/print" in command -> """[{".id":"*1","admin-mac":"00:00:00:00:00:00"},{".id":"*2","admin-mac":"02:00:00:00:00:01"}]"""
                "/queue/tree/print" in command -> """[{".id":"*1","bucket-size":100}]"""
                "/system/clock/print" in command -> """{"time":"05:52:31","gmt-offset":7200}"""
                "/system/clock/manual/print" in command -> """{"time-zone":-12600,"dst-delta":0}"""
                else -> ""
            }
        }
        suspend fun rows(menu: String) = client.call(listOf("$menu/print")).rows
        assertEquals(
            listOf(mapOf(".id" to "*1", "name" to "0", "mtu" to "auto", "dscp" to "inherit", "tunnel-id" to "0"), mapOf(".id" to "*2", "name" to "b", "mtu" to "1400", "dscp" to "0", "tunnel-id" to "7")),
            rows("/interface/eoip"),
        )
        assertEquals(mapOf(".id" to "*1", "datapath.vlan-id" to "none", "steering.transition-request-count" to "unlimited"), rows("/interface/wifi/configuration").single())
        assertEquals("0", rows("/interface/bridge/filter").single()["vlan-id"], "a rule of the bridge matches VLAN 0")
        assertEquals(listOf(null, "02:00:00:00:00:01"), rows("/interface/bridge").map { it["admin-mac"] })
        assertEquals("0.1", rows("/queue/tree").single()["bucket-size"])
        assertEquals("+02:00", rows("/system/clock").single()["gmt-offset"])
        assertEquals(mapOf("time-zone" to "-03:30", "dst-delta" to "+00:00"), rows("/system/clock/manual").single())
    }

    @Test
    fun aTimeBelowASecondIsReadAsThePrintShowsIt() = runTest {
        val client = client { command ->
            if ("/tool/netwatch/print" in command) """[{".id":"*1","host":"fe80::1.2","interval":"00:00:10","packet-interval":"00:00:00.200","rtt-avg":"00:00:00.002773","timeout":"00:00:01.500"}]""" else ""
        }
        assertEquals(
            mapOf(".id" to "*1", "host" to "fe80::1.2", "interval" to "00:00:10", "packet-interval" to "200ms", "rtt-avg" to "2ms773us", "timeout" to "1s500ms"),
            client.call(listOf("/tool/netwatch/print")).rows.single(),
        )
    }

    @Test
    fun aRouterThatPrintsNoStatesOfARowIsAskedForThemByName() = runTest {
        val sent = mutableListOf<String>()
        suspend fun read(version: String) = RouterOsSession(
            client(size = 1) { command ->
                sent += command
                when {
                    "request=child" in command -> """[{"type":"self","node-type":"dir"},{"type":"child","name":"get","node-type":"cmd"},{"type":"child","name":"print","node-type":"cmd"}]"""
                    "request=completion" in command -> listOf("address", "disabled", "dynamic").joinToString(",", "[", "]") { """{"completion":"$it","show":true}""" }
                    else -> command.split("; ").joinToString("\n") { if ("proplist" in it) """[{".id":"*1","disabled":true,"dynamic":false}]""" else """[{".id":"*1","address":"192.0.2.1/24"}]""" }
                }
            },
            DeviceInfo(Platform.RouterOs, "lab", version, "x86_64", "CHR", setOf("routeros"), setOf("read", "write")),
            Capabilities(false, false, false, SafeModeKind.None, terminal = true, files = false, export = true, menuContents = true),
        ).get(MenuPath.parse("ip/address"), "*1")?.values

        assertEquals(mapOf("address" to "192.0.2.1/24", "disabled" to "true", "dynamic" to "false"), read("7.19.6"))
        assertTrue("/ip/address/print as-value proplist=disabled,dynamic where .id=\"*1\"" in sent.last(), sent.last())
        sent.clear()
        assertEquals(mapOf("address" to "192.0.2.1/24"), read("7.20.8"))
        assertEquals(1, sent.size)
    }

    @Test
    fun eachRefusedBooleanOfOneCommandIsSentAgainAsYesOrNo() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            when {
                "first=\"false\"" in command -> "!invalid value of first, must be either yes or no"
                "second=\"false\"" in command -> "!invalid value of second, must be either yes or no"
                else -> "*1"
            }
        }
        client.call(listOf("/interface/wireless/security-profiles/add", "=name=copy", "=first=false", "=second=false"))
        assertEquals(
            listOf(
                ":put [/interface/wireless/security-profiles/add name=copy first=\"false\" second=\"false\"]",
                ":put [/interface/wireless/security-profiles/add name=copy first=no second=\"false\"]",
                ":put [/interface/wireless/security-profiles/add name=copy first=no second=no]",
            ),
            sent,
        )
    }

    @Test
    fun aCommandThatTakesNoAsValueIsRunPlain() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            if ("as-value" in command) "!bad parameter as-value (line 1 column 57)" else "done"
        }
        assertEquals(mapOf("ret" to "done"), client.call(listOf("/ip/address/make-static", "=.id=*1")).done)
        assertEquals(2, sent.size)
        assertEquals("/ip/address/make-static numbers=*1", sent.last())
    }

    private fun classic(handler: suspend (String) -> String) = ConsoleClient(1, Dialect.Classic) { FakeConsole(handler = handler).also { consoles += it } }

    @Test
    fun anActionRunsOnRouterOs6AndAToolIsReadWhereItGivesItsRows() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { line ->
            sent += line
            when {
                "/interface ethernet monitor" in line -> "\u0001name\u0002str\u0002ether1\n\u0001status\u0002str\u0002link-ok\n\u0003"
                "/tool profile" in line -> "\u0001name\u0002str\u0002total\n\u0001usage\u0002num\u000225\n\u0003"
                "as-value" in line -> "!expected end of command (line 1 column {as-value})"
                else -> ""
            }
        }
        assertEquals(emptyMap(), client.call(listOf("/undo")).done)
        assertEquals(listOf(tableLine("/undo as-value"), ":put [/undo]"), sent)
        assertEquals(listOf(mapOf("name" to "ether1", "status" to "link-ok")), client.call(listOf("/interface/ethernet/monitor", "=numbers=ether1", "=once=")).rows)
        assertEquals(mapOf("name" to "total", "usage" to "2.5", ".section" to "0"), client.command(listOf("/tool/profile")).first().attributes)
        val refused = assertFailsWith<ApiTrapException> { client.call(listOf("/tool/torch", "=interface=ether1", "=duration=2")) }
        assertEquals("torch is not available over the console of RouterOS 6", refused.message)
    }

    @Test
    fun aRouterOs7BeforeSerializeDescribesItsMenus() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { line ->
            sent += line
            "\u0001name\u0002str\u0002table\n\u0001node-type\u0002str\u0002path\n\u0001type\u0002str\u0002self\n\u0003\n\u0001name\u0002str\u0002add\n\u0001node-type\u0002str\u0002cmd\n\u0001type\u0002str\u0002child\n\u0003"
        }
        assertEquals(
            listOf(mapOf("name" to "table", "node-type" to "path", "type" to "self"), mapOf("name" to "add", "node-type" to "cmd", "type" to "child")),
            client.call(listOf("/console/inspect", "=request=child", "=path=routing,table")).rows,
        )
        assertEquals(listOf(inspectionLine("/console/inspect request=child path=routing,table as-value")), sent)
    }

    @Test
    fun theAdvertisedRoutesAreAskedOfEachPeerOnRouterOs6() = runTest {
        val sent = mutableListOf<String>()
        fun client(peers: Boolean) = classic { line ->
            sent += line
            when {
                ":len" in line -> "1"
                peers && "print as-value" in line -> "!input does not match any value of peer"
                else -> "\u0001peer\u0002str\u0002office\n\u0001prefix\u0002ip-prefix\u0002198.51.100.0/24\n\u0003"
            }
        }
        val print = "/routing/bgp/advertisements/print"
        val row = mapOf("peer" to "office", "prefix" to "198.51.100.0/24")
        val whole = tableLine("/routing bgp advertisements print as-value")
        for (peers in listOf(false, true)) {
            sent.clear()
            val console = client(peers)
            assertEquals("1", console.call(listOf(print, "=count-only=")).done["ret"])
            assertEquals(listOf(row), console.call(listOf(print)).rows)
            assertEquals(listOf(row), console.call(listOf(print)).rows)
            val each = ":foreach p in=[/routing bgp peer find where established] do={" +
                tableLine("/routing bgp advertisements print peer=[/routing bgp peer get \$p name] as-value") + "}"
            assertEquals(listOf(":put [:len [/routing bgp advertisements find]]", whole) + if (peers) listOf(each, each) else listOf(whole), sent)
        }
    }

    @Test
    fun aWordWithoutAValueIsLearntWhereTheConsoleStopsAtItsSign() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { line ->
            sent += line
            if ("fib=" in line) "!expected end of command (line 1 column {fib=})" else "*401"
        }
        assertEquals("*401", client.call(listOf("/routing/table/add", "=fib=true", "=name=office")).done["ret"])
        client.call(listOf("/routing/table/set", "=.id=*401", "=fib=false"))
        assertEquals(
            listOf(":put [/routing table add fib=\"true\" name=office]", ":put [/routing table add fib name=office]", ":put [/routing table set numbers=*401 !fib]"),
            sent,
        )
        val refused = classic { "!expected end of command (line 1 column {speed})" }
        assertFailsWith<ApiTrapException> { refused.call(listOf("/routing/table/add", "=speed=1")) }
    }

    @Test
    fun theFiguresOfATraceAreThoseOfTheApi() = runTest {
        val table = """[{".id":"*1","address":["192.0.2.1"],"avg":26,"best":26,"last":26,"loss":0,"sent":1,"status":"","std-dev":0,"worst":26},""" +
            """{".id":"*2","address":[],"last":4294967295,"loss":1000,"sent":1,"status":""}]"""
        val hops = client { table }.command(listOf("/tool/traceroute", "=address=192.0.2.1", "=count=1")).toList().map { it.attributes }
        assertEquals(listOf("192.0.2.1", "2.6", "0"), listOf("address", "last", "loss").map { hops[0][it] })
        assertEquals(listOf("", "timeout", "100"), listOf("address", "last", "loss").map { hops[1][it] })
    }

    @Test
    fun aNumberThatStandsForAWordAndThePartsOfASecondAreReadOnRouterOs6Too() = runTest {
        fun row(vararg fields: String) = fields.joinToString("\n") { "\u0001" + it.replace("|", "\u0002") } + "\n\u0003"
        val client = classic { command ->
            when {
                "/interface eoip get" in command -> row(".id|id|*1", "mtu|num|0", "dscp|num|256", "tunnel-id|num|0", "loop-protect-send-interval|time|00:00:05")
                "/interface bonding get" in command -> row(".id|id|*1", "mii-interval|time|00:00:00.100", "up-delay|time|00:01:30.5")
                "/caps-man channel get" in command -> row(".id|id|*1", "frequency|num|2412")
                "/system clock find" in command -> "!bad command name find (line 1 column 30)"
                "/system clock get" in command -> row("time|time|16:50:19", "gmt-offset|num|7200")
                else -> ""
            }
        }
        suspend fun read(menu: String) = client.call(listOf("$menu/print")).rows.single()
        client.scale(MenuPath.parse("caps-man/channel"), mapOf("frequency" to 1_000))
        assertEquals(mapOf(".id" to "*1", "mtu" to "auto", "dscp" to "inherit", "tunnel-id" to "0", "loop-protect-send-interval" to "5s"), read("/interface/eoip"))
        assertEquals(mapOf(".id" to "*1", "mii-interval" to "100ms", "up-delay" to "1m30s500ms"), read("/interface/bonding"))
        assertEquals("2412", read("/caps-man/channel")["frequency"], "get gives a decimal number as it is")
        assertEquals(mapOf("time" to "16:50:19", "gmt-offset" to "+02:00"), read("/system/clock"))
    }

    @Test
    fun aClassicListPreviewsOnlyTheFirst128RowsBeforeTheFullRead() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { line ->
            sent += line
            when {
                "count-only" in line -> "2600"
                "system resource get" in line -> "\u0001free-memory\u0002num\u00021000000000\n\u0003"
                else -> (0 until if (":pick" in line) 128 else 2600).joinToString("\n") { "\u0001.id\u0002id\u0002*$it\n\u0003" }
            }
        }
        val preview = mutableListOf<Int>()
        val rows = client.table(addresses) { _, _, added -> preview += added.size }
        assertEquals(listOf(0, 128), preview)
        assertTrue(" 0 128]" in sent.single { ":pick" in it })
        assertEquals(2600, rows.size)
        assertEquals("*2599", rows.last()[".id"])
    }

    @Test
    fun classicServicesAndPackagesNeedNoPagingProbe() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { command ->
            sent += command
            "\u0001name\u0002str\u0002test\n\u0003"
        }
        for (path in listOf("ip/service", "system/package", "system/package/update")) {
            assertEquals("test", client.call(listOf("/$path/print")).rows.single()["name"])
        }
        assertEquals(3, sent.size)
        assertTrue(sent.none { "count-only" in it })
        assertTrue("find" !in sent.last())
    }

    @Test
    fun aConsoleOfRouterOs6PrintsTypedRecordsInOneLoop() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { command ->
            sent += command
            when {
                "find" in command -> "\u0001.id\u0002id\u0002*1\n\u0001address\u0002str\u0002192.0.2.1/24\n\u0001disabled\u0002bool\u0002false\n\u0003"
                else -> "!unexpected $command"
            }
        }
        assertEquals(listOf(mapOf(".id" to "*1", "address" to "192.0.2.1/24", "disabled" to "false")), client.call(listOf("/ip/address/print")).rows)
        assertEquals("/ip address print count-only", sent.first())
        assertTrue(sent.last().startsWith(":foreach i in=") && recordLine("/ip address get \$i") in sent.last())
        assertEquals(2, sent.size)
    }

    @Test
    fun aMenuOfSettingsIsRememberedAfterItsRefusalOfFind() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { command ->
            sent += command
            when {
                "find" in command -> "!bad command name find (line 1 column 27)"
                else -> "\u0001allow-remote-requests\u0002bool\u0002false\n\u0001servers\u0002array\u0002\n\u0003"
            }
        }
        val dns = listOf("/ip/dns/print")
        assertEquals(listOf(mapOf("allow-remote-requests" to "false", "servers" to "")), client.call(dns).rows)
        assertEquals(1, client.call(dns).rows.size)
        assertTrue(sent.none { "find" in it })
        assertEquals(2, sent.count { it == recordLine("/ip dns get") })
        val settings = listOf("/ip/settings/print")
        repeat(2) { client.call(settings) }
        assertEquals(1, sent.count { "find" in it })
        assertEquals(2, sent.count { it == recordLine("/ip settings get") })
    }

    @Test
    fun aClassicReadRetriesAStalledEchoAndFinishesWithoutAPrompt() = runTest {
        var sent = 0
        val client = classic { if (++sent == 1) "~echo" else "~end" }
        val result = withTimeout(4_000) { client.call(listOf("/ip/address/print", "=count-only=")) }
        assertEquals("12", result.done["ret"])
        assertEquals(2, sent)
        assertTrue(consoles.first().closed)
        client.close()
    }

    @Test
    fun aConsoleOfRouterOs6ThatFallsSilentIsGivenUpAndTheQuickLineIsAskedAgain() = runTest {
        var silent = true
        val client = classic { command ->
            when {
                silent -> "~".also { silent = false }
                else -> "\u0001.id\u0002id\u0002*1\n\u0003"
            }
        }
        assertEquals(listOf(mapOf(".id" to "*1")), client.call(listOf("/ip/address/print")).rows)
        assertEquals(2, consoles.size)
        assertTrue(consoles.first().closed)
        assertEquals(LinkState.Up, client.status.first())
    }

    @Test
    fun aConsoleThatSaysNothingWhenItIsOpenedIsGivenUpAndAnotherIsOpened() = runTest {
        var first = true
        val client = ConsoleClient(1, Dialect.Classic) {
            FakeConsole(banner = !first.also { first = false }) { "\u0001.id\u0002id\u0002*1\n\u0003" }.also { consoles += it }
        }
        assertEquals(listOf(mapOf(".id" to "*1")), client.call(listOf("/ip/address/print")).rows)
        assertEquals(2, consoles.size)
        assertTrue(consoles.first().closed)
    }

    @Test
    fun aCountOfAMenuWithoutAListIsAnUnknownParameterAsTheApiSaysIt() = runTest {
        val client = classic { command ->
            if ("count-only" in command) "!expected end of command (line 1 column 27)" else "(eval /ip dns getvalue-name=a)"
        }
        assertEquals("unknown parameter", assertFailsWith<ApiTrapException> { client.call(listOf("/ip/dns/print", "=count-only=")) }.message)
    }

    @Test
    fun aCommandThatTakesPrintForItsFirstValueIsNoMenuOfSettings() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { command ->
            sent += command
            if ("count-only" in command) "!expected end of command (line 1 column 25)" else "expected end of command (line 1 column 17)"
        }
        assertEquals("no such command", assertFailsWith<ApiTrapException> { client.call(listOf("/tool/torch/print", "=count-only=")) }.message)
        assertEquals(listOf("/tool torch print count-only", ":put [:parse \"/tool torch get value-name=a\"]"), sent)
        val binding = classic { command -> if ("count-only" in command) "!syntax error (line 1 column 52)" else "syntax error (line 1 column 31)" }
        assertEquals(NodeKind.Command, PrintSchema(binding).describe(MenuPath.parse("ip/hotspot/host/make-binding")).kind)
    }

    @Test
    fun theFlagsOfRowsThatWereSeenAreSentAsYesAndNo() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { command ->
            sent += command
            if ("find" in command) "\u0001.id\u0002id\u0002*1\n\u0001passive\u0002bool\u0002false\n\u0003" else ""
        }
        client.call(listOf("/ip/x/set", "=.id=*1", "=passive=true"))
        client.call(listOf("/ip/x/print"))
        client.call(listOf("/ip/x/set", "=.id=*1", "=passive=true"))
        assertEquals(listOf(":put [/ip x set numbers=*1 passive=\"true\"]", ":put [/ip x set numbers=*1 passive=yes]"), sent.filter { it.startsWith(":put") })
    }

    @Test
    fun callsRunOnSeveralConsolesAtOnceAndNoMoreThanTheSizeOfThePool() = runTest {
        val client = client(size = 3) { command ->
            delay(50)
            "[{\"n\":\"$command\"}]"
        }
        val answers = (1..9).map { index -> async { client.call(listOf("/menu$index/print")).rows.single()["n"] } }.awaitAll()
        assertEquals(9, answers.toSet().size)
        assertEquals(3, consoles.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun callsOneAfterAnotherTakeTheOpenConsoleAndTheWarmingOpensTheRest() = runTest {
        val client = client { "[]" }
        repeat(3) { client.call(listOf("/ip/address/print")) }
        assertEquals(1, consoles.size)
        client.warm(backgroundScope)
        runCurrent()
        assertEquals(4, consoles.size)
        client.close()
    }

    @Test
    fun aConsoleThatEndsFailsItsCallAndTheNextCallOpensAnother() = runTest {
        var first = true
        val client = ConsoleClient(1) {
            FakeConsole { "[]" }.also {
                consoles += it
                if (first) {
                    first = false
                    it.close()
                }
            }
        }
        assertFailsWith<ApiConnectionClosedException> { client.call(listOf("/ip/address/print")) }
        assertEquals(LinkState.Reconnecting, client.status.first())
        assertEquals(emptyList(), client.call(listOf("/ip/address/print")).rows)
        assertEquals(LinkState.Up, client.status.first())
        assertEquals(2, consoles.size)
    }

    @Test
    fun aTableThatTheRouterKeepsInCp1251IsReadByTheEncodingOfTheRouter() = runTest {
        val table = bytes("[{\".id\":\"*1\",\"comment\":\"".encodeToByteArray(), ApiEncoding.Windows1251.encode("Привет"), "\"}]".encodeToByteArray())
        val client = ConsoleClient(1, encoding = ApiEncoding.Windows1251) { FakeConsole(bytesOf = ::latin1) { table }.also { consoles += it } }
        assertEquals("Привет", client.call(listOf("/ip/address/print")).rows.single()["comment"])
    }

    @Test
    fun aByteThatIsNotUtf8IsCp1251UnderTheUtf8EncodingWithoutSpoilingTheRestOfTheTable() = runTest {
        val table = bytes("[{\"a\":\"".encodeToByteArray(), "при".encodeToByteArray(), "\",\"b\":\"".encodeToByteArray(), ApiEncoding.Windows1251.encode("при"), "\"}]".encodeToByteArray())
        val client = ConsoleClient(1) { FakeConsole(bytesOf = ::latin1) { table }.also { consoles += it } }
        assertEquals(mapOf("a" to "при", "b" to "при"), client.call(listOf("/ip/address/print")).rows.single())
    }

    @Test
    fun aConsoleThatAsksWhereTheCursorIsGetsTheAnswerBeforeItDrawsItsPrompt() = runTest {
        val client = ConsoleClient(1) { FakeConsole(probing = true) { "{\"name\":\"CHR\"}" }.also { consoles += it } }
        assertEquals("CHR", client.call(listOf("/system/identity/print")).rows.single()["name"])
        assertEquals(listOf("\u001b[100;1R"), consoles.single().answers)
    }

    @Test
    fun aValueIsTypedByTheCodesOfTheEncodingOfTheRouter() = runTest {
        val sent = mutableListOf<String>()
        val client = ConsoleClient(1, encoding = ApiEncoding.Windows1251) { FakeConsole { command -> sent += command; "*1" }.also { consoles += it } }
        assertEquals("*1", client.call(listOf("/ip/address/add", "=comment=Привет")).done["ret"])
        assertTrue("comment=\"\\CF\\F0\\E8\\E2\\E5\\F2\"" in sent.single())
    }

    @Test
    fun aScriptWithACharacterThatTheEncodingHasNoCodeForIsRefusedBeforeItIsTyped() = runTest {
        val client = ConsoleClient(1, encoding = ApiEncoding.Windows1251) { FakeConsole { "" }.also { consoles += it } }
        val refusal = assertFailsWith<DeviceException> { client.call(listOf("/execute", "=script=:put \"😀\"")) }
        assertEquals(ErrorCategory.ArgumentValue, refusal.category)
        assertEquals(LinkState.Up, client.status.first())
    }

    @Test
    fun aCallerThatGivesUpIsNotTakenForTheLossOfTheLink() = runTest {
        val client = client { delay(10_000); "[]" }
        assertFailsWith<TimeoutCancellationException> { withTimeout(1_000) { client.call(listOf("/ip/address/print")) } }
        assertEquals(LinkState.Up, client.status.first())
    }

    @Test
    fun aTransportThatDroppedIsWaitedForAndTheClientIsUpWhenItIsBack() = runTest {
        var back = false
        val client = ConsoleClient(1) {
            if (!back) throw DeviceException(ErrorCategory.ConnectionLost, "connection closed")
            FakeConsole { "[]" }.also { consoles += it }
        }
        assertFailsWith<ApiConnectionClosedException> { client.call(listOf("/ip/address/print")) }
        assertEquals(LinkState.Reconnecting, client.status.first())
        back = true
        assertEquals(emptyList(), client.call(listOf("/ip/address/print")).rows)
        assertEquals(LinkState.Up, client.status.first())
    }

    @Test
    fun aLostLinkComesBackThoughNoWindowAsksForAnything() = runTest {
        var back = false
        val client = ConsoleClient(1) {
            if (!back) error("failed to connect after 10000ms")
            FakeConsole { "{\"name\":\"CHR\"}" }.also { consoles += it }
        }
        client.warm(backgroundScope)
        assertFailsWith<ApiConnectionClosedException> { client.call(listOf("/ip/address/print")) }
        assertEquals(LinkState.Reconnecting, client.status.first())
        back = true
        client.status.first { it == LinkState.Up }
        client.close()
    }

    @Test
    fun aConnectionThatWentDownIsNoticedWithoutAnyCallAndOpenedAgain() = runTest {
        var up = true
        val client = ConsoleClient(1, alive = { up }) { FakeConsole { "{\"name\":\"CHR\"}" }.also { consoles += it } }
        client.warm(backgroundScope)
        client.call(listOf("/system/identity/print"))
        up = false
        client.status.first { it == LinkState.Reconnecting }
        assertTrue(consoles.single().closed)
        up = true
        client.status.first { it == LinkState.Up }
        assertEquals(2, consoles.size)
        client.close()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aConnectionThatStaysDownIsTriedEverySecondSoItIsBackWithTheNetwork() = runTest {
        var up = true
        var tries = 0
        val client = ConsoleClient(1, alive = { up }) {
            if (!up) {
                tries++
                error("failed to connect after 10000ms")
            }
            FakeConsole { "{\"name\":\"CHR\"}" }.also { consoles += it }
        }
        client.warm(backgroundScope)
        client.call(listOf("/system/identity/print"))
        up = false
        client.status.first { it == LinkState.Reconnecting }
        advanceTimeBy(20_000)
        assertTrue(tries >= 15, "$tries tries in 20 s")
        up = true
        advanceTimeBy(1_500)
        assertEquals(LinkState.Up, client.status.first())
        client.close()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun theConsolesParkedInThePoolGoWithTheOneThatWasLost() = runTest {
        val client = client(2) { "[]" }
        client.warm(backgroundScope)
        runCurrent()
        client.call(listOf("/ip/address/print"))
        assertEquals(2, consoles.size)
        consoles.forEach { it.close() }
        assertFailsWith<ApiConnectionClosedException> { client.call(listOf("/ip/address/print")) }
        assertEquals(emptyList(), client.call(listOf("/ip/address/print")).rows)
        assertEquals(3, consoles.size)
        client.close()
    }

    @Test
    fun listenIsRefusedSoTheDriverPollsAndAClosedClientRefusesEverything() = runTest {
        val client = client { "[]" }
        assertFailsWith<ApiTrapException> { client.command(listOf("/ip/address/listen")).toList() }
        assertEquals(emptyList(), client.command(listOf("/tool/traceroute", "=address=127.0.0.1", "=count=1")).toList())
        client.call(listOf("/ip/address/print"))
        client.close()
        assertTrue(consoles.all { it.closed })
        assertFailsWith<ApiConnectionClosedException> { client.call(listOf("/ip/address/print")) }
    }

    @Test
    fun aCommandThatNeverEndsIsAskedARoundAtATime() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            """[{".id":"*FFFFFFFE","name":"total","usage":${listOf(253, 170, 5)[sent.size - 1]}}]"""
        }
        val replies = client.command(listOf("/tool/profile")).take(3).toList()
        assertEquals(listOf("0", "1", "2"), replies.map { it.attributes[".section"] })
        assertEquals(listOf("25.3", "17", "0.5"), replies.map { it.attributes["usage"] })
        assertEquals(List(3) { ":put [:serialize to=json options=json.no-string-conversion [/tool/profile duration=3 as-value]]" }, sent)
    }

    @Test
    fun classicPingReportsTimeoutsAndCountsZeroMillisAsAReply() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { command ->
            sent += command
            val reply = if (sent.size == 1) "    0 127.0.0.1                                  56  64 0ms" else "    0 127.0.0.1                                               timeout"
            "  SEQ HOST                                     SIZE TTL TIME  STATUS\n$reply"
        }
        val replies = client.command(listOf("/ping", "=address=127.0.0.1", "=count=2", "=interval=100ms")).toList().map { it.attributes }
        assertEquals(List(2) { "/ping address=127.0.0.1 interval=100ms count=1" }, sent)
        assertEquals(listOf("0", "1"), replies.map { it["seq"] })
        assertEquals("timeout", replies.last()["status"])
        assertEquals("1", replies.last()["received"])
        assertEquals("50", replies.last()["packet-loss"])
    }

    @Test
    fun earlyRouterOs7PingPrintsOnlyColumnsWithValues() = runTest {
        val answers = listOf(
            "Columns: SEQ, HOST, SIZE, TTL, TIME\nSEQ  HOST       SIZE  TTL  TIME\n  0  127.0.0.1    56   64  29us",
            "Columns: SEQ, STATUS\nSEQ  STATUS\n  0  no route to host",
        )
        val sent = mutableListOf<String>()
        val client = classic { command ->
            sent += command
            answers[sent.lastIndex]
        }
        val replies = client.command(listOf("/tool/ping", "=address=127.0.0.1", "=count=2")).toList().map { it.attributes }
        assertEquals(List(2) { "/tool ping address=127.0.0.1 count=1" }, sent)
        assertEquals("29us", replies.first()["time"])
        assertEquals("127.0.0.1", replies.first()["host"])
        assertEquals("no route to host", replies.last()["status"])
        assertNull(replies.last()["host"])
    }

    @Test
    fun aPingKeepsTheMicrosecondsTheSerializedRowLoses() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            ".id=*0;host=127.0.0.1;seq=0;size=56;time=00:00:00.0000${60 + sent.size};ttl=64"
        }
        val replies = client.command(listOf("/tool/ping", "=address=127.0.0.1", "=count=2")).toList()
        assertEquals(List(2) { ":put [/tool/ping address=127.0.0.1 count=1 as-value]" }, sent)
        assertEquals(listOf("61us", "62us"), replies.map { it.attributes["time"] })
        assertEquals(listOf("0", "1"), replies.map { it.attributes["seq"] })
        assertEquals("2", replies.last().attributes["received"])
    }

    @Test
    fun aLineTooLongForTheConsoleIsRefusedBeforeItIsSent() = runTest {
        val client = client { "[]" }
        val refusal = assertFailsWith<DeviceException> { client.call(listOf("/ip/address/add", "=comment=" + "x".repeat(20_000))) }
        assertEquals(ErrorCategory.ArgumentValue, refusal.category)
        assertTrue(consoles.isEmpty())
    }

    @Test
    fun aRouterThatAsksForANewPasswordIsLeftWithCtrlCAndTheClientSaysSo() = runTest {
        val client = ConsoleClient(1) {
            FakeConsole(stale = "\r\nChange your password (Ctrl-C to skip)\r\nnew password> ") { """{"name":"CHR"}""" }.also { consoles += it }
        }
        assertFalse(client.passwordExpired)
        assertEquals(listOf(mapOf("name" to "CHR")), client.call(listOf("/system/identity/print")).rows)
        assertTrue(client.passwordExpired)
    }

    @Test
    fun aRouterThatShowsItsLicenseFirstIsToldNo() = runTest {
        val client = ConsoleClient(1) {
            FakeConsole(stale = "\r\nDo you want to see the software license? [Y/n]: ") { """{"name":"CHR"}""" }.also { consoles += it }
        }
        assertEquals(listOf(mapOf("name" to "CHR")), client.call(listOf("/system/identity/print")).rows)
        assertEquals(listOf("n"), consoles.single().answers)
    }

    // without free memory to tell, the router refuses to print the whole table
    private fun table(size: Int, sent: MutableList<String> = mutableListOf(), refuses: String? = null, free: Long? = null): suspend (String) -> String = handler@{ command ->
        sent += command
        val pick = PICK.find(command)
        fun printed(row: (Int) -> String, range: IntRange) = Regex(":serialize").findAll(command).joinToString("\n") { range.joinToString(",", "[", "]", transform = row) }
        when {
            "/system/resource" in command -> if (free == null) "!bad command name resource (line 1 column 9)" else printed({ "{\"free-memory\":\"$free\"}" }, 0..0)
            refuses != null && refuses in command -> "!bad parameter $refuses (line 1 column 120)"
            "count-only" in command -> "$size"
            pick != null -> {
                val (from, to) = pick.destructured
                printed({ "{\".id\":\"*$it\"}" }, from.toInt() until minOf(to.toInt(), size))
            }
            free != null -> printed({ "{\".id\":\"*$it\"}" }, 0 until size)
            else -> "!not in portions: $command"
        }
    }

    private val addresses = listOf("/ip/firewall/address-list/print")

    @Test
    fun aBigTableComesInPortionsAndTheRouterNeverBuildsItWhole() = runTest {
        val sent = mutableListOf<String>()
        val client = client(handler = table(5_000, sent))
        val progress = mutableListOf<Pair<Int, Int>>()
        val pages = mutableListOf<String>()
        val rows = client.table(addresses) { read, total, added ->
            progress += read to total
            pages += added.map { it.getValue(".id") }
        }
        assertEquals((0 until 4_000).map { "*$it" }, pages)
        assertEquals((0 until 5_000).map { "*$it" }, rows.map { it[".id"] })
        assertEquals(listOf(0 to 5_000, 2_000 to 5_000, 4_000 to 5_000, 5_000 to 5_000), progress)
        assertEquals("/ip/firewall/address-list/print count-only detail show-sensitive stats-detail", sent.first())
        assertTrue(sent.drop(1).filter { "address-list" in it }.all { "[:pick [/ip/firewall/address-list/find] " in it && " from=\$part" in it })
    }

    @Test
    fun aBigTableTheRouterHasTheMemoryForIsReadAtOnceAfterItsFirstPortion() = runTest {
        val sent = mutableListOf<String>()
        val progress = mutableListOf<Pair<Int, Int>>()
        val rows = client(handler = table(5_000, sent, free = 1_000_000_000)).table(addresses) { read, total, added ->
            progress += read to total
            assertEquals(read, added.size)
            if (read > 0) assertTrue(":pick" in sent.last())
        }
        assertEquals((0 until 5_000).map { "*$it" }, rows.map { it[".id"] })
        assertEquals(1, sent.count { ":pick" in it })
        assertTrue("[/ip/firewall/address-list/print as-value detail show-sensitive]" in sent.last())
        assertEquals(listOf(0 to 5_000, 2_000 to 5_000), progress)
    }

    @Test
    fun aCountOfABigTableIsOneLine() = runTest {
        val sent = mutableListOf<String>()
        assertEquals(mapOf("ret" to "100000"), client(handler = table(100_000, sent)).call(addresses + "=count-only=").done)
        assertEquals(1, sent.size)
    }

    @Test
    fun aBigTableReadAtOnceIsReadAtOnceAgainWithoutAPortion() = runTest {
        val sent = mutableListOf<String>()
        val client = client(handler = table(5_000, sent, free = 1_000_000_000))
        assertEquals(5_000, client.call(addresses).rows.size)
        assertEquals(5_000, client.call(addresses).rows.size)
        assertEquals(1, sent.count { ":pick" in it })
    }

    @Test
    fun aBigTableIsReadWithoutThePlainViewOnceItsFirstPortionShowsThatDetailHasEveryColumnOfIt() = runTest {
        val sent = mutableListOf<String>()
        assertEquals(5_000, client(handler = table(5_000, sent)).call(addresses).rows.size)
        val portions = sent.filter { ":pick" in it }
        assertTrue("/ip/firewall/address-list/print as-value from=\$part" in portions.first())
        assertTrue(portions.drop(1).none { "/ip/firewall/address-list/print as-value from=\$part" in it })
    }

    @Test
    fun aPlainViewWithAColumnDetailLacksStaysInEveryPortion() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            val pick = PICK.find(command)
            when {
                "count-only" in command -> "5000"
                pick == null -> "!bad command name resource (line 1 column 9)"
                else -> {
                    val (from, to) = pick.destructured
                    Regex(":serialize").findAll(command).withIndex().joinToString("\n") { (view, _) ->
                        (from.toInt() until minOf(to.toInt(), 5_000)).joinToString(",", "[", "]") { if (view == 0) "{\".id\":\"*$it\",\"total\":\"1\"}" else "{\".id\":\"*$it\"}" }
                    }
                }
            }
        }
        val rows = client.call(addresses).rows
        assertEquals(5_000, rows.size)
        assertTrue(rows.all { it["total"] == "1" })
        assertTrue(sent.filter { ":pick" in it }.all { "/ip/firewall/address-list/print as-value from=\$part" in it })
    }

    @Test
    fun aBigTableTheRouterHasNoMemoryForGoesOnInPortions() = runTest {
        val sent = mutableListOf<String>()
        assertEquals(5_000, client(handler = table(5_000, sent, free = 1_000_000)).call(addresses).rows.size)
        assertEquals(3, sent.count { ":pick" in it })
    }

    @Test
    fun theCallOfABigTableGoesInPortionsToo() = runTest {
        val sent = mutableListOf<String>()
        assertEquals(5_000, client(handler = table(5_000, sent)).call(addresses).rows.size)
        assertEquals(5, sent.size)
    }

    @Test
    fun aHugeTableTakesNoMoreThanSeventeenPortions() = runTest {
        val sent = mutableListOf<String>()
        val progress = mutableListOf<Int>()
        val rows = client(handler = table(100_000, sent)).table(addresses) { read, total, added ->
            progress += read
            assertEquals(100_000, total)
            if (added.isNotEmpty()) assertEquals("*${read - 1}", added.last()[".id"])
        }
        assertEquals(listOf(0, 128), progress.take(2))
        assertEquals(100_000, progress.last())
        assertEquals(100_000, rows.size)
        assertTrue(rows.indices.all { rows[it][".id"] == "*$it" })
        assertTrue(sent.count { ":pick" in it } <= 17)
    }

    @Test
    fun aReopenedTableShowsItsFirstPageAgainButAPollSkipsIt() = runTest {
        val sent = mutableListOf<String>()
        val client = client(handler = table(35_000, sent, free = 1_000_000_000))
        repeat(2) {
            val pages = mutableListOf<Int>()
            val rows = client.table(addresses) { _, _, added -> pages += added.size }
            assertEquals(listOf(0, 128), pages)
            assertEquals(35_000, rows.size)
        }
        assertEquals(35_000, client.call(addresses).rows.size)
        assertEquals(2, sent.count { ":pick" in it })
    }

    @Test
    fun aQueryIsCountedAndFoundAsTheRowsAreAsked() = runTest {
        val sent = mutableListOf<String>()
        client(handler = table(3_000, sent)).call(addresses + "?list=rd-test")
        assertEquals("/ip/firewall/address-list/print count-only detail show-sensitive stats-detail where list=\"rd-test\"", sent.first())
        assertTrue("[/ip/firewall/address-list/find where list=\"rd-test\"]" in sent[1])
    }

    @Test
    fun nothingIsTypedInOtherConsolesWhileAPortionRuns() = runTest {
        val sent = mutableListOf<String>()
        val portion = CompletableDeferred<Unit>()
        val rows = table(2_500)
        val client = client(size = 2) { command ->
            if (":pick" in command) portion.await()
            sent += command
            if ("identity" in command) "{\"name\":\"CHR\"}" else rows(command)
        }
        val big = async { client.call(addresses).rows }
        testScheduler.advanceUntilIdle()
        val other = async { client.call(listOf("/system/identity/print", "?name=CHR")).rows }
        testScheduler.advanceUntilIdle()
        assertFalse(sent.any { "identity" in it })
        portion.complete(Unit)
        assertEquals(2_500, big.await().size)
        assertEquals(1, other.await().size)
    }

    @Test
    fun nothingIsTypedInOtherConsolesWhileATableIsReadAtOnce() = runTest {
        val sent = mutableListOf<String>()
        val whole = CompletableDeferred<Unit>()
        val rows = table(2_500, free = 1_000_000_000)
        val client = client(size = 2) { command ->
            if ("address-list/print as-value detail show-sensitive]" in command) whole.await()
            sent += command
            if ("identity" in command) "{\"name\":\"CHR\"}" else rows(command)
        }
        val big = async { client.call(addresses).rows }
        testScheduler.advanceUntilIdle()
        val other = async { client.call(listOf("/system/identity/print", "?name=CHR")).rows }
        testScheduler.advanceUntilIdle()
        assertFalse(sent.any { "identity" in it })
        whole.complete(Unit)
        assertEquals(2_500, big.await().size)
        assertEquals(1, other.await().size)
    }

    @Test
    fun aRowAskedByItsIdIsNotCounted() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            "[{\".id\":\"*1\"}]"
        }
        client.call(addresses + "?.id=*1")
        assertEquals(1, sent.size)
    }

    @Test
    fun aSmallTableIsOneLineAndCountedOnce() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            if ("count-only" in command) "3" else "[{\".id\":\"*1\"}]"
        }
        client.call(addresses)
        client.call(addresses)
        assertEquals(1, sent.count { "count-only" in it })
        assertEquals(3, sent.size)
        assertFalse(sent.any { ":pick" in it })
    }

    @Test
    fun aSmallTableThatGrewIsCountedAgain() = runTest {
        val sent = mutableListOf<String>()
        var count = 3
        val client = client { command ->
            sent += command
            when {
                "count-only" in command -> "$count"
                ":pick" in command -> "[{\".id\":\"*1\"}]"
                else -> "[" + (1..count).joinToString(",") { "{\".id\":\"*$it\"}" } + "]"
            }
        }
        client.call(addresses)
        count = 2_500
        client.call(addresses)
        assertEquals(1, sent.count { "count-only" in it })
        client.call(addresses)
        assertEquals(2, sent.count { "count-only" in it })
        assertTrue(":pick" in sent.last())
    }

    @Test
    fun aViewTheMenuRefusesIsLearntOnTheCount() = runTest {
        val sent = mutableListOf<String>()
        val client = client(handler = table(5_000, sent, "show-sensitive"))
        assertEquals(5_000, client.call(addresses).rows.size)
        assertEquals(1, sent.count { "show-sensitive" in it && "address-list" in it })
        assertTrue("count-only" in sent.first())
        assertEquals(6, sent.size)
    }

    @Test
    fun aRowThatWentDuringTheReadingAsksThePortionAgain() = runTest {
        val rows = table(3_000)
        var fails = 2
        val client = client { command -> if (":pick" in command && fails-- > 0) "!interrupted" else rows(command) }
        assertEquals(3_000, client.call(addresses).rows.size)
    }

    @Test
    fun aRowThatWentBetweenTheViewsOfAPortionAsksThePortionAgain() = runTest {
        val rows = table(3_000)
        var fails = 1
        val client = client { command -> if (":pick" in command && fails-- > 0) "![{\".id\":\"*1\"}]\r\ninterrupted" else rows(command) }
        assertEquals(3_000, client.call(addresses).rows.size)
    }

    @Test
    fun aPreparedChangeCannotFollowTheNextConsoleInThePoolOrSafeMode() = runTest {
        val connection = object : SshLink() {
            override var connected = true
        }
        val writes = mutableListOf<String>()
        val client = client(size = 1) { command ->
            writes += command
            ""
        }
        val change = listOf("/ip/address/set", "=.id=*1", "=comment=checked")
        try {
            withContext(connection) { client.call(change) }
            connection.connected = false
            assertFailsWith<DeviceException> { withContext(connection) { client.call(change) } }
            assertTrue(client.safeMode.enter())
            assertFailsWith<DeviceException> { withContext(connection) { client.call(change) } }
            assertEquals(1, writes.size)
            client.call(change)
            assertEquals(2, writes.size)
        } finally {
            client.close()
        }
    }

    @Test
    fun aBigTableGoesOnWhileSafeModeHoldsAConsole() = runTest {
        val client = client(handler = table(3_000))
        assertTrue(assertNotNull(client.safeMode).enter())
        assertEquals(3_000, withTimeout(60_000) { client.call(addresses) }.rows.size)
    }

    @Test
    fun aBigTableStartedWhileSafeModeIsBeingTakenGoesOn() = runTest {
        val client = client(handler = table(3_000))
        val entering = async { assertNotNull(client.safeMode).enter() }
        val rows = async { client.call(addresses).rows }
        assertTrue(entering.await())
        assertEquals(3_000, withTimeout(60_000) { rows.await() }.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aChangeThatWaitedOutTheLeavingOfSafeModeTakesAConsoleOfThePoolLikeAnyOther() = runTest {
        var running = 0
        var together = false
        val client = client(size = 1) { command ->
            if (running++ > 0) together = true
            delay(1_000)
            running--
            if ("print" in command) "[]" else ""
        }
        val safe = assertNotNull(client.safeMode)
        assertTrue(safe.enter())
        val first = async { client.call(listOf("/ip/address/set", "=.id=*1", "=comment=a")) }
        runCurrent()
        val leaving = async { safe.commit() }
        runCurrent()
        val second = async { client.call(listOf("/ip/address/set", "=.id=*2", "=comment=b")) }
        runCurrent()
        val read = async { client.call(listOf("/ip/address/print", "=.proplist=address")) }
        awaitAll(first, leaving, second, read)
        assertFalse(together, "two lines were typed into one console at once")
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aChangeMadeWhileSafeModeIsRolledBackWaitsForTheRollBack() = runTest {
        val rolledBack = mutableListOf<Boolean>()
        val client = client(size = 2) { command ->
            if ("*2" in command) rolledBack += consoles.first().closed
            delay(1_000)
            ""
        }
        val safe = assertNotNull(client.safeMode)
        assertTrue(safe.enter())
        val first = async { client.call(listOf("/ip/address/set", "=.id=*1", "=comment=a")) }
        runCurrent()
        val leaving = async { safe.rollback() }
        runCurrent()
        val second = async { client.call(listOf("/ip/address/set", "=.id=*2", "=comment=b")) }
        awaitAll(first, leaving, second)
        assertEquals(listOf(true), rolledBack)
    }

    @Test
    fun aPortionThatIsNotRowsIsAnErrorOfTheDevice() = runTest {
        val client = client { command -> if ("count-only" in command) "3000" else "the console printed something else" }
        assertEquals(ErrorCategory.Api, assertFailsWith<DeviceException> { client.call(addresses) }.category)
    }

    @Test
    fun safeModeEndsWithTheConnectionItWasTakenOnThoughAnotherOneIsOpenByThen() = runTest {
        val client = client(size = 2) { "[]" }
        client.warm(backgroundScope)
        assertTrue(client.safeMode.enter())
        val holder = consoles.first { it.safe }
        consoles.forEach { it.connected = false }
        withTimeout(5_000) { client.safeMode.active.first { !it } }
        assertTrue(holder.closed)
        assertEquals(emptyList(), client.call(listOf("/ip/address/print")).rows)
        client.close()
    }

    @Test
    fun theConsoleOfSafeModeThatWentDownLeavesThePoolWhole() = runTest {
        val rows = table(3_000)
        val client = client { command -> if ("comment" in command) "~" else rows(command) }
        assertTrue(assertNotNull(client.safeMode).enter())
        consoles.single().close()
        assertFailsWith<ApiConnectionClosedException> { client.call(listOf("/ip/address/set", "=.id=*1", "=comment=a")) }
        assertEquals(3_000, withTimeout(60_000) { client.call(addresses) }.rows.size)
    }

    @Test
    fun aConsoleThatDidNotTakeSafeModeInTimeIsNotUsedAgain() = runTest {
        val client = ConsoleClient(1) { Deaf().also { deaf += it } }
        assertFalse(assertNotNull(client.safeMode).enter())
        assertTrue(deaf.single().closed)
    }

    @Test
    fun aChangeWhoseEchoStoodStillIsGivenUpInSecondsAndNotTypedAgain() = runTest {
        var runs = 0
        val client = client { command -> if ("comment" in command) "~echo".also { runs++ } else "" }
        withTimeout(30_000) { assertFailsWith<ApiConnectionClosedException> { client.call(listOf("/ip/address/set", "=.id=*1", "=comment=a")) } }
        assertEquals(1, runs)
    }

    @Test
    fun aReadWhoseEchoStoodStillIsAskedAgainOnAnotherConsole() = runTest {
        var stalls = 1
        val client = client { command -> if ("identity" in command && stalls-- > 0) "~echo" else "{\"name\":\"CHR\"}" }
        assertEquals("CHR", withTimeout(30_000) { client.call(listOf("/system/identity/print")) }.rows.single()["name"])
        assertTrue(consoles.first().closed)
    }

    @Test
    fun aScriptIsNotTypedAgainAfterTheConsoleCrashed() = runTest {
        var runs = 0
        val client = client {
            runs++
            "!Console has crashed, attempting to reconnect... success"
        }
        assertFailsWith<ApiTrapException> { client.call(listOf("/execute", "=script=:put 1")) }
        assertEquals(1, runs)
    }

    @Test
    fun aRefusedLoginEndsTheClientInsteadOfTryingForEver() = runTest {
        var refused = false
        val client = ConsoleClient(1) {
            if (refused) throw DeviceException(ErrorCategory.PermissionDenied, "invalid user name or password")
            FakeConsole { "{\"name\":\"CHR\"}" }.also { consoles += it }
        }
        client.warm(backgroundScope)
        client.call(listOf("/system/identity/print"))
        refused = true
        consoles.single().close()
        assertFailsWith<ApiConnectionClosedException> { client.call(listOf("/system/identity/print")) }
        client.status.first { it == LinkState.Closed }
    }

    private fun past(command: String, rows: Int) = PICK.find(command)?.let { it.groupValues[2].toInt() - it.groupValues[1].toInt() > rows } ?: true

    @Test
    fun aPortionThatRowsKeepLeavingIsAskedInHalves() = runTest {
        val rows = table(3_000)
        val client = client { command -> if (":pick" in command && past(command, 500)) "!interrupted" else rows(command) }
        assertEquals(3_000, client.call(addresses).rows.size)
    }

    @Test
    fun aTableOfOneAnswerThatRowsKeepLeavingIsAskedInHalves() = runTest {
        val rows = table(1_500)
        val client = client { command -> if ("count-only" !in command && past(command, 500)) "!interrupted" else rows(command) }
        assertEquals(1_500, client.call(addresses).rows.size)
    }

    @Test
    fun aTableThatKeepsChangingEndsWithTheWordsOfTheRouter() = runTest {
        val client = client { command -> if ("count-only" in command) "3000" else "!interrupted" }
        assertEquals("interrupted", assertFailsWith<ApiTrapException> { client.call(addresses) }.message)
    }

    @Test
    fun aRowThatComesTwiceWhenTheTableMovesIsOneRow() = runTest {
        val client = client { command ->
            val from = PICK.find(command)?.groupValues?.get(1)?.toInt()
            when {
                "count-only" in command -> "2500"
                from == 0 -> "[{\".id\":\"*1\"},{\".id\":\"*2\"}]"
                else -> "[{\".id\":\"*2\"},{\".id\":\"*3\"}]"
            }
        }
        assertEquals(listOf("*1", "*2", "*3"), client.call(addresses).rows.map { it[".id"] })
    }

    @Test
    fun aMenuWithoutFromIsReadWholeAndNotCountedAgain() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            when {
                "count-only" in command -> "3000"
                ":pick" in command -> "!bad parameter from (line 1 column 38)"
                else -> "[{\".id\":\"*1\"},{\".id\":\"*2\"}]"
            }
        }
        val log = listOf("/log/print")
        val progress = mutableListOf<Int>()
        assertEquals(2, client.table(log) { read, _, _ -> progress += read }.size)
        assertEquals(listOf(0), progress)
        assertEquals(4, sent.size)
        assertEquals(2, client.call(log).rows.size)
        assertEquals(5, sent.size)
    }

    @Test
    fun aReadInterruptedByACrashOfTheConsoleIsAskedOnceMore() = runTest {
        var crashes = 1
        val client = client { command ->
            when {
                "count-only" in command -> "!bad parameter count-only (line 1 column 25)"
                crashes-- > 0 -> "!Console has crashed, attempting to reconnect... success"
                else -> "{\"name\":\"CHR\"}"
            }
        }
        assertEquals(listOf(mapOf("name" to "CHR")), client.call(listOf("/system/identity/print")).rows)
    }

    @Test
    fun aConsoleThatAsksToRestartTheOthersIsLeftWithoutAnAnswerUntilItGoesOnByItself() = runTest {
        val typed = mutableListOf<String>()
        val console = BusyConsole(typed)
        val client = ConsoleClient(1) { console }
        assertEquals(mapOf("ret" to "*4A"), client.call(listOf("/ip/address/add", "=address=192.0.2.1/24")).done)
        assertEquals(emptyList(), typed.filter { it == "y" || it == "n" })
        assertEquals(LinkState.Up, client.status.first())
    }

    @Test
    fun aQuickLineOfRouterOs6WaitsOutTheQuestionOfABusyConsole() = runTest {
        val typed = mutableListOf<String>()
        val client = ConsoleClient(1, Dialect.Classic) { BusyConsole(typed, reply = "\u0001.id\u0002id\u0002*1\n\u0003", pauseMillis = 15_000) }
        assertEquals(listOf(mapOf(".id" to "*1")), client.call(listOf("/ip/address/print", "?.id=*1")).rows)
        assertEquals(emptyList(), typed.filter { it == "y" || it == "n" })
    }

    @Test
    fun aRowsAnswerThatACrashOfTheConsoleCutIsAskedOnceMore() = runTest {
        var crashes = 1
        val client = client { command ->
            when {
                "count-only" in command -> "!bad parameter count-only (line 1 column 25)"
                crashes-- > 0 -> "[{\".id\":\"*1\",\"name\":Console has crashed, attempting to reconnect... success"
                else -> "{\"name\":\"CHR\"}"
            }
        }
        assertEquals(listOf(mapOf("name" to "CHR")), client.call(listOf("/system/identity/print")).rows)
    }

    @Test
    fun aChangeInterruptedByACrashOfTheConsoleIsNotRepeated() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            "!Console has crashed, attempting to reconnect... success"
        }
        assertFailsWith<ApiTrapException> { client.call(listOf("/ip/address/add", "=address=192.0.2.1/24")) }
        assertEquals(1, sent.size)
    }

    @Test
    fun aBigTableOfRouterOs6ComesInPortionsToo() = runTest {
        val sent = mutableListOf<String>()
        val client = classic { command ->
            sent += command
            val pick = PICK.find(command)
            when {
                "count-only" in command -> "3000"
                pick == null -> "!not in portions: $command"
                else -> (pick.groupValues[1].toInt() until minOf(pick.groupValues[2].toInt(), 3_000)).joinToString("\n") { "\u0001.id\u0002id\u0002*$it\n\u0003" }
            }
        }
        val progress = mutableListOf<Int>()
        assertEquals(3_000, client.table(listOf("/ip/address/print")) { read, _, added ->
            progress += read
            if (read in 1 until 3_000) assertEquals("*${read - 1}", added.last()[".id"])
        }.size)
        assertEquals(listOf(0, 128, 2_128, 3_000), progress)
        assertTrue(":foreach i in=[:pick [/ip address find] 2128 4128] do={" in sent.last())
    }

    @Test
    fun aClassicMacSessionKeepsReadingShortPagesEvenWhenTheRouterHasMemory() = runTest {
        val starts = mutableListOf<Int>()
        val client = ConsoleClient(1, Dialect.Classic, shortPages = true) {
            FakeConsole { command ->
                when {
                    "count-only" in command -> "360"
                    "free-memory" in command -> "\u0001free-memory\u0002num\u0002100000000\n\u0003"
                    else -> {
                        val pick = requireNotNull(PICK.find(command))
                        val from = pick.groupValues[1].toInt()
                        val end = pick.groupValues[2].toInt()
                        starts += from
                        assertEquals(128, end - from)
                        (from until minOf(end, 360)).joinToString("\n") { "\u0001.id\u0002id\u0002*$it\n\u0003" }
                    }
                }
            }
        }
        val words = listOf("/ip/address/print")
        val progress = mutableListOf<Int>()
        val first = client.table(words) { read, _, _ -> progress += read }
        assertEquals((0 until 360).map { "*$it" }, first.map { it[".id"] })
        assertEquals(listOf(0, 128, 256, 360), progress)
        assertEquals(first, client.call(words).rows)
        assertEquals(listOf(0, 128, 256, 0, 128, 256), starts)
    }

    @Test
    fun aRouterThatSaysNothingForTwoMinutesIsLostAndOneThatKeepsTalkingIsNot() = runTest {
        val client = client(size = 1) { "~" }
        assertEquals("the router did not answer in 120 s", assertFailsWith<ApiConnectionClosedException> { client.call(listOf("/ip/address/add", "=address=192.0.2.1/24")) }.message)
        assertEquals(LinkState.Reconnecting, client.status.first())
        val slow = ConsoleClient(1) { DrippingConsole(chunks = 6, millis = 100_000) }
        assertTrue(slow.call(listOf("/ip/address/add", "=address=192.0.2.1/24")).done["ret"].orEmpty().endsWith("*1"))
    }

    @Test
    fun aWatchComesBackAfterALostConsoleAndEndsWithTheClient() = runTest {
        val client = client { "[]" }
        var tries = 0
        val seen = client.each<Int> {
            if (tries++ < 3) throw ApiConnectionClosedException("lost")
            emit(tries)
        }.toList()
        assertEquals(listOf(4), seen)
        client.close()
        assertFailsWith<ApiConnectionClosedException> { client.each<Int> { throw ApiConnectionClosedException("closed") }.toList() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aWatchIsBackWithTheLinkHoweverLongTheLinkStayedDown() = runTest {
        var up = true
        val client = ConsoleClient(1, alive = { up }) {
            if (!up) error("failed to connect after 10000ms")
            FakeConsole { "{\"name\":\"CHR\"}" }.also { consoles += it }
        }
        client.warm(backgroundScope)
        val answered = mutableListOf<Long>()
        backgroundScope.launch {
            client.each<Unit> { link ->
                while (true) {
                    link.call(listOf("/system/identity/print"))
                    answered += currentTime
                    delay(1_000)
                }
            }.collect { }
        }
        runCurrent()
        up = false
        advanceTimeBy(285_000)
        up = true
        val back = currentTime
        advanceTimeBy(3_000)
        assertTrue(answered.last() > back, "the watch asked ${answered.last() - back} ms after the link was back")
        client.close()
    }

    @Test
    fun aPasswordIsChangedWithTheCommandOfTheConsole() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            ""
        }
        client.call(listOf("/password", "=old-password=old", "=new-password=Nw 1", "=confirm-new-password=Nw 1"))
        assertEquals(listOf("/password old-password=old new-password=\"Nw 1\" confirm-new-password=\"Nw 1\""), sent)
    }

    private class Lists(private val rates: Boolean) : NativeObjects {
        override suspend fun read(spec: PackNative, limit: Int?): List<Item>? = when (spec.handler) {
            listOf(20L, 0L) -> listOf(Item("*1", mapOf("name" to "ether1") + if (rates) mapOf("tx-bits-per-second" to "151880", "rx-bits-per-second" to "102400") else emptyMap()))
            listOf(24L, 2L) -> listOf(
                Item("#0", mapOf("uptime" to "3725", "cpu-load" to "7", "free-memory" to "56012", "total-memory" to "131072", "free-hdd-space" to "110592", "total-hdd-space" to "131072")),
            )
            else -> null
        }

        override fun close() = Unit
    }

    private fun overWinBoxPort(window: NativeObjects, sent: MutableList<String>) = RouterOsSession(
        client { command ->
            sent += command
            "[{\"name\":\"ether1\",\"tx-bits-per-second\":1,\"rx-bits-per-second\":2}]"
        },
        DeviceInfo(Platform.RouterOs, "lab", "7.25", "mipsbe", "RB951Ui-2HnD", setOf("routeros"), setOf("read", "write")),
        Capabilities(false, false, false, SafeModeKind.None, terminal = true, files = false, export = true, menuContents = false),
        native = object : NativeSide {
            override suspend fun open(port: Int) = window

            override val sessionPort = 8291
        },
    )

    @Test
    fun overTheWinBoxPortTheRatesAndTheResourcesComeFromItsWindows() = runTest {
        val sent = mutableListOf<String>()
        val session = overWinBoxPort(Lists(rates = true), sent)
        val rounds = session.run(MenuPath.parse("interface"), "monitor-traffic", mapOf("interface" to "ether1")).take(2).toList()
        assertEquals(listOf("151880", "151880"), rounds.map { it["tx-bits-per-second"] })
        assertEquals(listOf("0", "1"), rounds.map { it[".section"] })
        val resource = session.watchSettings(MenuPath.parse("system/resource"), listOf("uptime", "cpu-load", "free-memory", "total-memory")).first()
        assertEquals(mapOf("uptime" to "01:02:05", "cpu-load" to "7", "free-memory" to "57356288", "total-memory" to "134217728"), resource.values.filterKeys { it in setOf("uptime", "cpu-load", "free-memory", "total-memory") })
        assertTrue(sent.isEmpty(), "$sent")
    }

    @Test
    fun aListWithoutTheRatesLeavesTheRoundsToTheConsole() = runTest {
        val sent = mutableListOf<String>()
        val round = overWinBoxPort(Lists(rates = false), sent).run(MenuPath.parse("interface"), "monitor-traffic", mapOf("interface" to "ether1")).first()
        assertEquals("1", round["tx-bits-per-second"])
        assertTrue(sent.single().contains("/interface/monitor-traffic interface=ether1 once"), "$sent")
    }

    private fun loginConsole(asks: Boolean = true, version: String? = null, handler: suspend (String) -> String) = object : SshSession {
        override suspend fun exec(command: String) = error("no commands")
        override suspend fun process(command: String) = error("no process")
        override suspend fun sftp() = error("no files")
        override suspend fun forward(host: String, port: Int) = error("no forward")
        override suspend fun shell(term: String, columns: Int, rows: Int) =
            FakeConsole(stale = version?.let { "\r\n  MikroTik RouterOS $it (c) MikroTik\r\n$PROMPT_TEXT" }.orEmpty(), asks = asks, handler = handler).also { consoles += it }

        override fun close() = Unit
    }

    private val side = object : NativeSide {
        override val sessionPort = 8291
        override suspend fun open(port: Int) = error("no windows yet")
    }

    @Test
    fun theGreetingRetriesALostShellButKeepsPermissionErrorsAndCancellation() = runTest {
        val ssh = loginConsole { """{"version":"7.25","identity":"lab","architecture":"x86_64","board":"CHR"}""" }
        var opens = 0
        fun interrupted(error: Exception) = object : SshSession by ssh {
            override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel {
                if (++opens == 1) throw error
                return ssh.shell(term, columns, rows)
            }
        }
        val reset = interrupted(DeviceException(ErrorCategory.ConnectionLost, "reset"))
        val session = assertNotNull(connectRouterOsConsole(reset, "tester", this, native = side, consoles = 1))
        try {
            assertEquals(2, opens)
            assertEquals("lab", session.device.identity)
        } finally {
            session.close()
        }
        opens = 0
        val denied = interrupted(DeviceException(ErrorCategory.PermissionDenied, "denied"))
        assertFailsWith<DeviceException> { connectRouterOsConsole(denied, "tester", this, native = side) }
        assertEquals(1, opens)
        opens = 0
        val cancelled = interrupted(CancellationException("cancelled"))
        assertFailsWith<CancellationException> { connectRouterOsConsole(cancelled, "tester", this, native = side) }
        assertEquals(1, opens)
    }

    @Test
    fun aClassicSettingsProbeKeepsSyntaxErrorsAndRetriesOnlyReads() = runTest {
        val shell = FakeConsole(stale = "\r\n  MikroTik RouterOS 6.49.23\r\n$PROMPT_TEXT", asks = false) { command ->
            when {
                "count-only" in command -> "!expected end of command (line 1 column 33)"
                "find" in command -> "!bad command name find (line 1 column 30)"
                " get" in command -> "\u0001servers\u0002str\u0002192.0.2.1\n\u0003"
                else -> "!failure: read only"
            }
        }
        val client = ConsoleClient(1, Dialect.Classic) { shell }
        val settings = listOf("/ip/settings/print")
        val count = assertFailsWith<ApiTrapException> { client.call(settings + "=count-only=") }
        assertEquals("unknown parameter", count.message)
        assertTrue(shell.history.first().startsWith(":put "))
        assertEquals("192.0.2.1", client.call(settings).rows.single()["servers"])
        assertEquals(2, shell.history.count { "find" in it })
        assertFailsWith<ApiTrapException> { client.call(listOf("/ip/dns/set", "=servers=192.0.2.2")) }
        assertEquals(1, shell.history.count { "/ip dns set " in it })
        client.close()
    }

    @Test
    fun aRouterOs6LoginReadsRightsAndEnabledPackagesInOneCall() = runTest {
        val ssh = loginConsole(asks = false, version = "6.49.23") { command ->
            when {
                "/system resource get" in command -> {
                    assertTrue("/system package find where disabled=no" in command)
                    assertTrue("/user group get" in command)
                    "architecture-name=arm;board-name=RB4011;version=6.49.23\nlab\nsoftware-id=test\nread;test;!write\nsystem\nwireless"
                }
                "/ip service find" in command -> "\u0001name\u0002str\u0002winbox\n\u0003"
                else -> error(command)
            }
        }
        val session = assertNotNull(connectRouterOsConsole(ssh, "tester", this, native = side, consoles = 1))
        try {
            assertEquals(1, consoles.single().history.size)
            assertEquals(setOf("system", "wireless"), session.device.packages)
            assertEquals(setOf("read", "test"), session.device.policies)
            val rows = session.watch(MenuPath.parse("ip/service")).first { it is ListEvent.Snapshot } as ListEvent.Snapshot
            assertEquals("winbox", rows.items.single()["name"])
            val script = consoles.single().history.last()
            assertTrue(script.startsWith("{\r:put ") && script.endsWith("\r}"))
            assertTrue(script.split('\r').all { it.length < 80 })
        } finally {
            session.close()
        }
    }

    @Test
    fun aRouterOs6GreetingSkipsSerializationAndReusesTheFirstConsole() = runTest {
        val commands = mutableListOf<String>()
        val ssh = loginConsole(asks = false, version = "6.49.23") { command ->
            commands += command
            when {
                command.startsWith("{") -> "!no such item"
                command.startsWith(":put [/system resource get]") ->
                    "architecture-name=arm;board-name=cAP ac;version=6.49.23 (stable)\nlab-ap\nsoftware-id=test"
                "/system package find" in command -> "system\nwireless"
                "/user group get" in command -> "read;test;!write"
                "/user get" in command -> "read"
                else -> error(command)
            }
        }
        val session = assertNotNull(connectRouterOsConsole(ssh, "tester", this, native = side, consoles = 1))
        try {
            assertEquals(1, consoles.size)
            assertEquals("lab-ap", session.device.identity)
            assertEquals("6.49.23 (stable)", session.device.version)
            assertEquals("arm", session.device.architecture)
            assertEquals("cAP ac", session.device.board)
            assertEquals("test", session.device.id)
            assertEquals(setOf("system", "wireless"), session.device.packages)
            assertEquals(setOf("read", "test"), session.device.policies)
            assertFalse(session.capabilities.menuContents)
            assertTrue(commands.none { ":serialize" in it })
        } finally {
            session.close()
        }
    }

    @Test
    fun aClassicLoginUsesTheSettingsDirectlyAndKeepsTheFirstCompleteResource() = runTest {
        for ((version, first) in listOf("7.12.1 (stable)" to "", "7.12.1 (stable)" to "!syntax error", "6.49.19" to null)) {
            var reads = 0
            val ssh = loginConsole(asks = version.startsWith("7.")) { command ->
                when {
                    command == ":put [/system resource get version]" -> version
                    "/system/resource/get version" in command -> "!syntax error"
                    "/system/identity/print" in command -> "!syntax error"
                    command == recordLine("/system resource get") -> {
                        reads++
                        if (reads == 1 && first != null) first
                        else "\u0001version\u0002str\u0002$version\n\u0001architecture-name\u0002str\u0002arm\n\u0001board-name\u0002str\u0002cAP ac\n\u0003"
                    }
                    command == recordLine("/system identity get") -> "\u0001name\u0002str\u0002lab-ap\n\u0003"
                    command == recordLine("/system license get") -> "\u0001software-id\u0002str\u0002test\n\u0003"
                    command == recordLine("/system device-mode get") -> "!bad command name device-mode"
                    "count-only" in command -> "!bad parameter count-only"
                    "/system package find" in command -> "\u0001name\u0002str\u0002routeros\n\u0003"
                    "/user" in command -> "!not enough permissions"
                    else -> error(command)
                }
            }
            val session = assertNotNull(connectRouterOsConsole(ssh, "tester", this, native = side, consoles = 1))
            try {
                assertEquals(Platform.RouterOs, session.device.platform)
                assertEquals(version, session.device.version)
                assertEquals("lab-ap", session.device.identity)
                assertEquals("cAP ac", session.device.board)
                assertEquals("test", session.device.id)
                assertEquals(setOf("routeros"), session.device.packages)
                assertTrue(session.device.deviceMode.isEmpty())
                assertEquals(version.startsWith("7."), session.capabilities.menuContents, version)
                assertNotNull(session.terminalSession)
                assertEquals(if (first == null) 1 else 2, reads)
            } finally {
                session.close()
            }
        }
    }

    @Test
    fun anUnrecognizedConsoleIsLeftToTheTerminal() = runTest {
        val ssh = loginConsole { "!syntax error" }
        assertNull(connectRouterOsConsole(ssh, "tester", this))
        assertTrue(consoles.all { it.closed })
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun nativeLoginKeepsOneConsoleAndOpensTheRestOnlyOnDemand() = runTest {
        val commands = mutableListOf<String>()
        val ssh = loginConsole { command ->
            commands += command
            when {
                "/system/resource/get version" in command -> """{"version":"7.25","identity":"lab","architecture":"x86_64","board":"CHR"}"""
                else -> error(command)
            }
        }
        val session = assertNotNull(connectRouterOsConsole(ssh, "tester", this, native = side))
        try {
            runCurrent()
            assertEquals("lab", session.device.identity)
            assertEquals(1, consoles.size)
            assertEquals(1, commands.size)
        } finally {
            session.close()
        }
    }

    @Test
    fun oneLineReadsTheDeviceOfARouterThatSerializes() = runTest {
        val sent = mutableListOf<String>()
        val client = client { command ->
            sent += command
            """{"version":"7.25 (stable)","architecture":"x86_64","board":"CHR","identity":"rd-test","policy":["local","read","write","!sniff"],""" +
                """"packages":["routeros","container"],"mode":{"mode":"enterprise","container":false},"id":"rd-test-id"}"""
        }
        val device = assertNotNull(deviceAtOnce(client, "rd-radius+ct", ApiEncoding.Utf8))
        assertEquals(listOf("rd-test", "7.25 (stable)", "x86_64", "CHR", "rd-test-id"), listOf(device.identity, device.version, device.architecture, device.board, device.id))
        assertEquals(setOf("routeros", "container"), device.packages)
        assertEquals(setOf("local", "read", "write"), device.policies)
        assertEquals(mapOf("mode" to "enterprise", "container" to "false"), device.deviceMode)
        assertEquals(1, sent.size)
        assertTrue(":local u \"rd-radius\"" in sent.single(), sent.single())
        // an identity such as 007 or 1.10 stays a string
        assertTrue("options=json.no-string-conversion" in sent.single(), sent.single())
    }

    @Test
    fun aRouterThatCannotRunTheLineGoesTheLongWay() = runTest {
        assertNull(deviceAtOnce(client { """{"version":"7.25.0","identity":"lab"}""" }, "admin", ApiEncoding.Utf8))
        assertEquals(null, deviceAtOnce(client { "!syntax error (line 1 column 30)" }, "admin", ApiEncoding.Utf8))
        assertEquals(null, deviceAtOnce(client { """{"version":"7.16.2 (stable)","identity":"rd-test"}""" }, "admin", ApiEncoding.Utf8))
        assertEquals(null, deviceAtOnce(client { "not json" }, "admin", ApiEncoding.Utf8))
    }
}
