package com.vasmarfas.networkhelm.routeros

import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.model.matches
import com.vasmarfas.networkhelm.model.naturalOrder
import com.vasmarfas.networkhelm.packs.MIRROR_TIME
import com.vasmarfas.networkhelm.packs.NATIVE_PATHS
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackCondition
import com.vasmarfas.networkhelm.packs.PackLookup
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.packs.PackNativeField
import com.vasmarfas.networkhelm.packs.PackNativeRef
import com.vasmarfas.networkhelm.packs.PackNativeRows
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.PackWindow
import com.vasmarfas.networkhelm.packs.QUERY_NO_COMMAND
import com.vasmarfas.networkhelm.session.Backoff
import com.vasmarfas.networkhelm.session.NativeObjects
import com.vasmarfas.networkhelm.session.NativeRun
import com.vasmarfas.networkhelm.session.NativeSide
import com.vasmarfas.networkhelm.session.QUERY_END
import com.vasmarfas.networkhelm.session.QUERY_PASS
import com.vasmarfas.networkhelm.session.RouterFacts
import com.vasmarfas.networkhelm.session.keepsWindow
import com.vasmarfas.networkhelm.transport.RequestOutcomeUnknownException
import com.vasmarfas.networkhelm.uidefs.ELEMENT_FIELDS
import com.vasmarfas.networkhelm.uidefs.TYPE_FIELD
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val ROWS = 500

private const val EXTRAS_EVERY = 3
private const val REOPEN_EVERY = 30
private const val DROPS = 2
private const val LINES_RETRIES = 3
private const val PROBES = 6
private const val TCP_PROBES = 12
private const val EARLY_MENU_MILLIS = 250L
private const val RECHECK_SECONDS = 300L
private const val IN_FLIGHT = 6
private const val QUERY_LEAST_MILLIS = 100L
private const val LOG_LEAST = 1_000
private const val MIRROR_TRIES = 3
private val CONNECTIONS = listOf(20L, 32L)
private val ADDRESS_LISTS = listOf(20L, 35L)
private const val SMALL_TABLE = 2_000
private val SLOW_TABLE = 500.milliseconds

private class Lookup(val column: PackLookup, val path: String, val table: PackNative) {
    var next: TimeMark? = null
    var revision: Int? = null
    private val values = HashMap<String, String?>()

    fun replace(rows: List<Item>) {
        values.clear()
        fun enter(key: String, value: String?) {
            values[key] = if (key in values) null else value
        }
        for (row in rows) {
            val mac = row[column.key]?.uppercase()?.takeUnless { it.isBlank() || it == "00:00:00:00:00:00" } ?: continue
            val value = row[column.value]?.takeIf { it.isNotBlank() }
            enter(mac, value)
            vlan(row)?.let { enter("$mac#$it", value) }
        }
    }

    // a MAC seen in several VLANs does not identify a port without its VID
    fun find(row: Item): String? {
        val mac = row[column.source]?.uppercase() ?: return null
        return values[vlan(row)?.let { "$mac#$it" } ?: mac]
    }

    private fun vlan(row: Item) = (row["vid"] ?: row["vlan-id"])?.takeIf { it.isNotBlank() }
}

private class Flight {
    var crowded = false
}

// the windows the router served at a check of a set of descriptions, by handler and command: whether each stands, and which stayed silent
@Serializable
internal class WindowVerdicts(val stands: Map<String, Boolean> = emptyMap(), val silent: Set<String> = emptySet(), val checkedAt: Long = 0)

private val verdictsJson = Json { ignoreUnknownKeys = true }

internal fun encodeVerdicts(verdicts: WindowVerdicts): String = verdictsJson.encodeToString(WindowVerdicts.serializer(), verdicts)

internal fun decodeVerdicts(text: String): WindowVerdicts? = try {
    verdictsJson.decodeFromString(WindowVerdicts.serializer(), text)
} catch (e: SerializationException) {
    null
}

private val zeroKinds = setOf("number", "integer", "interval", "group", MIRROR_TIME)

private val zeroTexts = setOf("0", "0s", "false", "00:00:00:00:00:00")

