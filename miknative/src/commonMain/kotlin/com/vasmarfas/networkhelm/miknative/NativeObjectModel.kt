package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.discovery.formatIpv6
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.duration
import com.vasmarfas.networkhelm.model.matches
import com.vasmarfas.networkhelm.packs.NATIVE_NO_KEY
import com.vasmarfas.networkhelm.packs.PRESENCE
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.packs.PackNativeField
import com.vasmarfas.networkhelm.packs.PackNativeRef
import com.vasmarfas.networkhelm.packs.PackQuery
import com.vasmarfas.networkhelm.packs.QUERY_NO_COMMAND
import com.vasmarfas.networkhelm.routeros.RouterOsLogin
import com.vasmarfas.networkhelm.session.NativeObjects
import com.vasmarfas.networkhelm.session.NativeRead
import com.vasmarfas.networkhelm.session.NativeRun
import com.vasmarfas.networkhelm.session.NativeSide
import com.vasmarfas.networkhelm.session.RouterFacts
import com.vasmarfas.networkhelm.session.RouterMark
import com.vasmarfas.networkhelm.session.keepsWindow
import com.vasmarfas.networkhelm.uidefs.TYPE_FIELD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val GET_ALL = 0xFE0004L
private const val GET_SINGLETON = 0xFE000DL
private const val FLAGS = 0xFE000C
private const val GET_ALL_FLAGS = 0x10000005L
private const val RECORDS = 0xFE0002
private const val CONTINUATION = 0xFE0003
private const val CONTINUATION_RAW = 0xFE0015
private const val ELEMENT_ID = 0xFE0001
private const val FINISHED = 0xFE000B
private const val OBJECT_REF = 0xFE0026
private const val NO_MORE = 0xFE0004L
private const val NOT_PERMITTED = 0xFE0009L
private const val SET_SINGLETON = 0xFE000EL
private const val SET_RECORD = 0xFE0003L
private const val ADD = 0xFE0005L
private const val REMOVE = 0xFE0006L
private const val MOVE = 0xFE0007L
private const val BEFORE = 0xFE0005
// the first number of every handler of the routing process: OSPF, BGP, the tables and the rules
private const val ROUTING = 44L
private const val PAGES = 2_000
// the numbers a router gives the reads it keeps for a source
private val KEPT_READS = 0xFFFFF001L..0xFFFFFFFCL
private const val STOP_READ = 0xFE0018L
private const val SUBSCRIBE = 0xFE0012L
private const val UNSUBSCRIBE = 0xFE0013L
private const val CREDIT = 0xFE0017L
private const val GONE = 0xFE0013
private const val CREDITS = 0xFF0012
private const val FIRST_STATE = 0xFF0017
private const val DUMP_CREDITS = 1_000L
private const val WINDOW_CREDITS = 8_192L
private const val QUIET_GAPS = 5
private const val MAC_BYTES = 6
internal const val ADDRESS_V4 = 0xFEFF20
internal const val ADDRESS_V6 = 0xFEFF21
internal const val ADDRESS_INTERFACE = 0xFEFF22
internal const val ADDRESS_VRF = 0xFEFF23
internal const val ADDRESS_LENGTH = 0xFEFF25
internal const val ADDRESS_NAME = 0xFEFF26
internal const val ADDRESS_DISTINGUISHER = 0xFEFF27
internal const val ADDRESS_MAC = 0xFEFF2F
// an optional field that names a row holds this number while no row is chosen, as the interface of a server of a DHCPv6 relay
private const val NO_ROW = 0xFFFFFFFFL
private const val DAY_SECONDS = 86_400L
private const val HOUR_SECONDS = 3_600L
private const val KIBI = 1024
private val NAMES_FRESH = 30.seconds
private val START_FRESH = 1.seconds
private val TABLE_PAGE = 120.milliseconds
private const val START_ROWS = 256
private const val START_TABLES = 16
private val FACT_WAIT = 3.seconds
private val PROBE_WAIT = 4.seconds
// a query nobody started may leave its poll unanswered, while a handler the router lacks refuses at once
private val QUERY_PROBE_WAIT = 500.milliseconds
private val LOG_WAIT = 300.milliseconds
private val DUMP_FIRST = 2.seconds
private val DUMP_QUIET = 200.milliseconds
private val WINDOW_QUIET = 50.milliseconds
private val WINDOW_WAIT = 400.milliseconds
// the router groups the events of 200 ms, and the removals of a read come in the first group after its end
private val DUMP_SETTLE = 600.milliseconds
private const val ROW_COUNT = 0xFE0019
private const val STATE_END = 0xFF000B
private const val NO_ELEMENT = 0xFFFFFFFFL
private val SYSTEM_INFO = listOf(13L, 4L)
private val QUICK_SET = listOf(120L)
private val INTERFACES = listOf(20L, 0L)
private const val INFO_COMMAND = 7
private const val WORD_COMMAND = 5
// the files of the web interface: the list of the descriptions and each description, which WinBox takes over this port
private val RESOURCES = listOf(2L, 2L)
private const val OPEN_RESOURCE = 7
private const val READ_RESOURCE = 4
private const val CLOSE_RESOURCE = 5
private const val RESOURCE_NAME = 0x000001
private const val RESOURCE_SIZE = 0x000002
private const val RESOURCE_DATA = 0x000003
private const val RESOURCE_END = 0x000004
// the router gives at most 61 440 bytes of a file to one read
private const val RESOURCE_PART = 61_440
private const val RESOURCE_MOST = 64L shl 20
private const val BOARD_ARCH = 0x11
private const val BOARD_NAME = 0x15
private const val BOARD_FAMILY = 0x17
private const val INFO_CAPABILITIES = 0x28
private const val CAPABILITY_MASK = 0x6D
private val IDENTITY = listOf(24L, 1L)
private const val IDENTITY_NAME = 0xC
private val PACKAGES = listOf(24L, 23L)
private val LICENSE = listOf(65L)
// the software ID and serial number of a RouterBOARD and the system ID of a CHR tell apart two routers of one model, build and address
private val LICENSE_IDS = listOf(0x1, 0xC, 0xD)
// the numbers of a reply that tell the request and not the router
private val REQUEST_KEYS = setOf(0xFF0001, 0xFF0002, 0xFF0003, 0xFF0006)

class NativeObjectModel(
    private val connection: NativeConnection,
    private val owned: Boolean = true,
    private val time: TimeSource = TimeSource.Monotonic,
    private val directTcp: Boolean = false,
) : NativeObjects {

    private class Names {
        val lock = Mutex()
        var read: TimeMark? = null
        var names = emptyMap<Long, String>()
        var asked = emptySet<Long>()
    }

    private val lock = Mutex()
    private val kept = HashMap<PackNativeRef, Names>()
    private val lookups = Semaphore(4)

    private class Initial(val spec: PackNative, val at: TimeMark, val rows: List<M2Message>) {
        val seen = ArrayList<PackNative>()

        fun matches(tab: PackNative): Boolean = spec === tab || !spec.single && !tab.single && !tab.log && tab.query == null &&
            spec.whole == tab.whole && (spec.mask ?: GET_ALL_FLAGS) == (tab.mask ?: GET_ALL_FLAGS)
    }
    private val initial = HashMap<List<Long>, Initial>()
    private var revision = 0L

    override suspend fun read(spec: PackNative, limit: Int?): List<Item>? {
        val records = alone(spec.handler) { if (spec.single) listOf(single(spec.handler, spec.monitor)) else records(spec.handler, limit, spec.whole, mask = spec.mask ?: GET_ALL_FLAGS) } ?: return null
        return items(spec, records)
    }

    override suspend fun readTable(spec: PackNative, typeFilter: Filter?, page: suspend (List<Item>) -> Unit): List<Item>? {
        val share = spec.autostart && !spec.single && !spec.log && spec.query == null
        var before = 0L
        if (spec.autostart) {
            var first = false
            val saved = lock.withLock {
                before = revision
                val table = initial[spec.handler]
                if (table != null && table.at.elapsedNow() < START_FRESH && table.matches(spec) && table.seen.none { it === spec }) {
                    first = table.seen.isEmpty()
                    table.seen.add(spec)
                    table.rows
                } else {
                    initial.remove(spec.handler)
                    null
                }
            }
            if (saved != null) {
                if (first && share && spec.handler == INTERFACES && typeFilter == null && saved.isNotEmpty() && spec.fields.any { it.hasReferences() }) {
                    page(items(spec.copy(fields = spec.fields.filterNot { it.hasReferences() }), saved))
                }
                return items(spec, saved, typeFilter = typeFilter)
            }
        }
        if (spec.single) return read(spec)
        val mask = spec.mask ?: GET_ALL_FLAGS
        var previewed = 0
        // the base interface list can arrive well before the traffic counters
        if (directTcp && share && spec.handler == INTERFACES && typeFilter == null && mask != GET_ALL_FLAGS) {
            val base = try {
                alone(spec.handler) { records(spec.handler, whole = spec.whole, preview = true) }
            } catch (e: DeviceException) {
                if (e.category != ErrorCategory.MissingItem && e.category != ErrorCategory.Unsupported) throw e
                null
            }
            if (!base.isNullOrEmpty()) {
                val quick = spec.copy(fields = spec.fields.filterNot { it.hasReferences() })
                page(items(quick, base))
                previewed = base.size
            }
        }
        val rows = ArrayList<Item>()
        var first = if (share) ArrayList<M2Message>() else null
        var read = 0
        val records = alone(spec.handler) {
            records(spec.handler, whole = spec.whole, mask = mask) { part ->
                if (read + part.size > START_ROWS) first = null else first?.addAll(part)
                val batch = items(spec, part, read, typeFilter)
                val skip = (previewed - read).coerceAtLeast(0)
                read += part.size
                rows.addAll(batch)
                if (skip < batch.size) page(if (skip == 0) batch else batch.subList(skip, batch.size))
            }
        } ?: return null
        if (read == 0 && previewed > 0) {
            if (records.size <= START_ROWS) saveInitial(before, spec, records, shown = true)
            return items(spec, records)
        }
        val result = if (read == 0) items(spec, records, typeFilter = typeFilter) else {
            if (records.isNotEmpty()) rows.addAll(items(spec, records, read, typeFilter))
            rows
        }
        // the tabs of Interfaces read the same records with different fields and filters
        first?.let { parts ->
            if (read + records.size <= START_ROWS) {
                val all = if (parts.isEmpty()) records else parts.apply { addAll(records) }
                saveInitial(before, spec, all, shown = true)
            }
        }
        return result
    }

    private suspend fun saveInitial(before: Long, spec: PackNative, rows: List<M2Message>, shown: Boolean) = lock.withLock {
        if (revision != before) return@withLock
        if (initial.size >= START_TABLES) initial.entries.removeAll { it.value.at.elapsedNow() >= START_FRESH }
        if (initial.size < START_TABLES || spec.handler in initial) {
            val table = Initial(spec, time.markNow(), rows)
            if (shown) table.seen.add(spec)
            initial[spec.handler] = table
        }
    }

    // the table as the router hands it to a subscription: page after page without a request for each, in the order of the ids, with the number of
    // the rows of the table and an empty message at the end; the rows that went during the read come as removals after that end. A router that
    // sends neither is read until it pauses, and getall from the last id then reads whatever the pause left out
    override suspend fun dump(spec: PackNative, expected: Int?, page: suspend (List<Item>) -> Unit): List<Item>? {
        if (spec.single) return null
        return alone(spec.handler) {
            val items = LinkedHashMap<Long, Item>()
            // a record that went may still come in a later page of the first state
            val gone = HashSet<Long>()
            val source = connection.newSource()
            val window = if (expected == null) WINDOW_CREDITS else DUMP_CREDITS
            val subscription = arrayOf(
                FIRST_STATE to M2Value.Bool(true),
                M2Key.Command to M2Value.U32(SUBSCRIBE),
                FLAGS to M2Value.U32(spec.mask ?: GET_ALL_FLAGS),
                CREDITS to M2Value.U32(window),
            )
            var last: TimeMark? = null
            var counted = false
            var ended: TimeMark? = null
            // after the end the read waits out the group of removals; a router that marks nothing is read up to the number the console gave
            fun done() = expected != null && ended == null && !counted && items.size >= expected
            try {
                source.send(spec.handler, *subscription)
                var credits = window
                var longest = Duration.ZERO
                var refill = false
                while (!done()) {
                    // the wait for the removals runs from the end itself: the events of a table that keeps changing do not put it off
                    val wait = when {
                        ended != null -> DUMP_SETTLE - ended.elapsedNow()
                        last == null -> DUMP_FIRST
                        expected == null && !counted -> if (refill) WINDOW_WAIT else WINDOW_QUIET
                        else -> maxOf(DUMP_QUIET, longest * QUIET_GAPS)
                    }
                    val message = withTimeoutOrNull(wait) { source.next() ?: throw DeviceException(ErrorCategory.ConnectionLost, "the channel closed during the read") } ?: break
                    // a router that does not subscribe this window leaves it to getall
                    message.refusal()?.let { if (last == null) return@alone null else throw it }
                    if (message.number(ROW_COUNT) != null) counted = true
                    if (ended == null && message.number(STATE_END) == NO_ELEMENT) ended = time.markNow()
                    val objects = message.messages(RECORDS).orEmpty()
                    if (objects.isEmpty()) continue
                    last?.let { longest = maxOf(longest, it.elapsedNow()) }
                    last = time.markNow()
                    // an event about a record the read already has brings the change of a moment later, the next read sees it
                    val fresh = LinkedHashMap<Long, M2Message>(objects.size)
                    for (record in objects) {
                        val id = record.number(ELEMENT_ID) ?: continue
                        if (record.number(GONE) == 1L) {
                            items.remove(id)
                            fresh.remove(id)
                            gone += id
                        } else if (id !in items && id !in gone) {
                            fresh[id] = record
                        }
                    }
                    credits -= objects.size
                    if (credits < window / 2) {
                        source.send(spec.handler, M2Key.Command to M2Value.U32(CREDIT), CREDITS to M2Value.U32(window - credits))
                        credits = window
                        refill = true
                    }
                    if (fresh.isNotEmpty()) page(kept(spec, fresh.values.toList(), items))
                }
            } finally {
                // the router matches a subscription by its content, so the same message with another command ends it
                try {
                    withContext(NonCancellable) {
                        source.send(spec.handler, *subscription.map { if (it.first == M2Key.Command) M2Key.Command to M2Value.U32(UNSUBSCRIBE) else it }.toTypedArray())
                    }
                } catch (e: DeviceException) {
                    if (e.category != ErrorCategory.ConnectionLost) throw e
                } finally {
                    source.close()
                }
            }
            if (ended != null) return@alone items.values.toList()
            val end = items.keys.maxOrNull() ?: return@alone null
            val tail = records(spec.handler, null, spec.whole, end, spec.mask ?: GET_ALL_FLAGS).orEmpty().filter { record ->
                record.number(ELEMENT_ID)?.let { it > end && it !in gone } == true
            }
            if (tail.isNotEmpty()) page(kept(spec, tail, items))
            items.values.toList()
        }
    }

    private suspend fun kept(spec: PackNative, records: List<M2Message>, into: MutableMap<Long, Item>): List<Item> =
        items(spec, records).also { made -> records.forEachIndexed { at, record -> record.number(ELEMENT_ID)?.let { into[it] = made[at] } } }

    private suspend fun items(spec: PackNative, records: List<M2Message>, offset: Int = 0, typeFilter: Filter? = null): List<Item> {
        val type = if (typeFilter == null) null else spec.fields.singleOrNull { it.name == TYPE_FIELD }
        val included = if (typeFilter != null && type != null && !type.optional && !type.hasReferences()) {
            BooleanArray(records.size) { at ->
                val value = rendered(records[at], type, emptyMap())
                typeFilter.matches(if (value == null) emptyMap() else mapOf(type.name to value))
            }
        } else null
        val wanted = LinkedHashMap<PackNativeRef, MutableSet<Long>>()
        val fields = spec.fields.filter { it.hasReferences() }
        if (fields.isNotEmpty()) for ((at, record) in records.withIndex()) {
            if (included?.get(at) == false) continue
            for (field in fields) field.collectReferences(record, wanted)
        }
        val names = if (wanted.size < 2) wanted.mapValues { (ref, ids) -> named(ref, ids) } else coroutineScope {
            wanted.map { (ref, ids) -> async { ref to named(ref, ids) } }.awaitAll().toMap()
        }
        return records.mapIndexedNotNullTo(ArrayList(records.size)) { at, record ->
            if (included?.get(at) == false) return@mapIndexedNotNullTo null
            val values = LinkedHashMap<String, String>()
            for (field in spec.fields) rendered(record, field, names)?.let { values[field.name] = it }
            Item(record.number(ELEMENT_ID)?.let { "*" + it.toString(16).uppercase() } ?: "#${offset + at}", values)
        }
    }

    // a handler the router ignores keeps a read waiting for its whole timeout: the window is not there, and the channel stays while the router answers elsewhere.
    // A query that says nothing to a poll before it is started is a window all the same, as WinBox shows it
    override suspend fun answers(spec: PackNative): Boolean {
        val query = spec.query
        var answered = false
        try {
            withTimeoutOrNull(if (query == null) PROBE_WAIT else QUERY_PROBE_WAIT) {
                when {
                    query != null -> probed(spec, query)
                    spec.autostart && !spec.log -> {
                        val before = lock.withLock { revision }
                        val rows = if (spec.single) listOf(single(spec.handler, spec.monitor)) else records(
                            spec.handler, START_ROWS, spec.whole, mask = spec.mask ?: GET_ALL_FLAGS, probe = { answered = true },
                        )
                        if (rows != null) saveInitial(before, spec, rows, shown = false)
                    }
                    spec.single -> single(spec.handler, spec.monitor)
                    else -> records(spec.handler, limit = 0, mask = spec.mask ?: GET_ALL_FLAGS)
                }
                answered = true
            }
        } catch (e: DeviceException) {
            if (e.category == ErrorCategory.ConnectionLost) throw e
            return answered || e.keepsWindow()
        }
        if (!answered && query != null) return true
        if (!answered && asked(SYSTEM_INFO, M2Value.U8(INFO_COMMAND)) == null) throw DeviceException(ErrorCategory.ConnectionLost, "the router did not answer")
        return answered
    }

    private suspend fun <T> alone(handler: List<Long>, request: suspend () -> T): T = try {
        request()
    } catch (e: DeviceException) {
        if (e.category == ErrorCategory.ConnectionLost && connection.alive && asked(SYSTEM_INFO, M2Value.U8(INFO_COMMAND)) != null) {
            throw DeviceException(ErrorCategory.Unsupported, "the router does not answer [${handler.joinToString(",")}]", e)
        }
        throw e
    }

    private fun rendered(record: M2Message, field: PackNativeField, names: Map<PackNativeRef, Map<Long, String>>): String? {
        if (field.flag?.let { record.raised(it) } == false) return null
        val empty = field.unset ?: NO_ROW.takeIf { field.optional && field.refers != null && it !in field.names }
        if (empty != null && record.fieldOf(field.key, field.letter).number() == empty) return null
        // of the shapes a value may take the record holds the one whose key it has; shapes that share a key take the value by turns, the names of the enumeration first
        val shape = if (field.members.isEmpty()) field else shaped(record, field.members) ?: return null
        val text = when {
            shape.kind == "tuple" -> shape.parts.map { rendered(record, it, names) }.takeIf { texts -> texts.any { it != null } }
                ?.mapIndexedNotNull { at, text -> text ?: "0".takeIf { shape.parts[at].kind in LATEST } }?.joinToString(between(shape.separator))
            shape.key == NATIVE_NO_KEY -> address(record, shape.refers?.let(names::get))
            // a flag the description gives as hasid is up while the record holds that field
            shape.kind == PRESENCE -> (record.fieldOf(shape.key) != null).toString()
            else -> {
                val value = record.fieldOf(shape.key, shape.letter) ?: return null
                if (shape.kind == "multi") (value as? M2Value.Messages)?.value?.mapNotNull { rendered(it, shape.parts.single(), names) }?.joinToString(", ")
                else written(shape, value, shape.refers?.let(names::get), shape.pair?.let { record.fieldOf(it) })
            }
        } ?: return null
        return if (field.negation?.let { record.raised(it) } == true) "!$text" else text
    }

    private fun shaped(record: M2Message, members: List<PackNativeField>): PackNativeField? {
        val present = members.filter { record.holds(it) }
        return present.firstOrNull { member -> member.kind != "enm" || present.count { it.key == member.key } == 1 || record.numberOf(member.key)?.let { it in member.names } == true }
    }

    override suspend fun change(spec: PackNative, id: String?, values: Map<String, String?>) {
        val fields = values.flatMap { (name, text) -> typed(spec, name, text) }
        if (fields.isEmpty()) return
        // a field with a flag of presence is taken off by the flag alone
        val (off, set) = spec.fields.filter { it.name in values && it.flag == null }.partition { values[it.name] == null }
        // a part the value leaves out, Sub AS of an AS, goes with it
        val left = set.filter { it.kind == "tuple" }.flatMap(::cleared).filter { (key) -> fields.none { it.first == key } }
        val empty = off.flatMap(::cleared) + left
        val unset = M2Key.Unset to M2Value.U32s(empty.map { (key, value) -> (M2Message.typeOf(value).toLong() shl 24) or key.toLong() }.toLongArray())
        val all = when {
            empty.isEmpty() -> fields
            // the process of routing would keep an empty value as a value, a hold time of infinity for one, and takes off what only the list names
            spec.handler.first() == ROUTING -> fields.filter { (key) -> empty.none { it.first == key } } + unset
            else -> fields + left + unset
        }
        if (spec.single) write(spec.handler, SET_SINGLETON, all) else write(spec.handler, SET_RECORD, listOf(ELEMENT_ID to idOf(id)) + all)
    }

    override suspend fun create(spec: PackNative, values: Map<String, String>, before: String?): String {
        val fields = values.flatMap { (name, text) -> typed(spec, name, text) } + listOfNotNull(before?.let { BEFORE to idOf(it) })
        val made = write(spec.handler, ADD, fields).number(ELEMENT_ID) ?: throw DeviceException(ErrorCategory.General, "the router did not say which element it made")
        return "*" + made.toString(16).uppercase()
    }

    override suspend fun delete(spec: PackNative, id: String) {
        write(spec.handler, REMOVE, listOf(ELEMENT_ID to idOf(id)))
    }

    override suspend fun move(spec: PackNative, id: String, before: String?) {
        write(spec.handler, MOVE, listOf(ELEMENT_ID to idOf(id)) + listOfNotNull(before?.let { BEFORE to idOf(it) }))
    }

    private suspend fun typed(spec: PackNative, name: String, text: String?): List<Pair<Int, M2Value>> {
        val field = spec.fields.firstOrNull { it.name == name } ?: throw DeviceException(ErrorCategory.ArgumentValue, "$name is no field of this window")
        return encoded(field, text, if (text.isNullOrEmpty()) null else namesFor(field, text))
    }

    // digits are looked for among the names as well, an interface may be called 100; where the router refuses the table they stay a number
    private suspend fun namesFor(field: PackNativeField, text: String): Map<Long, String>? = try {
        field.tables().distinct().flatMap { named(it, emptySet()).entries }.associate { it.key to it.value }
    } catch (e: DeviceException) {
        if (text.toLongOrNull() == null || e.keepsWindow()) throw e
        null
    }

    // the elements of a list and the parts of a pair name rows of their own
    private fun PackNativeField.tables(): List<PackNativeRef> = listOfNotNull(refers) + (members + parts).flatMap { it.tables() }

    private fun idOf(id: String?): M2Value = id?.removePrefix("*")?.toLongOrNull(16)?.let(M2Value::U32) ?: throw DeviceException(ErrorCategory.MissingItem, "the element has no id on the router")

    private fun selectedIds(text: String?): M2Value.U32s {
        val ids = LinkedHashSet<Long>()
        for (row in text.orEmpty().split(',')) {
            val id = row.takeIf { it.startsWith('*') && it.length in 2..9 }?.drop(1)
                ?.takeIf { it.all { c -> c.digitToIntOrNull(16) != null } }?.toLongOrNull(16)
            if (id == null || !ids.add(id)) throw DeviceException(ErrorCategory.ArgumentValue, "invalid row selection")
        }
        return M2Value.U32s(ids.toLongArray())
    }

    override suspend fun act(spec: PackNative, command: Int, id: String?) {
        val target = if (command in spec.arrayCommands) selectedIds(id) else id?.let { idOf(it) }
        write(spec.handler, commandOf(command.toLong()), listOfNotNull(target?.let { ELEMENT_ID to it }))
    }

    // a query or an action starts with the fields the user touched; the router answers with the number it keeps the run under, and every later request repeats it
    override suspend fun start(spec: PackNative, values: Map<String, String>): NativeRun {
        val query = spec.query ?: throw DeviceException(ErrorCategory.Unsupported, "this window starts nothing")
        query.missingTarget(values)?.let { throw DeviceException(ErrorCategory.ArgumentValue, "$it is required") }
        val fields = values.flatMap { (name, text) -> requested(query, name, text) }
        // a run the router gives no number is known by the number of the object the request names
        val id = (if (query.start == QUERY_NO_COMMAND) null else alone(spec.handler) { write(spec.handler, commandOf(query.start), fields) }[ELEMENT_ID]) ?: fields.firstOrNull { it.first == ELEMENT_ID }?.second
        return Run(spec, query, id)
    }

    private suspend fun requested(query: PackQuery, name: String, text: String): List<Pair<Int, M2Value>> {
        val field = query.request.firstOrNull { it.name == name } ?: throw DeviceException(ErrorCategory.ArgumentValue, "$name is no field of this window")
        // the row a command window works on is named by its id, *1A as the tables give it
        if (field.key == ELEMENT_ID && field.letter == "U" && (name == "id" || text.startsWith("*"))) return listOf(ELEMENT_ID to selectedIds(text))
        if (field.key == ELEMENT_ID && text.startsWith("*")) return listOf(ELEMENT_ID to idOf(text))
        return encoded(field, text, if (text.isNotEmpty() && (field.kind != "addr" || '%' in text)) namesFor(field, text) else null)
    }

    override suspend fun names(ref: PackNativeRef): Map<Long, String> = named(ref, emptySet())

    private fun commandOf(number: Long): M2Value = if (number in 0..0xFF) M2Value.U8(number.toInt()) else M2Value.U32(number)

    // a handler that is there answers a request for a run it does not have, and one that is not there refuses the command; a command that is also the start is not sent
    private suspend fun probed(spec: PackNative, query: PackQuery) {
        if (query.poll == QUERY_NO_COMMAND || query.poll == query.start || query.poll == query.cancel) return
        val refusal = ask(spec.handler, commandOf(query.poll), listOf(ELEMENT_ID to M2Value.U8(0))).refusal()
        if (refusal != null && refusal.category == ErrorCategory.Unsupported) throw refusal
    }

    private suspend fun ask(handler: List<Long>, command: M2Value, fields: List<Pair<Int, M2Value>>): M2Message {
        val source = connection.newSource()
        try {
            return source.exchange(handler, command, *fields.toTypedArray())
        } finally {
            source.close()
        }
    }

    // the request a log holds for a row it has not got yet, kept on its source
    private class Held(val source: NativeSource, val cursor: List<Pair<Int, M2Value>>, val id: Int)

    private class Pass(val records: List<M2Message>, val next: List<Pair<Int, M2Value>>, val complete: Boolean, val finished: Boolean, val named: Boolean)

    private enum class Rows { Log, Fresh, Table }

    private inner class Run(private val spec: PackNative, private val query: PackQuery, id: M2Value?) : NativeRun {
        private val about = listOfNotNull(id?.let { ELEMENT_ID to it })
        private var cursor = emptyList<Pair<Int, M2Value>>()
        private var shape: Rows? = null
        private var highest = -1L
        private var held: Held? = null

        override suspend fun read(): NativeRead = if (query.action) state() else rows()

        override suspend fun cancel() {
            held?.source?.close()
            held = null
            if (query.cancel != QUERY_NO_COMMAND) ask(spec.handler, commandOf(query.cancel), about)
        }

        // an action answers with one message that holds its whole state; the router forgetting it means it is over
        private suspend fun state(): NativeRead {
            val reply = ask(spec.handler, commandOf(query.poll), about)
            val code = reply.number(M2Key.ErrorCode)?.takeIf { it != 0L }
            if (code == NO_MORE) return NativeRead(emptyList(), snapshot = false, finished = true)
            if (code != null) throw reply.refusal() ?: DeviceException(ErrorCategory.General, "the router refused the request (error 0x${code.toString(16)})")
            return NativeRead(items(spec, listOf(reply)), snapshot = true, finished = reply.raised(FINISHED) == true)
        }

        // a table answers with all its rows each time and a log with the rows it has added, one page at a time, each page naming the place of the next; a log gives a row once,
        // so a second read from the start gives a table its rows again and a log only the rows that came since; a log that names no place is told from a table by the numbers of
        // its rows, which are all above the ones read before
        private suspend fun rows(): NativeRead {
            val first = pass(if (shape == Rows.Log) cursor else emptyList())
            var records = first.records
            var next = first.next
            var finished = first.finished
            if (shape == null && records.isNotEmpty()) {
                val known = records.mapNotNull { it.number(ELEMENT_ID) }.toSet()
                // the last page of a log that has ended names no place of a next one
                val ended = first.complete && first.finished && first.named
                val again = if (ended) null else pass(emptyList())
                val repeated = again != null && again.records.isNotEmpty() && (known.isEmpty() || again.records.any { it.number(ELEMENT_ID)?.let { id -> id in known } != false })
                shape = when {
                    ended -> Rows.Log
                    repeated -> Rows.Table
                    first.complete -> if (known.isEmpty()) Rows.Table else Rows.Fresh
                    else -> Rows.Log
                }
                if (again != null && shape != Rows.Table && again.records.isNotEmpty()) {
                    records += again.records
                    next = again.next
                    finished = finished || again.finished
                }
            }
            val numbers = records.mapNotNull { it.number(ELEMENT_ID) }
            if (shape == Rows.Fresh && numbers.any { it <= highest }) shape = Rows.Table
            numbers.maxOrNull()?.let { highest = maxOf(highest, it) }
            if (shape == Rows.Log) cursor = next
            return NativeRead(items(spec, records), snapshot = shape == Rows.Table, finished = finished)
        }

        // a log holds a request that follows a cursor until it has the row, and a row it has given to a request that is gone it gives no more: the request is waited for a short
        // time, and when the row has not come it stays on its source for the next read, which sends no other
        private suspend fun awaited(cursor: List<Pair<Int, M2Value>>, fields: List<Pair<Int, M2Value>>): M2Message? {
            val waiting = held?.takeIf { it.cursor == cursor } ?: run {
                held?.source?.close()
                val source = connection.newSource()
                val id = try {
                    source.ask(spec.handler, commandOf(query.poll), *fields.toTypedArray())
                } catch (e: DeviceException) {
                    source.close()
                    throw e
                }
                Held(source, cursor, id)
            }
            held = waiting
            var message: M2Message? = null
            val answered = withTimeoutOrNull(LOG_WAIT) {
                do {
                    message = waiting.source.next()
                } while (message != null && message?.number(M2Key.RequestId) != waiting.id.toLong())
                true
            }
            if (answered == null) return null
            held = null
            waiting.source.close()
            return message ?: throw DeviceException(ErrorCategory.ConnectionLost, "the router did not answer")
        }

        private suspend fun pass(from: List<Pair<Int, M2Value>>): Pass {
            val records = ArrayList<M2Message>()
            var next = from
            var finished = false
            var named = false
            repeat(PAGES) {
                val fields = listOf(FLAGS to M2Value.U32(GET_ALL_FLAGS)) + about + next
                val reply = (if (next.isEmpty() || shape == Rows.Table || shape == Rows.Fresh) ask(spec.handler, commandOf(query.poll), fields) else awaited(next, fields))
                    ?: return Pass(records, next, false, finished, named)
                val code = reply.number(M2Key.ErrorCode)?.takeIf { it != 0L }
                if (code == NO_MORE) return Pass(records, next, false, finished, named)
                if (code != null) throw reply.refusal() ?: DeviceException(ErrorCategory.General, "the router refused the read (error 0x${code.toString(16)})")
                records += reply.messages(RECORDS).orEmpty()
                if (reply.raised(FINISHED) == true) finished = true
                next = reply.fields.filter { it.key == CONTINUATION || it.key == CONTINUATION_RAW }.map { it.key to it.value }
                if (next.isNotEmpty()) named = true
                if (next.isEmpty()) return Pass(records, next, true, finished, named)
            }
            throw DeviceException(ErrorCategory.General, "the router did not end the rows of [${spec.handler.joinToString(",")}] in $PAGES pages")
        }
    }

    private suspend fun write(handler: List<Long>, command: Long, fields: List<Pair<Int, M2Value>>) = write(handler, M2Value.U32(command), fields)

    private suspend fun write(handler: List<Long>, command: M2Value, fields: List<Pair<Int, M2Value>>): M2Message {
        val source = connection.newSource()
        try {
            val reply = source.exchange(handler, command, *fields.toTypedArray())
            val code = reply.number(M2Key.ErrorCode)?.takeIf { it != 0L }
            val text = reply.text(M2Key.Error)
            when (code) {
                NO_MORE -> throw DeviceException(ErrorCategory.MissingItem, text ?: "the element is gone")
                NOT_PERMITTED -> throw DeviceException(ErrorCategory.PermissionDenied, text ?: "the router does not let this user change it")
            }
            reply.refusal()?.let { throw it }
            lock.withLock {
                revision++
                initial.clear()
                kept.clear()
            }
            return reply
        } finally {
            source.close()
        }
    }

    override fun close() {
        if (owned) connection.close()
    }

    override suspend fun lines(spec: PackNative): NativeRun = Lines(spec)

    // a log comes in pages of the lines that fill a frame, each naming the line the next page starts with; the last page names none.
    // the line a later read starts from is read again first and has to be in the buffer of the router still, or the router answers that there is no more of it
    private inner class Lines(private val spec: PackNative) : NativeRun {
        private var last: Long? = null

        override suspend fun read(): NativeRead = alone(spec.handler) {
            val continued = last?.let { known -> pages(known)?.dropWhile { row -> row.number(ELEMENT_ID)?.let { it <= known } == true } }
            val rows = continued ?: pages(null).orEmpty()
            last = rows.lastOrNull()?.number(ELEMENT_ID) ?: if (continued == null) null else last
            NativeRead(if (rows.isEmpty()) emptyList() else items(spec, rows), snapshot = continued == null, finished = false)
        }

        override suspend fun cancel() = Unit

        private suspend fun pages(from: Long?): List<M2Message>? {
            val rows = ArrayList<M2Message>()
            var cursor: List<Pair<Int, M2Value>> = from?.let { listOf(CONTINUATION to M2Value.U32(it)) }.orEmpty()
            repeat(PAGES) {
                val reply = ask(spec.handler, M2Value.U32(GET_ALL), listOf(FLAGS to M2Value.U32(GET_ALL_FLAGS)) + cursor)
                val code = reply.number(M2Key.ErrorCode)?.takeIf { it != 0L }
                if (code == NO_MORE) return if (rows.isEmpty() && from != null) null else rows
                if (code != null) throw reply.refusal() ?: DeviceException(ErrorCategory.General, "the router refused the read (error 0x${code.toString(16)})")
                rows += reply.messages(RECORDS).orEmpty()
                cursor = reply.fields.filter { it.key == CONTINUATION || it.key == CONTINUATION_RAW }.map { it.key to it.value }
                if (cursor.isEmpty()) return rows
            }
            throw DeviceException(ErrorCategory.General, "the router did not end the lines of [${spec.handler.joinToString(",")}] in $PAGES pages")
        }
    }

    // the router hands a file a part at a time from where the last read stopped; a file read to its size without the mark of the end is closed
    override suspend fun resource(name: String): ByteArray? {
        val source = connection.newSource()
        try {
            val opened = source.exchange(RESOURCES, M2Value.U8(OPEN_RESOURCE), RESOURCE_NAME to M2Value.Text(name))
            if (opened.refusal() != null) return null
            val handle = opened.number(ELEMENT_ID) ?: return null
            var ended = false
            try {
                val size = opened.number(RESOURCE_SIZE)?.takeIf { it in 0..RESOURCE_MOST }?.toInt() ?: return null
                val data = ByteSink()
                while (data.size < size && !ended) {
                    val part = source.request(RESOURCES, M2Value.U8(READ_RESOURCE), ELEMENT_ID to M2Value.U32(handle), RESOURCE_SIZE to M2Value.U32(minOf(RESOURCE_PART, size - data.size).toLong()))
                    val bytes = part.raw(RESOURCE_DATA)?.takeIf { it.size <= size - data.size } ?: return null
                    ended = (part[RESOURCE_END] as? M2Value.Bool)?.value == true || bytes.isEmpty()
                    if (bytes.size == size) return bytes
                    data.write(bytes)
                }
                return if (data.size == size) data.toByteArray() else null
            } finally {
                if (!ended) withContext(NonCancellable) { source.exchange(RESOURCES, M2Value.U8(CLOSE_RESOURCE), ELEMENT_ID to M2Value.U32(handle)) }
            }
        } finally {
            source.close()
        }
    }

    override suspend fun facts(): RouterFacts? = coroutineScope {
        val quick = async { asked(QUICK_SET, M2Value.U8(WORD_COMMAND))?.number(1) }
        val info = connection.systemInfo(menu = true, time) { asked(SYSTEM_INFO, M2Value.U8(INFO_COMMAND)) } ?: return@coroutineScope null
        val capabilities = (info[INFO_CAPABILITIES] as? M2Value.Message)?.value?.numbers(CAPABILITY_MASK).orEmpty()
        RouterFacts(info.text(BOARD_NAME), info.text(BOARD_FAMILY), info.text(BOARD_ARCH), capabilities, quick.await())
    }

    // the system info carries the rights of the user and whether the router expired the password (0x26), beside the board and the build,
    // the packages give their versions and dates. A router that refuses one of them, or is slow to give them while the channel stays,
    // is not known by them
    override suspend fun mark(): RouterMark? {
        val info = connection.systemInfo(menu = false, time) { asked(SYSTEM_INFO, M2Value.U8(INFO_COMMAND)) } ?: return null
        return try {
            withTimeoutOrNull(FACT_WAIT) {
                val packages = async { records(PACKAGES) }
                val identity = async { single(IDENTITY).text(IDENTITY_NAME) }
                val license = single(LICENSE)
                val ids = LICENSE_IDS.joinToString(" ") { license.text(it).orEmpty() }
                val installed = packages.await() ?: return@withTimeoutOrNull null
                val name = identity.await() ?: return@withTimeoutOrNull null
                RouterMark((listOf(info) + installed).joinToString("\n", transform = ::marked) + "\n" + ids, name)
            }
        } catch (e: DeviceException) {
            if (e.category == ErrorCategory.ConnectionLost && !connection.alive) throw e
            null
        }
    }

    // a handler that refuses or stays silent leaves the fact unknown
    private suspend fun asked(handler: List<Long>, command: M2Value): M2Message? {
        val source = connection.newSource()
        return try {
            withTimeoutOrNull(FACT_WAIT) { source.request(handler, command) }
        } catch (e: DeviceException) {
            if (e.category == ErrorCategory.ConnectionLost) throw e
            null
        } finally {
            source.close()
        }
    }

    // a cursor names the record a page starts with, so a read from one gives that record first; one among the numbers the router gives the reads
    // it keeps, as that of Routes, names the read itself: it goes with every page, the pages after the first need not repeat it, and an empty
    // page or no more objects ends the read
    internal suspend fun records(
        handler: List<Long>,
        limit: Int? = null,
        whole: Boolean = false,
        from: Long? = null,
        mask: Long = GET_ALL_FLAGS,
        preview: Boolean = false,
        probe: (() -> Unit)? = null,
        partial: (suspend (List<M2Message>) -> Unit)? = null,
    ): List<M2Message>? {
        val source = connection.newSource()
        var cursor: List<Pair<Int, M2Value>> = from?.let { listOf(CONTINUATION to M2Value.U32(it)) }.orEmpty()
        var kept = false
        try {
            val records = ArrayList<M2Message>()
            var published: TimeMark? = null
            suspend fun publish() {
                if (partial == null || records.isEmpty()) return
                partial(records)
                records.clear()
                published = time.markNow()
            }
            var read = 0
            repeat(PAGES) { index ->
                val request = source.ask(handler, M2Value.U32(GET_ALL), FLAGS to M2Value.U32(mask), *cursor.toTypedArray())
                if (published?.let { it.elapsedNow() >= TABLE_PAGE } == true) publish()
                val reply = source.reply(request)
                val code = reply.number(M2Key.ErrorCode)?.takeIf { it != 0L }
                if (code != null && code != NO_MORE) throw reply.refusal() ?: DeviceException(ErrorCategory.General, "the router refused the read (error 0x${code.toString(16)})")
                val page = reply.messages(RECORDS).orEmpty()
                if (kept && (code == NO_MORE || page.isEmpty())) {
                    kept = false
                    return records
                }
                // no more objects after a cursor: the record it names went between two pages, and the pages before it are not the whole table
                if (code == NO_MORE && cursor.isNotEmpty()) {
                    if (probe != null) return null
                    if (whole) throw DeviceException(ErrorCategory.MissingItem, "the table [${handler.joinToString(",")}] changed between two pages of the read")
                }
                records += page
                if (!kept) {
                    cursor = reply.fields.filter { it.key == CONTINUATION || it.key == CONTINUATION_RAW }.map { it.key to it.value }
                    kept = cursor.any { (_, value) -> (value as? M2Value.U32)?.value in KEPT_READS }
                }
                if (preview) return records.take(START_ROWS)
                read += page.size
                if (limit != null && read > limit) return null
                if (code == NO_MORE || cursor.isEmpty()) return records
                if (probe != null) {
                    // a second page can complete Interfaces, but the first already proves the window is there
                    if (index > 0 || kept || read == limit) return null
                    probe()
                }
                if (partial != null && published == null) publish()
            }
            throw DeviceException(ErrorCategory.General, "the router did not end the list of [${handler.joinToString(",")}] in $PAGES pages")
        } finally {
            try {
                if (kept && connection.alive) withContext(NonCancellable) {
                    source.send(handler, M2Key.Command to M2Value.U32(STOP_READ), *cursor.toTypedArray())
                }
            } finally {
                source.close()
            }
        }
    }

    // a holder object answers with its fields in the reply itself
    internal suspend fun single(handler: List<Long>, monitor: Boolean = false): M2Message {
        val source = connection.newSource()
        try {
            return source.request(handler, if (monitor) M2Value.U8(4) else M2Value.U32(GET_SINGLETON))
        } finally {
            source.close()
        }
    }

    private fun PackNativeField.hasReferences(): Boolean = refers != null || members.any { it.hasReferences() } || parts.any { it.hasReferences() }

    // the numbers a record holds under the fields that name their value in a table of the router, the elements of a list included
    private fun PackNativeField.collectReferences(record: M2Message, wanted: MutableMap<PackNativeRef, MutableSet<Long>>) {
        if (flag?.let { record.raised(it) } == false) return
        refers?.let { ref ->
            fun add(id: Long) {
                wanted.getOrPut(ref) { HashSet() } += id
            }
            if (key == NATIVE_NO_KEY) record.number(ADDRESS_INTERFACE)?.let(::add)
            else when (val value = record.fieldOf(key, letter)) {
                is M2Value.Message -> value.value.number(ADDRESS_INTERFACE)?.let(::add)
                is M2Value.U32s -> {
                    value.value.forEach(::add)
                    if (kind == "multitristatearray") pair?.let { (record.fieldOf(it) as? M2Value.U32s)?.value?.forEach(::add) }
                }
                is M2Value.U64 -> add(value.value)
                else -> value.number()?.let(::add)
            }
        }
        for (member in members) member.collectReferences(record, wanted)
        if (kind == "multi") {
            for (element in (record.fieldOf(key) as? M2Value.Messages)?.value.orEmpty()) {
                for (part in parts) part.collectReferences(element, wanted)
            }
        } else for (part in parts) part.collectReferences(record, wanted)
    }

    // the flag of an optional or negated field: down, up, or not in the record at all
    private fun M2Message.raised(key: Int): Boolean? = (fieldOf(key, "b") as? M2Value.Bool)?.value

    // an element that lies under another names its owner in the reference to itself: the ports of a controller keep their device there
    private fun M2Message.fieldOf(key: Int, letter: String? = null): M2Value? =
        valueOf(key, letter) ?: (this[OBJECT_REF] as? M2Value.Message)?.value?.valueOf(key, letter)

    private fun M2Message.numberOf(key: Int): Long? = number(key) ?: (this[OBJECT_REF] as? M2Value.Message)?.value?.number(key)

    // a tuple has no key of its own: it is there when one of its parts is
    private fun M2Message.holds(field: PackNativeField): Boolean = if (field.kind == "tuple") field.parts.any { holds(it) } else fieldOf(field.key, field.letter) != null

    // every row names a value, also one the dropdown leaves out; the next table is asked only for a number this one does not name
    private suspend fun named(ref: PackNativeRef, wanted: Set<Long>): Map<Long, String> {
        val own = rowsOf(ref.copy(only = null, also = null), wanted)
        val left = wanted - own.keys
        val next = ref.also?.takeIf { wanted.isEmpty() || left.isNotEmpty() } ?: return own
        return own + named(next, left)
    }

    private suspend fun rowsOf(ref: PackNativeRef, wanted: Set<Long>): Map<Long, String> {
        val table = lock.withLock { kept.getOrPut(ref) { Names() } }
        return table.lock.withLock {
            if (table.read?.let { it.elapsedNow() < NAMES_FRESH } == true && wanted.all { it in table.names || it in table.asked }) return@withLock table.names
            val saved = lock.withLock { initial[ref.handler] }?.takeIf { table ->
                !table.spec.single && table.at.elapsedNow() < START_FRESH && table.rows.mapNotNull { it.number(ELEMENT_ID) }.toSet().containsAll(wanted)
            }
            val rows = saved?.rows ?: lookups.withPermit { records(ref.handler) }.orEmpty()
            val fresh = rows.mapNotNull { record ->
                val id = record.number(ELEMENT_ID) ?: return@mapNotNull null
                id to ref.keys.mapNotNull { key -> record.text(key)?.takeIf { it.isNotEmpty() } }.joinToString(ref.separator)
            }.toMap()
            table.read = time.markNow()
            table.asked = wanted - fresh.keys
            table.names = fresh
            fresh
        }
    }
}