internal class NativeWindows(
    private val side: NativeSide?,
    private val port: suspend () -> Int?,
    private val every: Duration,
    private val time: TimeSource = TimeSource.Monotonic,
) {
    @Volatile
    private var specs: Map<String, PackNative> = emptyMap()

    @Volatile
    private var mirrors: Map<String, PackNative> = emptyMap()

    @Volatile
    private var tables: Map<String, PackPath> = emptyMap()

    // the mirrors of the menus whose windows the descriptions make from others, and the bundled tables of those menus
    @Volatile
    private var inherited: Map<String, PackNative> = emptyMap()

    @Volatile
    private var described: Map<String, PackPath> = emptyMap()
    private val lock = Mutex()
    // WinBox keeps up to six requests on its channel
    private val seats = Semaphore(IN_FLIGHT)
    private val solo = Mutex()
    private val ledger = Mutex()
    private val backoff = Backoff(time)
    private var opened: NativeObjects? = null

    @Volatile
    private var closed = false
    private val drops = HashMap<List<Long>, Int>()
    private val refused = HashMap<List<Long>, DeviceException>()
    // the handlers read beside others when the channel dropped; each is read alone next time, so that a drop is charged to the read that made it
    private val suspects = HashSet<List<Long>>()
    private val flights = HashSet<Flight>()
    // the handlers refused for staying silent at a check, which a check beside the reads asks again
    private val quiet = HashSet<String>()

    @Volatile
    private var streamConnections = true

    @Volatile
    private var streamAddresses: Boolean? = null

    suspend fun usable() = side != null && (side.sessionPort ?: port()) != null

    // the files of the descriptions come beside the reads of the windows, as WinBox takes them
    suspend fun resource(name: String): ByteArray? {
        val objects = try {
            objects()
        } catch (e: DeviceException) {
            return null
        }
        return try {
            objects.resource(name)
        } catch (e: DeviceException) {
            if (e.category == ErrorCategory.ConnectionLost) dropped(objects, e)
            null
        }
    }

    suspend fun facts(): RouterFacts? = alone {
        try {
            objects().facts()
        } catch (e: DeviceException) {
            null
        }
    }

    suspend fun forgetSilent() = ledger.withLock { quiet.clear() }

    fun keep(packs: List<Pack>) {
        specs = packs.flatMap { pack -> pack.paths.mapNotNull { (path, shown) -> shown.native?.let { path to it } } }.toMap()
        mirrors = packs.flatMap { pack -> pack.paths.mapNotNull { (path, shown) -> shown.mirror?.let { path to it } } }.toMap()
        tables = firstTables(packs)
    }

    fun inherit(mirrors: Map<String, PackNative>, bundled: Collection<Pack>) {
        inherited = mirrors
        described = firstTables(bundled)
    }

    private fun firstTables(packs: Collection<Pack>): Map<String, PackPath> = buildMap { for (pack in packs) for ((path, table) in pack.paths) { val _ = getOrPut(path) { table } } }

    fun mirror(path: MenuPath): PackNative? = path.toString().let { mirrors[it] ?: inherited[it] }

    val mirroring: Boolean get() = mirrors.isNotEmpty() || inherited.isNotEmpty()

    // the arguments of a mirrored menu the description of its window types, as WinBox builds its form: text, flags, IPv4 and MAC addresses by
    // their kind, a reference by the names of the rows of its table, read from the window of that table. The rest stays with the console: the
    // descriptions name the values of enumerations in the words of WinBox, a number or a time the console also takes as a word, auto or none,
    // has a range or a scale the descriptions do not give, and an IPv6 address may be a prefix there, as the link address of DHCP Relay
    suspend fun typed(path: MenuPath): Map<String, Argument> {
        val mirror = mirror(path)?.takeIf { !it.partial } ?: return emptyMap()
        val refs = mirror.fields.filter { it.kind == "enm" && it.refers != null && it.names.isEmpty() }
        val named = if (refs.isEmpty()) emptyMap() else listsOf(refs)
        return mirror.fields.mapNotNull { field -> typed(field, named[field.name])?.let { field.name to it } }.toMap()
    }

    private fun typed(field: PackNativeField, named: Named?): Argument? {
        if (field.names.isNotEmpty()) return null
        val type = when {
            field.refers != null -> if (field.kind == "enm" && named != null) ValueType.Enumeration() else return null
            field.kind == "string" && !field.offered -> ValueType.Text()
            field.kind == "bool" || field.kind == "flag" -> ValueType.YesNo
            field.kind == "ipaddr" -> ValueType.Ip4
            field.kind == "macaddr" -> ValueType.Mac
            else -> return null
        }
        val optional = field.refers != null && (field.optional || field.flag != null)
        return Argument(field.name, type, choices = named?.names.orEmpty(), negatable = field.negation != null, optional = optional, notes = named?.notes.orEmpty())
    }

    // as often as the window of the router reads the table of a menu again, and no more often than once a poll
    fun refresh(path: MenuPath): Duration? = path.toString().let { tables[it] ?: described[it] }?.refresh?.milliseconds?.coerceAtLeast(every)

    // what the table of a menu shows: its columns and the properties of its flags, icons and groups; a window of one record shows
    // its values for reading too, and those it works out its state from
    fun shown(path: MenuPath): Set<String> = path.toString().let { tables[it] ?: described[it] }?.let { table ->
        val record = if (mirror(path)?.single == true) table.readonly + table.derived.values.map { it.of } else emptyList()
        (table.columns + table.flags.map { it.property } + table.totals + listOfNotNull(table.category, table.iconBy) + record).toSet()
    }.orEmpty()

    // the descriptions the router serves hold windows of hardware and services it does not have; the object model says which by refusing them or by staying silent.
    // A check of the same descriptions made before stands in for a new one, a silent handler of it refused at once; a new check goes to found
    suspend fun alive(
        packs: List<Pack>,
        known: WindowVerdicts? = null,
        preview: (suspend (List<Pack>) -> Unit)? = null,
        found: suspend (WindowVerdicts) -> Unit = {},
    ): List<Pack> {
        val specs = checkedSpecs(packs)
        val verdicts = if (known != null && specs.all { keyOf(it) in known.stands }) {
            ledger.withLock {
                for (spec in specs) if (keyOf(spec) in known.silent) quiet += keyOf(spec)
            }
            known
        } else {
            val ordered = specs.sortedWith(compareBy<PackNative> { it.autostart }.thenBy { it.query == null })
            alone { share ->
                if (preview == null) return@alone checked(ordered, beside = false)
                checked(ordered, beside = false) { ready ->
                    val complete = packs.filter { pack ->
                        pack.window.tabs.isNotEmpty() && pack.window.tabs.all { tab ->
                            pack.paths[tab.path]?.native?.let { keyOf(it) in ready } == true
                        }
                    }
                    if (complete.any { !it.hidden }) {
                        share()
                        preview(complete)
                    }
                }
            }.also { if (it.fresh) found(it.verdicts) }.verdicts
        }
        val standing = packs.mapNotNull { pack ->
            val tabs = pack.window.tabs.filter { tab -> pack.paths[tab.path]?.native?.let { spec -> verdicts.stands[keyOf(spec)] != false } ?: true }
            when {
                tabs.size == pack.window.tabs.size -> pack
                tabs.isEmpty() -> null
                else -> Pack(pack.schema, pack.platform, pack.menu, PackWindow(pack.window.title, tabs, pack.window.selector), pack.paths, pack.forms, pack.labels, pack.since, pack.until, pack.native, pack.prio, pack.hidden)
            }
        }
        keep(standing)
        return standing
    }

    // the check of the windows again beside the reads, for the next connect: it does not hold the channel, charges no drop to a handler, and asks the
    // silent handlers too, so one that answers now is refused no more; null where the channel dropped under it
    suspend fun recheck(packs: List<Pack>, known: WindowVerdicts? = null): WindowVerdicts? {
        val specs = checkedSpecs(packs)
        if (known != null && Clock.System.now().epochSeconds - known.checkedAt in 0L until RECHECK_SECONDS) {
            if (ledger.withLock { flights.isNotEmpty() }) return null
            val early = specs.filter { it.autostart && known.stands[keyOf(it)] == true }
            if (early.isNotEmpty()) {
                val _ = checked(early, beside = true)
            }
            return null
        }
        return checked(specs.sortedByDescending { it.autostart }, beside = true).takeIf { it.fresh }?.verdicts
    }

    private class Probe(val stands: Boolean, val silent: Boolean = false, val lost: DeviceException? = null)

    private class Checked(val verdicts: WindowVerdicts, val fresh: Boolean)

    private fun checkedSpecs(packs: List<Pack>) =
        packs.flatMap { pack -> pack.window.tabs.mapNotNull { tab -> pack.paths[tab.path]?.native?.takeIf { stands(MenuPath.parse(tab.path)) } } }.distinctBy(::keyOf)

    // a handler may hold a table and queries, and the router refuses one command of it and not another
    private fun keyOf(spec: PackNative) = spec.handler.joinToString(",") + "/" + when {
        spec.query != null -> spec.query.poll.toString()
        spec.monitor -> "monitor"
        spec.single -> "single"
        else -> ""
    }

    // the windows of one pass are asked about a few at a time, so that handlers which stay silent cost their waiting once and not each in turn
    private suspend fun checked(specs: List<PackNative>, beside: Boolean, preview: (suspend (Set<String>) -> Unit)? = null): Checked {
        val objects = try {
            objects()
        } catch (e: DeviceException) {
            return Checked(WindowVerdicts(specs.associate { keyOf(it) to e.keepsWindow() }), fresh = false)
        }
        val parallel = when {
            beside -> 1
            side?.directTcp == true -> TCP_PROBES
            else -> PROBES
        }
        val gate = Semaphore(parallel)
        val probes = coroutineScope {
            val pending = specs.map { spec -> async { spec to gate.withPermit { probe(objects, spec, again = beside) } } }
            if (preview != null) {
                while (true) {
                    withTimeoutOrNull(EARLY_MENU_MILLIS) { pending.awaitAll() }?.let { return@coroutineScope it }
                    val done = pending.filter { it.isCompleted }
                    if (pending.size - done.size > parallel - IN_FLIGHT / 2) continue
                    val replies = done.awaitAll()
                    if (replies.none { it.second.lost != null }) {
                        preview(replies.filter { it.second.stands }.mapTo(HashSet()) { keyOf(it.first) })
                    }
                    break
                }
            }
            pending.awaitAll()
        }
        for ((spec, probe) in probes) {
            ledger.withLock {
                if (probe.silent) quiet += keyOf(spec) else if (probe.stands) quiet -= keyOf(spec)
            }
            if (!beside) probe.lost?.let { lost(objects, spec, it) }
        }
        val verdicts = WindowVerdicts(probes.associate { (spec, probe) -> keyOf(spec) to probe.stands }, probes.filter { it.second.silent }.mapTo(HashSet()) { keyOf(it.first) }, Clock.System.now().epochSeconds)
        return Checked(verdicts, fresh = probes.none { it.second.lost != null })
    }

    private suspend fun probe(objects: NativeObjects, spec: PackNative, again: Boolean = false): Probe {
        if (ledger.withLock { spec.handler in refused || !again && keyOf(spec) in quiet }) return Probe(false)
        return try {
            objects.answers(spec).let { Probe(it, silent = !it) }
        } catch (e: DeviceException) {
            Probe(e.keepsWindow(), lost = e.takeIf { it.category == ErrorCategory.ConnectionLost })
        }
    }

    fun spec(path: MenuPath): PackNative? = specs[path.toString()]

    // a window of a query stands under the path of the console command it replaces
    fun stands(path: MenuPath) = path.segments.firstOrNull() == NATIVE_PATHS || specs[path.toString()]?.query != null

    suspend fun schema(path: MenuPath, spec: PackNative, lists: Boolean = false): MenuSchema {
        spec.query?.let { query ->
            val rows = if (lists) listsOf(query.request) else null
            return MenuSchema(
                path, NodeKind.Command, emptyList(), emptyList(),
                query.request.map { argument(it, true, rows?.get(it.name), rows != null).copy(optional = it.flag != null || it.name in query.optional) },
                listens = false,
            )
        }
        val commands = listOfNotNull("set".takeIf { spec.edit }, "add".takeIf { spec.add }, "remove".takeIf { spec.remove }, "move".takeIf { spec.move }) + spec.doits.map(Int::toString)
        // a form offers the rows of the tables its fields refer to and the names its strings take, as the interfaces and the chains of a rule
        val rows = if (lists && spec.edit) listsOf(spec.fields.filter { it.writable }) else null
        val arguments = buildList {
            for (field in spec.fields) add(argument(field, spec.edit, rows?.get(field.name), unit = field.postfix?.trim()?.takeIf { it.isNotEmpty() }))
            for (column in spec.lookups) add(Argument(column.name, ValueType.Text(), readOnly = true))
        }
        return MenuSchema(path, if (spec.single) NodeKind.Settings else NodeKind.List, emptyList(), commands, arguments, listens = false)
    }

    // the dropdowns of a request: the names of the rows of the table a field refers to, read once when the window opens, with their comments where the console
    // mirrors the table. A table that cannot be read leaves the field a line of text
    private suspend fun listsOf(fields: List<PackNativeField>): Map<String, Named> {
        val refs = fields.associate { field ->
            val shapes = when (field.kind) {
                "addr" -> emptyList()
                // an interface of a list is chosen, an address of it is typed
                "multi" -> field.parts.flatMap { listOf(it) + it.members }.filter { it.kind != "addr" }
                else -> listOf(field) + field.members
            }
            field.name to shapes.firstNotNullOfOrNull { it.refers ?: it.choices }
        }
        val read = HashMap<PackNativeRef, Named>()
        for (ref in refs.values.filterNotNull().flatMap { it.tables() }.distinct()) {
            read[ref] = try {
                written { objects -> (if (ref.only == null) commented(objects, ref) else limited(objects, ref, ref.only)) ?: sorted(objects.names(ref).values) }
            } catch (e: DeviceException) {
                sorted(emptyList())
            }
        }
        return refs.mapNotNull { (name, ref) -> ref?.tables()?.mapNotNull { read[it] }?.reduce(Named::plus)?.takeIf { it.names.isNotEmpty() }?.let { name to it } }.toMap()
    }

    // the router names the field its rows are chosen by, the type of an interface for one, which the names alone do not hold
    private suspend fun limited(objects: NativeObjects, ref: PackNativeRef, only: PackNativeRows): Named? {
        val titles = ref.keys.map { PackNativeField("title-$it", it, "string", letter = "s") }
        val asked = PackNativeField("asked", only.key, "number", letter = only.letter)
        val rows = objects.read(PackNative(ref.handler, titles + asked + ELEMENT_FIELDS.first { it.name == "comment" })) ?: return null
        val named = rows.filter { PackCondition.matches(only.values, it[asked.name].orEmpty()) }
            .map { row -> titles.mapNotNull { title -> row[title.name]?.ifEmpty { null } }.joinToString(ref.separator) to row["comment"].orEmpty() }
        return sorted(named.map { it.first }, named.filter { it.second.isNotEmpty() }.toMap())
    }

    // the mirror of the table names its rows by the key the field refers to them by, and gives their comments as well
    private suspend fun commented(objects: NativeObjects, ref: PackNativeRef): Named? {
        val key = ref.keys.singleOrNull() ?: return null
        val table = (mirrors.values + inherited.values).firstOrNull { mirror ->
            mirror.handler == ref.handler && mirror.only.isEmpty() && mirror.fields.any { it.name == "name" && it.key == key } && mirror.fields.any { it.name == "comment" }
        } ?: return null
        val rows = objects.read(table) ?: return null
        return sorted(rows.mapNotNull { it["name"] }, rows.mapNotNull { row -> row["comment"]?.takeIf { it.isNotEmpty() }?.let { comment -> row["name"]?.let { it to comment } } }.toMap())
    }

    // in the order WinBox shows them, vlan5 before vlan10, and not in the order the rows were made
    private fun sorted(names: Collection<String>, notes: Map<String, String> = emptyMap()) = Named(names.filter { it.isNotEmpty() }.distinct().sortedWith(naturalOrder), notes)

    private class Named(val names: List<String>, val notes: Map<String, String>) {
        // the lists of interfaces stand after the interfaces
        operator fun plus(next: Named) = Named((names + next.names).distinct(), next.notes + notes)
    }

    // the kinds of a list of values the router describes and the element of each, a multi field names its element itself
    private val manyOf = mapOf(
        "multistring" to ValueType.Text(), "multinumber" to ValueType.Integer(), "multibignumber" to ValueType.Integer(),
        "multiipaddr" to ValueType.Ip4, "multiip6addr" to ValueType.Ip6, "multinetwork" to ValueType.Ip4Range, "multinetwork6" to ValueType.Ip6Prefix,
        "multimacaddr" to ValueType.Mac, "multiraw" to ValueType.Hex, "multitristatearray" to ValueType.Text(),
    )

    private fun argument(field: PackNativeField, edit: Boolean, listed: Named? = null, asked: Boolean = false, unit: String? = null): Argument {
        val shape = if (field.kind == "union") field.members.first() else if (asked && field.kind == "multi") field.parts.single() else field
        // a name of nothing is the state of a field the router has not set, no choice to make
        val choices = (shape.names.entries.sortedBy { it.key }.map { it.value } + listed?.names.orEmpty()).filter { it.isNotEmpty() }.distinct()
        val type = when {
            asked && (field.kind == "multi" || field.kind == "multinumber") && choices.isNotEmpty() -> ValueType.Enumeration(multiple = true, closed = true)
            field.kind == "union" && choices.isNotEmpty() -> ValueType.Enumeration()
            field.kind == "enm" && choices.isNotEmpty() -> ValueType.Enumeration(closed = true)
            // a number with names, as the protocol of a rule, offers the names and takes any number besides
            (field.kind == "number" || field.kind == "integer") && choices.isNotEmpty() -> ValueType.Enumeration()
            field.secret -> ValueType.Secret
            field.kind == "string" && choices.isNotEmpty() -> ValueType.Enumeration()
            field.kind == "set" && choices.isNotEmpty() -> ValueType.Enumeration(multiple = true, closed = true)
            // a group is open or closed by the flag under its id, as TOS of a rule
            field.kind == "bool" || field.kind == "flag" || field.kind == "group" -> ValueType.YesNo
            field.kind == "interval" -> ValueType.Time
            field.kind == "ipaddr" || field.kind == "netmask" -> ValueType.Ip4
            field.kind == "ip6addr" -> ValueType.Ip6
            field.kind == "macaddr" -> ValueType.Mac
            field.kind == "number" || field.kind == "integer" || field.kind == "bignumber" || field.kind == "bytes" || field.kind == "bigbytes" || field.kind == "kbytes" -> ValueType.Integer(unit = unit)
            field.kind == "fixedpoint" || field.kind == "decimal" || field.kind == "bigdecimal" -> ValueType.Decimal(unit = unit)
            // a list of a form is one line for each value, as WinBox shows it, and goes to the router as before, the values joined
            field.kind == "tags" -> ValueType.Many(if (choices.isEmpty()) ValueType.Text() else ValueType.Enumeration(), separator = "\n", prefixes = field.parts.drop(1).map { it.name })
            field.kind == "multi" -> field.parts.single().let { ValueType.Many(argument(it, edit, listed).type, separator = ", ", negatable = it.negation != null) }
            field.kind == "multiintervalrange" -> ValueType.Many(ValueType.Text(), separator = ", ")
            field.kind in manyOf -> ValueType.Many(if (choices.isEmpty()) manyOf.getValue(field.kind) else ValueType.Enumeration(), negatable = field.kind == "multitristatearray")
            field.kind == "as" -> ValueType.Integer()
            field.kind == "raw" -> ValueType.Hex
            else -> ValueType.Text()
        }
        val numbered = type is ValueType.Enumeration && (field.kind == "union" && field.members.size > 1 && field.members.drop(1).all { it.kind == "number" || it.kind == "integer" } || field.kind == "number" || field.kind == "integer")
        val offered = if (field.kind == "multi") argument(field.parts.single(), edit, listed).choices else choices
        return Argument(field.name, type, choices = if (type is ValueType.Enumeration || type is ValueType.Many) offered else emptyList(), readOnly = !edit || !field.writable, negatable = field.negation != null, optional = field.flag != null || field.optional && edit && field.writable, depends = field.depends, default = field.default, editable = numbered, labels = listed?.names.orEmpty().associateWith { it }, notes = listed?.notes.orEmpty())
    }

    suspend fun change(spec: PackNative, id: String?, values: Map<String, String?>) = written { it.change(spec, id, values) }

    suspend fun create(spec: PackNative, values: Map<String, String>): String = written { it.create(spec, values) }

    suspend fun delete(spec: PackNative, ids: List<String>) = written { objects -> ids.forEach { objects.delete(spec, it) } }

    suspend fun move(spec: PackNative, ids: List<String>, before: String?) = written { objects -> ids.forEach { objects.move(spec, it, before) } }

    suspend fun act(spec: PackNative, command: String, id: String?) {
        val number = command.toIntOrNull()?.takeIf { it in spec.doits } ?: throw DeviceException(ErrorCategory.ArgumentValue, "$command is no command of the window")
        if (number in spec.arrayCommands && id.isNullOrBlank()) throw DeviceException(ErrorCategory.ArgumentValue, "id is required")
        written { it.act(spec, number, id) }
    }

    // the window of a query or an action runs while it is collected: the start, a read every refresh of the window, and the cancel when the window stops or the router says it is done
    fun query(spec: PackNative, values: Map<String, String>): Flow<Item> = flow {
        val query = spec.query ?: throw DeviceException(ErrorCategory.MissingItem, "no query at [${spec.handler.joinToString(",")}]")
        query.missingTarget(values)?.let { throw DeviceException(ErrorCategory.ArgumentValue, "$it is required") }
        var run: NativeRun? = null
        var channel: NativeObjects? = null
        try {
            // a start that is waited for to the end gives the run that the cancel is sent to, whenever the window is stopped
            try {
                withContext(NonCancellable) {
                    val begin: suspend () -> NativeRun = { counted(spec) { objects -> objects.start(spec, values).also { run = it; channel = objects } } }
                    try {
                        begin()
                    } catch (e: DeviceException) {
                        // a lost reply does not tell whether the router already ran the command
                        if (e.category != ErrorCategory.ConnectionLost) throw e
                        if (query.action || query.confirmStart || query.poll == QUERY_NO_COMMAND) throw RequestOutcomeUnknownException(e)
                        begin()
                    }
                }
            } catch (e: DeviceException) {
                if (e.category == ErrorCategory.Unsupported && query.fallback != null) specs = specs.filterValues { it !== spec }
                throw e
            }
            val started = run ?: return@flow
            // a command window sends its command once, and the answer to it is all there is
            if (query.poll == QUERY_NO_COMMAND) return@flow
            var pass = 0
            var shown: List<Item>? = null
            while (true) {
                val read = counted(spec, channel) { started.read() }
                if (!read.snapshot) {
                    read.rows.forEach { emit(it) }
                } else if (read.rows != shown) {
                    pass++
                    read.rows.forEach { emit(it.copy(values = it.values + (QUERY_PASS to pass.toString()))) }
                    emit(Item(QUERY_END, mapOf(QUERY_PASS to pass.toString())))
                    shown = read.rows
                }
                if (read.finished) return@flow
                delay(maxOf(query.refresh, QUERY_LEAST_MILLIS))
            }
        } finally {
            val started = run
            if (started != null) {
                withContext(NonCancellable) {
                    try {
                        seats.withPermit { started.cancel() }
                    } catch (e: DeviceException) {
                        // a channel that dropped took the query with it
                    }
                }
            }
        }
    }

    // a write waits for the reads that are on the channel; a channel that drops under it is let go, and whether the write reached the router stays unknown
    private suspend fun <T> written(action: suspend (NativeObjects) -> T): T = alone {
        val objects = objects()
        try {
            action(objects)
        } catch (e: DeviceException) {
            if (e.category == ErrorCategory.ConnectionLost) dropped(objects, e)
            throw e
        }
    }

    suspend fun count(spec: PackNative, filter: Filter? = null): Int {
        if (filter != null && spec.lookups.isNotEmpty()) return list(spec, filter).filterIsInstance<ListEvent.Snapshot>().first().items.size
        val rows = read(spec, null).orEmpty()
        return if (filter == null) rows.size else rows.count { filter.matches(it) }
    }

    // a console menu read from its window of the WinBox port as a subscription gets it, page by page, or by getall where the router
    // does not send it that way; a read the table changed under is made again, and null is a channel that cannot give it now
    suspend fun mirrored(spec: PackNative, expected: Int, page: suspend (List<Item>) -> Unit): List<Item>? {
        repeat(MIRROR_TRIES) {
            try {
                return counted(spec) { objects -> objects.dump(spec, expected, page) ?: objects.read(spec, null) }
            } catch (e: DeviceException) {
                if (e.category != ErrorCategory.MissingItem) return null
            }
        }
        return null
    }

    // a console menu read whole from its window, up to the rows the window shows; a read the table changed under between two pages is made again
    suspend fun whole(spec: PackNative): List<Item>? {
        repeat(MIRROR_TRIES) {
            try {
                return read(spec, spec.most)
            } catch (e: DeviceException) {
                if (e.category != ErrorCategory.MissingItem) throw e
            }
        }
        return null
    }

    suspend fun item(spec: PackNative, id: String?): Item? {
        if (id == null) return if (spec.single) read(spec, null)?.singleOrNull() else null
        return read(spec, null)?.firstOrNull { it.id == id }
    }

    private fun lookup(column: PackLookup): Lookup? {
        val (path, table) = specs.entries.firstOrNull { (_, spec) ->
            spec.handler == column.handler && !spec.single && !spec.log && spec.query == null && spec.only.isEmpty() && spec.filter.isEmpty() &&
                spec.fields.any { it.name == column.key && it.kind == "macaddr" && !it.secret } &&
                spec.fields.any { it.name == column.value && (it.kind == "string" || it.kind == "enm") && !it.secret }
        } ?: return null
        val fields = table.fields.filter { !it.secret && (it.name == column.key || it.name == column.value || it.name == "vid" || it.name == "vlan-id") }
        return Lookup(column, path, table.copy(fields = fields, whole = true, lookups = emptyList()))
    }

    private suspend fun refresh(lookup: Lookup, revision: Int?, source: List<Item>): Boolean {
        if (revision == lookup.revision && lookup.next?.hasNotPassedNow() == true) return false
        if (source.none { !it[lookup.column.source].isNullOrBlank() }) return false
        val started = time.markNow()
        val rows = try {
            read(lookup.table, ROWS)
        } catch (e: DeviceException) {
            if (e.category == ErrorCategory.ConnectionLost || e.category == ErrorCategory.Interrupted) throw e
            null
        }
        lookup.replace(rows.orEmpty())
        lookup.revision = revision
        lookup.next = time.markNow() + maxOf(if (rows == null) 60.seconds else 15.seconds, started.elapsedNow() * 9)
        return true
    }

    // a read takes at most a tenth of the time, as a list of the console does
    fun list(
        spec: PackNative,
        filter: Filter? = null,
        period: Duration = every,
        touched: StateFlow<Map<String, Int>>? = null,
        key: String = "",
    ): Flow<ListEvent> = flow {
        val lookups = spec.lookups.mapNotNull(::lookup)
        val derived = filter != null && spec.lookups.isNotEmpty() && filter.properties().any { name -> spec.lookups.any { it.name == name } }
        fun selected(rows: List<Item>) = if (filter == null || derived) rows else rows.filter { filter.matches(it) }
        val connections = spec.handler == CONNECTIONS && !spec.single && spec.query == null
        val addresses = spec.handler == ADDRESS_LISTS && !spec.single && spec.query == null
        val typeFilter = filter?.takeIf { it.properties().singleOrNull() == TYPE_FIELD }
        var shown: List<Item>? = null
        var source: List<Item>? = null
        while (true) {
            val seen = touched?.value?.get(key)
            val started = time.markNow()
            val subscribe = connections && streamConnections || addresses && streamAddresses == true
            val items = if (connections || addresses || shown == null && (!spec.single || spec.autostart)) {
                var read = 0
                suspend fun page(batch: List<Item>) {
                    if (shown != null || derived) return
                    val rows = selected(normalized(spec, batch))
                    if (rows.isNotEmpty()) {
                        read += rows.size
                        emit(ListEvent.Progress(read, 0, rows))
                    }
                }
                var streamed = false
                val all = counted(spec) { objects ->
                    val subscribed = if (subscribe) objects.dump(spec, null, ::page) else null
                    streamed = subscribed != null
                    subscribed ?: if (shown == null) objects.readTable(spec, typeFilter, ::page) else objects.read(spec)
                }.orEmpty()
                val slow = started.elapsedNow() > SLOW_TABLE
                if (connections) {
                    streamConnections = if (subscribe) streamed && all.size >= SMALL_TABLE else all.size >= SMALL_TABLE || slow
                    if (streamAddresses == null && streamed && slow && all.size >= SMALL_TABLE) streamAddresses = true
                }
                if (addresses) streamAddresses = all.size in ROWS..SMALL_TABLE && (if (subscribe) streamed else slow)
                selected(normalized(spec, all))
            } else selected(read(spec, null).orEmpty())
            if (lookups.isEmpty() || items.isEmpty()) {
                val visible = if (derived) items.filter { filter.matches(it) } else items
                if (visible != shown) emit(ListEvent.Snapshot(visible))
                shown = visible
                source = null
            } else {
                if (shown == null && !derived) {
                    emit(ListEvent.Snapshot(items))
                    shown = items
                }
                var changed = items != source
                for (lookup in lookups) if (refresh(lookup, touched?.value?.get(lookup.path), items)) changed = true
                if (changed) {
                    val visible = items.mapNotNull { item ->
                        var values: MutableMap<String, String>? = null
                        for (lookup in lookups) {
                            val value = lookup.find(item) ?: continue
                            if (values == null) values = item.values.toMutableMap()
                            values[lookup.column.name] = value
                        }
                        val row = if (values == null) item else item.copy(values = values)
                        row.takeUnless { derived && !filter.matches(it) }
                    }
                    if (visible != shown) emit(ListEvent.Snapshot(visible))
                    shown = visible
                    source = items
                }
            }
            val wait = maxOf(period, started.elapsedNow() * 9)
            if (touched == null) delay(wait) else withTimeoutOrNull(wait) { touched.first { it[key] != seen } }
        }
    }

    // the lines of a log are read from the object model, the whole buffer once and then the lines added; when the object model fails, or has no lines where the console has some, the console reads the log
    fun lines(spec: PackNative, console: Flow<ListEvent>, held: suspend () -> Int): Flow<ListEvent> = flow {
        var run: NativeRun? = null
        var channel: NativeObjects? = null
        var kept = emptyList<Item>()
        var keep = LOG_LEAST
        var first = true
        var retries = 0
        while (true) {
            val read = try {
                val reading = run ?: counted(spec) { objects -> objects.lines(spec).also { channel = objects } }.also { run = it }
                counted(spec, channel) { reading.read() }.also {
                    if (first && it.rows.isEmpty() && held() > 0) throw DeviceException(ErrorCategory.Unsupported, "the object model has no lines where the console has some")
                }
            } catch (e: DeviceException) {
                // a channel that dropped under a read is opened again a few times, a log the object model cannot give, or a channel that cannot be opened, is left to the console;
                // the channel of the session itself goes down with the console, so it waits for the connection to come back
                val waits = run == null && side?.sessionPort != null && e.category == ErrorCategory.ConnectionLost
                if (!waits && (e.category != ErrorCategory.ConnectionLost || run == null || ++retries > LINES_RETRIES)) break
                run = null
                delay(every)
                continue
            }
            retries = 0
            if (read.snapshot) kept = read.rows else if (read.rows.isNotEmpty()) kept += read.rows
            if (first) keep = maxOf(keep, kept.size)
            if (kept.size > keep) kept = kept.takeLast(keep)
            if (first || read.snapshot || read.rows.isNotEmpty()) emit(ListEvent.Snapshot(kept))
            first = false
            delay(every)
        }
        emitAll(console)
    }

    fun joined(console: Flow<ListEvent>, spec: PackNative): Flow<ListEvent> = channelFlow {
        val shared = Mutex()
        val rows = LinkedHashMap<String, Item>()
        var extras = emptyMap<String, Map<String, String>>()
        // the console prints the one record of a window of settings without the id the object model gives it
        fun extra(id: String, among: Map<String, Map<String, String>>) = if (spec.single) among.values.firstOrNull() else among[id]
        fun merged(item: Item) = extra(item.id, extras)?.let { item.copy(values = it + item.values) } ?: item
        val reader = launch {
            while (true) {
                val read = try {
                    read(spec, ROWS) ?: return@launch
                } catch (e: DeviceException) {
                    if (e.category != ErrorCategory.ConnectionLost) return@launch
                    delay(every * REOPEN_EVERY)
                    continue
                }
                shared.withLock {
                    val fresh = read.associate { it.id to it.values }
                    val changed = rows.values.filter { extra(it.id, fresh) != extra(it.id, extras) }
                    extras = fresh
                    changed.forEach { send(ListEvent.Upsert(merged(it))) }
                }
                delay(every * EXTRAS_EVERY)
            }
        }
        try {
            console.collect { event ->
                shared.withLock {
                    when (event) {
                        is ListEvent.Snapshot -> {
                            rows.clear()
                            event.items.forEach { rows[it.id] = it }
                            send(ListEvent.Snapshot(event.items.map(::merged)))
                        }
                        is ListEvent.Upsert -> {
                            rows[event.item.id] = event.item
                            send(ListEvent.Upsert(merged(event.item), event.next))
                        }
                        is ListEvent.Removed -> {
                            rows.remove(event.id)
                            send(event)
                        }
                        is ListEvent.Progress -> {
                            if (event.read == 0) rows.clear()
                            send(event)
                        }
                    }
                }
            }
        } finally {
            reader.cancel()
        }
    }

    suspend fun joined(item: Item, spec: PackNative): Item = try {
        read(spec, ROWS)?.firstOrNull { spec.single || it.id == item.id }?.let { item.copy(values = it.values + item.values) } ?: item
    } catch (e: DeviceException) {
        item
    }

    fun close() {
        closed = true
        opened?.close()
        opened = null
    }

    private suspend fun read(spec: PackNative, limit: Int?): List<Item>? = counted(spec) { objects -> objects.read(spec, limit) }?.let { normalized(spec, it) }

    private fun normalized(spec: PackNative, items: List<Item>): List<Item> {
        // a number the router may leave unset it sends as 0 and a group it sends as off, which WinBox shows as unset with its plus button, as ARP Timeout of an ethernet
        val zeros = spec.fields.filter {
            it.optional && !it.keyed && it.unset == null && it.flag == null && (it.kind in zeroKinds || it.name == "admin-mac")
        }.map { it.name }.toSet()
        val rows = if (spec.filter.isEmpty()) items else items.filter { row ->
            spec.filter.all { (name, values) -> PackCondition.matches(values, row[name].orEmpty()) }
        }
        return if (zeros.isEmpty()) rows else rows.map { item ->
            if (zeros.none { item[it] in zeroTexts }) item
            else item.copy(values = item.values.filterNot { (name, value) -> name in zeros && value in zeroTexts })
        }
    }

    // reads share the channel; a run lives on the channel that started it and does not go on a new one
    private suspend fun <T> counted(spec: PackNative, owner: NativeObjects? = null, action: suspend (NativeObjects) -> T): T {
        val suspect = ledger.withLock {
            refused[spec.handler]?.let { throw it }
            if (quiet.isNotEmpty() && keyOf(spec) in quiet) throw DeviceException(ErrorCategory.Unsupported, "the router does not answer [${spec.handler.joinToString(",")}]")
            spec.handler in suspects
        }
        return if (suspect) alone { flown(spec, owner, action) } else seats.withPermit { flown(spec, owner, action) }
    }

    private suspend fun <T> flown(spec: PackNative, owner: NativeObjects?, action: suspend (NativeObjects) -> T): T {
        val objects = if (owner == null) objects() else lock.withLock { opened }?.takeIf { it === owner } ?: throw DeviceException(ErrorCategory.ConnectionLost, "the channel of the window dropped")
        val flight = Flight()
        ledger.withLock {
            flights.forEach { it.crowded = true }
            flight.crowded = flights.isNotEmpty()
            flights += flight
        }
        try {
            return action(objects).also {
                ledger.withLock {
                    drops.remove(spec.handler)
                    suspects.remove(spec.handler)
                }
            }
        } catch (e: DeviceException) {
            if (e.category == ErrorCategory.ConnectionLost) {
                val crowded = ledger.withLock { flight.crowded.also { if (it) suspects += spec.handler } }
                if (crowded) dropped(objects, e) else lost(objects, spec, e)
            }
            throw e
        } finally {
            withContext(NonCancellable) { ledger.withLock { flights -= flight } }
        }
    }

    // a near-complete menu can admit reads while it waits for silent handlers. Writes still wait for the full check.
    private suspend fun <T> alone(action: suspend (() -> Unit) -> T): T = solo.withLock {
        var held = 0
        try {
            repeat(IN_FLIGHT) {
                seats.acquire()
                held++
            }
            action {
                repeat(IN_FLIGHT / 2) {
                    held--
                    seats.release()
                }
            }
        } finally {
            repeat(held) { seats.release() }
        }
    }

    private suspend fun lost(objects: NativeObjects, spec: PackNative, cause: DeviceException) {
        ledger.withLock {
            val times = (drops[spec.handler] ?: 0) + 1
            drops[spec.handler] = times
            if (times >= DROPS) refused[spec.handler] = DeviceException(ErrorCategory.Unsupported, "the router drops the channel every time [${spec.handler.joinToString(",")}] is read", cause)
        }
        dropped(objects, cause)
    }

    private suspend fun dropped(objects: NativeObjects, cause: DeviceException) = lock.withLock {
        if (opened === objects) {
            opened = null
            objects.close()
            backoff.lost(cause)
        }
    }

    private suspend fun objects(): NativeObjects = lock.withLock {
        opened ?: run {
            if (closed) throw gone()
            // a side over the connection of the session logs in nowhere, and that connection spaces its own logins
            val fresh = if (side?.sessionPort != null) open() else backoff.opening(::open)
            if (closed) {
                fresh.close()
                throw gone()
            }
            fresh.also { opened = it }
        }
    }

    private fun gone() = DeviceException(ErrorCategory.ConnectionLost, "the session is closed")

    private suspend fun open(): NativeObjects {
        val side = side ?: throw DeviceException(ErrorCategory.Unsupported, "this connection has no native channel")
        val port = side.sessionPort ?: port() ?: throw DeviceException(ErrorCategory.Unsupported, "the WinBox service of the router is off")
        return try {
            side.open(port)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DeviceException) {
            throw e
        } catch (e: Exception) {
            // a firewall closes the port of a service the router keeps on, and for the windows that is the service being off
            throw DeviceException(ErrorCategory.Unsupported, "the WinBox port of the router does not answer", e)
        }
    }
}