// two fields of a record may share a key and differ in type; the letter of the id in the description says which one is meant
private fun M2Message.valueOf(key: Int, letter: String?): M2Value? {
    var first: M2Value? = null
    var typed: M2Value? = null
    var count = 0
    for (field in fields) {
        if (field.key != key) continue
        count++
        if (first == null) first = field.value
        if (typed == null && letter != null && field.value.isOf(letter)) typed = field.value
    }
    return if (count == 1) first else typed ?: first
}

private fun M2Value.isOf(letter: String): Boolean = when (letter) {
    "u" -> this is M2Value.U8 || this is M2Value.U32
    "q" -> this is M2Value.U64
    "b" -> this is M2Value.Bool
    "s" -> this is M2Value.Text
    "r" -> this is M2Value.Raw
    "a" -> this is M2Value.Address6
    "m" -> this is M2Value.Message
    "U" -> this is M2Value.U32s
    "Q" -> this is M2Value.U64s
    "B" -> this is M2Value.Bools
    "S" -> this is M2Value.Texts
    "R" -> this is M2Value.Raws
    "A" -> this is M2Value.Address6s
    "M" -> this is M2Value.Messages
    else -> false
}

internal fun written(field: PackNativeField, value: M2Value, named: Map<Long, String>?, paired: M2Value? = null): String? = when (value) {
    is M2Value.Bool -> field.names[if (value.value) 1L else 0L] ?: value.value.toString()
    is M2Value.U8 -> number(field, value.value.toLong(), named, paired)
    is M2Value.U32 -> number(field, value.value, named, paired)
    is M2Value.U64 -> number(field, value.value, named, paired)
    is M2Value.Text -> value.value
    is M2Value.Address6 -> (mapped(value.value)?.let(::dotted) ?: formatIpv6(value.value)) + if (field.kind == "network6") paired.number()?.let { "/$it" }.orEmpty() else ""
    is M2Value.U32s -> when (field.kind) {
        "multitristatearray" -> {
            fun title(id: Long) = named?.get(id) ?: field.names[id] ?: id.toString()
            val excluded = (paired as? M2Value.U32s)?.value
            (value.value.map(::title) + excluded?.map { "!" + title(it) }.orEmpty()).joinToString(",")
        }
        "numberrangelist", "multinumberrange" -> ranges(value.value)
        "multicommunity" -> ranges(value.value, ::community)
        "multiintervalrange" -> value.value.toList().chunked(2).joinToString(", ") { pair -> pair.joinToString(field.separator ?: "-") { duration(it) } }
        // the second number of a network stands behind the first, or in a list of its own, as in a template of the traffic generator
        "multinetwork" -> {
            val beside = (paired as? M2Value.U32s)?.value
            val networks = if (field.pair == null) value.value.toList().chunked(2) else value.value.mapIndexed { i, address -> listOfNotNull(address, beside?.getOrNull(i)) }
            networks.joinToString(",") { network(field, it[0], it.getOrNull(1)?.let(M2Value::U32)) }
        }
        "multiipaddr" -> value.value.joinToString(",") { dotted(it) }
        // a list of frequencies of CAPsMAN counts kilohertz, and the scale of its element gives megahertz, as the console writes them
        else -> value.value.joinToString(",") { named?.get(it) ?: field.names[it] ?: scaled(it, field.scale?.takeIf { scale -> scale > 1 }) }
    }
    is M2Value.Address6s -> when (field.kind) {
        "multiip6addr" -> value.value.joinToString(",") { formatIpv6(it) }
        "multinetwork6" -> {
            val masks = (paired as? M2Value.U32s)?.value
            value.value.mapIndexed { i, address -> formatIpv6(address) + masks?.getOrNull(i)?.let { "/$it" }.orEmpty() }.joinToString(",")
        }
        else -> null
    }
    is M2Value.Bools -> value.value.joinToString(",")
    is M2Value.U64s -> if (field.kind in LATEST) number(field, value.value.lastOrNull() ?: 0, named, paired) else value.value.joinToString(",")
    is M2Value.Texts -> value.value.joinToString(",")
    is M2Value.Raws -> when (field.kind) {
        "multiraw" -> value.value.joinToString(",") { hexOf(it) }
        "multimacaddr" -> value.value.joinToString(",") { macOf(it) }
        else -> null
    }
    is M2Value.Raw -> when (field.kind) {
        "macaddr" -> value.value.takeIf { it.size == MAC_BYTES }?.let(::macOf)
        "macnetwork" -> value.value.takeIf { it.size == MAC_BYTES }?.let { macOf(it) + (paired as? M2Value.Raw)?.value?.takeIf { mask -> mask.size == MAC_BYTES }?.let { mask -> "/" + macOf(mask) }.orEmpty() }
        "raw" -> hexOf(value.value)
        else -> null
    }
    is M2Value.Message -> if (field.kind == "addr") address(value.value, named) else null
    is M2Value.Messages -> if (field.kind == "tags" && field.parts.isNotEmpty()) {
        val label = field.parts.first()
        val flags = field.parts.drop(1)
        value.value.map { tag ->
            val text = (tag.valueOf(label.key, "s") as? M2Value.Text)?.value ?: return null
            val signs = flags.filter { (tag.valueOf(it.key, "b") as? M2Value.Bool)?.value == true }
            if (signs.size > 1 || '\n' in text || '\r' in text) return null
            val prefix = signs.firstOrNull()?.name ?: if (text.take(1) in listOf("+", "-", "=")) "=" else ""
            prefix + text
        }.joinToString("\n")
    } else null
}

// an address of version 4 that a field of version 6 holds is ::ffff: and the four bytes
private fun mapped(bytes: ByteArray): Long? =
    if ((0 until 10).all { bytes[it].toInt() == 0 } && bytes[10] == (-1).toByte() && bytes[11] == (-1).toByte()) (0..3).fold(0L) { all, at -> all or ((bytes[12 + at].toLong() and 0xFF) shl (8 * at)) } else null

private fun hexOf(bytes: ByteArray) = bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }

private fun macOf(bytes: ByteArray) = bytes.joinToString(":") { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }

// an address is a message with a key for each shape of it, and the marks of the console stand before the parts: / % @
private fun address(message: M2Message, interfaces: Map<Long, String>?): String? {
    val host = message.number(ADDRESS_V4)?.let(::dotted)
        ?: (message[ADDRESS_V6] as? M2Value.Address6)?.let { formatIpv6(it.value) }
        ?: message.text(ADDRESS_NAME)
        ?: message.text(ADDRESS_DISTINGUISHER)
        ?: message.raw(ADDRESS_MAC)?.takeIf { it.size == MAC_BYTES }?.let(::macOf)
    // an interface alone is written by its name, as the gateway of a route; after an address it is the zone of it
    val text = host.orEmpty() +
        message.number(ADDRESS_LENGTH)?.let { "/$it" }.orEmpty() +
        message.number(ADDRESS_INTERFACE)?.let { (if (host == null) "" else "%") + (interfaces?.get(it) ?: it) }.orEmpty() +
        message.number(ADDRESS_VRF)?.let { "@$it" }.orEmpty()
    return text.takeIf { it.isNotEmpty() }
}

private fun two(number: Long) = number.toString().padStart(2, '0')

private fun clock(seconds: Long, always: Boolean): String {
    val ofDay = seconds % DAY_SECONDS
    val tail = if (always || ofDay % 60 != 0L) ":" + two(ofDay % 60) else ""
    return two(ofDay / HOUR_SECONDS) + ":" + two(ofDay % HOUR_SECONDS / 60) + tail
}

// seconds since 1970 in UTC, written the way WinBox 4 writes a date on every version of RouterOS: 2026-11-03
private fun calendar(epoch: Long): String {
    val shifted = epoch.floorDiv(DAY_SECONDS) + 719_468
    val era = shifted.floorDiv(146_097)
    val dayOfEra = shifted - era * 146_097
    val yearOfEra = (dayOfEra - dayOfEra / 1_460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
    val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
    val month = (5 * dayOfYear + 2) / 153
    val day = dayOfYear - (153 * month + 2) / 5 + 1
    val calendarMonth = if (month < 10) month + 3 else month - 9
    return "${yearOfEra + era * 400 + if (calendarMonth <= 2) 1 else 0}-${two(calendarMonth)}-${two(day)}"
}

// the offset from UTC is a signed number of seconds that the wire carries unsigned
private fun offset(number: Long): String {
    val signed = if (number > Int.MAX_VALUE) number - (1L shl 32) else number
    val seconds = if (signed < 0) -signed else signed
    return (if (signed < 0) "-" else "+") + two(seconds / HOUR_SECONDS) + ":" + two(seconds % HOUR_SECONDS / 60)
}

private fun M2Value?.number(): Long? = when (this) {
    is M2Value.U8 -> value.toLong()
    is M2Value.U32 -> value
    is M2Value.U64 -> value
    else -> null
}

private fun dotted(address: Long) = (0..3).joinToString(".") { ((address shr (8 * it)) and 0xFF).toString() }

// a network is its address and a mask in the byte order of the address; with a range the second number is the last address
private fun network(field: PackNativeField, address: Long, paired: M2Value?): String {
    val second = paired.number() ?: return dotted(address)
    if (!field.range) return dotted(address) + "/" + second.toInt().countOneBits()
    val start = swapped(address)
    val size = swapped(second) - start + 1
    return when {
        size == 1L -> dotted(address)
        size > 1 && size and (size - 1) == 0L && start % size == 0L -> dotted(address) + "/" + (32 - size.countTrailingZeroBits())
        else -> dotted(address) + "-" + dotted(second)
    }
}

private fun swapped(address: Long) = (0..3).fold(0L) { all, at -> (all shl 8) or ((address shr (8 * at)) and 0xFF) }

// the bits of a set are named by their number, from the lowest
private fun bits(field: PackNativeField, number: Long) =
    (0 until 32).filter { number and (1L shl it) != 0L }.joinToString(",") { field.names[it.toLong()] ?: it.toString() }

// a word between the parts of an element stands apart from them, a mark sticks to them
private fun between(separator: String?) = when {
    separator == null -> " "
    separator.any(Char::isLetter) -> " $separator "
    else -> separator
}

// a state of three: a bit up in the value is on, a bit up only in the mask is off, a bit in neither is not given
private fun tristate(field: PackNativeField, value: Long, mask: Long?): String =
    (0 until 32).filter { (value or (mask ?: 0L)) and (1L shl it) != 0L }.joinToString(",") { (if (value and (1L shl it) != 0L) "" else "!") + (field.names[it.toLong()] ?: it.toString()) }

private fun range(low: Long, high: Long?, shown: (Long) -> String = Long::toString) =
    if (high == null || high == low) shown(low) else shown(low) + ".." + shown(high)

// a list of ranges is a flat list of pairs, and a single value stands as a pair of equal numbers
private fun ranges(values: LongArray, shown: (Long) -> String = Long::toString) = values.toList().chunked(2).joinToString(", ") { range(it[0], it.getOrNull(1), shown) }

// the autonomous system sits in the high half of a community and the value in the low one
private fun community(value: Long) = "${value ushr 16}:${value and 0xFFFF}"

// a reply as text that stays the same while the router does
private fun marked(message: M2Message): String =
    message.fields.filter { it.key !in REQUEST_KEYS }.sortedBy { it.key }.joinToString(" ") { "${it.key.toString(16)}=${marked(it.value)}" }

private fun marked(value: M2Value): String = when (value) {
    is M2Value.Message -> "{${marked(value.value)}}"
    is M2Value.Messages -> value.value.joinToString(",", "[", "]") { "{${marked(it)}}" }
    is M2Value.Raw -> value.value.contentToString()
    is M2Value.Raws -> value.value.joinToString(",", "[", "]") { it.contentToString() }
    is M2Value.Address6 -> value.value.contentToString()
    is M2Value.Address6s -> value.value.joinToString(",", "[", "]") { it.contentToString() }
    is M2Value.U32s -> value.value.contentToString()
    is M2Value.U64s -> value.value.contentToString()
    is M2Value.Bools -> value.value.contentToString()
    else -> value.toString()
}

private val PREFIXES = listOf("", "k", "M", "G")

// a graph keeps the rates of every second in an array, and the field shows the last of them
private val LATEST = setOf("bitrate", "bigbitrate")

// a number is stepped up by a thousand at a time, one digit stays after the point, the unit is the postfix of the node
private fun prefixed(number: Long, unit: String?): String {
    var step = 0
    var divisor = 1L
    while (step < PREFIXES.lastIndex && number / divisor >= 1_000) {
        divisor *= 1_000
        step++
    }
    val text = if (step == 0) "$number" else "${number / divisor}.${number % divisor * 10 / divisor}"
    return if (unit.isNullOrEmpty()) text + PREFIXES[step] else "$text ${PREFIXES[step]}$unit"
}

private fun number(field: PackNativeField, number: Long, named: Map<Long, String>?, paired: M2Value?): String {
    when (field.kind) {
        "set", "multibits" -> return bits(field, number)
        "numflag" -> return field.names[number].orEmpty()
        "network" -> return network(field, number, paired)
        "multitristate" -> return tristate(field, number, paired.number())
        "numberrange", "bignumberrange" -> return range(number, paired.number())
        "ipaddrandport" -> return dotted(number) + paired.number()?.let { ":$it" }.orEmpty()
        "unit", "bigunit" -> return prefixed(number, field.postfix)
    }
    named?.get(number)?.let { return it }
    field.names[number]?.let { return it }
    val scale = field.scale?.takeIf { it > 1 }
    val written = when (field.kind) {
        "bool", "flag" -> (number != 0L).toString()
        "kbytes" -> (number * KIBI).toString()
        "ipaddr", "netmask" -> dotted(number)
        "clocktime" -> clock(number, always = false)
        "clockdate" -> calendar(number)
        "dateandtime" -> calendar(number) + " " + clock(number, always = true)
        "timezone" -> offset(number)
        "interval", "biginterval", "age" -> return if (scale == null) duration(number) else interval(number, scale)
        "fixedpoint", "bigfixedpoint", "decimal", "bigdecimal" -> scaled(number, scale)
        "integer" -> (if (number > Int.MAX_VALUE) number - (1L shl 32) else number).toString()
        else -> number.toString()
    }
    return written + field.postfix.orEmpty()
}

// the part of a second that the scale of a field keeps stands behind the seconds in milliseconds, as the console writes 1s500ms
private fun interval(number: Long, scale: Int): String {
    val millis = number % scale * 1_000 / scale
    return when {
        millis == 0L -> duration(number / scale)
        number < scale -> "${millis}ms"
        else -> duration(number / scale) + "${millis}ms"
    }
}

private fun scaled(number: Long, scale: Int?): String {
    if (scale == null) return number.toString()
    val digits = scale.toString().length - 1
    val whole = (number / scale).toString().removePrefix("-")
    val fraction = (number % scale).toString().removePrefix("-").padStart(digits, '0').trimEnd('0')
    return (if (number < 0) "-" else "") + whole + if (fraction.isEmpty()) "" else ".$fraction"
}

suspend fun openNativeObjects(host: String, port: Int, user: String, password: String, scope: CoroutineScope): NativeObjects =
    NativeObjectModel(NativeConnection.open(host, user, password, scope, port))

// an account of RADIUS logs in over this port only with the box of TCP 8291, so the windows of another login read through it
fun RouterOsLogin.nativeSide(scope: CoroutineScope) = NativeSide { port ->
    try {
        openNativeObjects(host, nativePort ?: port, user, password, scope)
    } catch (e: NoLocalUserException) {
        throw DeviceException(ErrorCategory.Unsupported, "this connection has no native channel", e)
    }
}
