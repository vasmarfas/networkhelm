package com.vasmarfas.networkhelm.demo

import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Capabilities
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.SafeModeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.model.matches
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.packs.packName
import com.vasmarfas.networkhelm.routeros.RouterOsVersion
import com.vasmarfas.networkhelm.routeros.knownArguments
import com.vasmarfas.networkhelm.session.ConnectionPage
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.SafeMode
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.ssh.TerminalSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.TimeSource

typealias Live = (row: Item, tick: Int) -> Map<String, String>

internal class DemoMenu(
    val kind: NodeKind,
    val rows: List<Item>,
    val fields: List<Argument>,
    val writable: Boolean,
    val ordered: Boolean,
    val live: Live?,
    val command: ((Map<String, String>) -> Flow<Item>)?,
)

private val packsOfPlatform: Map<String, List<Pack>> by lazy { bundledPacks().values.groupBy { it.platform } }

private val yesNo = setOf("true", "false", "yes", "no")

// what a device only reports: no session of the app takes these back, nor the version of a program on a Linux host
private val reported = setOf("state", "status", "running", "uptime")

class DemoSession internal constructor(
    override val device: DeviceInfo,
    override val capabilities: Capabilities,
    private val menus: Map<MenuPath, DemoMenu>,
    private val ids: (Int) -> String,
) : DeviceSession {
    private class Change(val path: MenuPath, val before: List<Item>, val after: List<Item>, val record: Item)
    private class Journal(val changes: List<Change> = emptyList(), val undone: Int = 0)

    private val lock = Mutex()
    private val history = MenuPath.parse("system/history")
    private var journal = Journal()
    private var savedJournal = journal
    private var serial = menus[history]?.rows.orEmpty().size
    private val lists = MutableStateFlow(menus.mapValues { (_, menu) -> menu.rows })
    private var created = menus.values.sumOf { it.rows.size }
    private val held = MutableStateFlow(false)
    private val edits = MutableStateFlow(0)
    private var saved: Map<MenuPath, List<Item>> = emptyMap()
    private val born = TimeSource.Monotonic.markNow()

    override val safeMode: SafeMode? = if (capabilities.safeMode == SafeModeKind.None) null else Hold()
    override val ssh: SshSession? = null
    override val terminalSession = if (device.platform == Platform.RouterOs && capabilities.terminal) {
        TerminalSession { _, _, _ -> DemoConsole(this) }
    } else null

    private val shown: Map<MenuPath, Pair<PackPath, Pack>> by lazy {
        // the pack of another release, as the SNTP Client of RouterOS 6 beside the NTP Client of 7, does not speak for this one
        val release = RouterOsVersion.parse(device.version)
        val found = LinkedHashMap<MenuPath, Pair<PackPath, Pack>>()
        for (pack in packsOfPlatform[device.platform.packName].orEmpty().filter { release?.within(it.since, it.until) != false }) {
            for ((path, info) in pack.paths) { val _ = found.getOrPut(MenuPath.parse(path)) { info to pack } }
        }
        found
    }

    override suspend fun describe(path: MenuPath): MenuSchema {
        val depth = path.segments.size
        val below = menus.keys.filter { it.segments.size > depth && it.segments.take(depth) == path.segments }
        val commands = below.filter { it.segments.size == depth + 1 && menus.getValue(it).kind == NodeKind.Command }.map { it.segments[depth] }
        val children = below.filterNot { it.segments.size == depth + 1 && menus.getValue(it).kind == NodeKind.Command }.map { it.segments[depth] }.distinct()
        val menu = menus[path]
        return when {
            menu == null && below.isEmpty() -> throw DeviceException(ErrorCategory.MissingItem, "no such menu: $path")
            menu == null -> MenuSchema(path, NodeKind.Directory, children, commands, emptyList())
            else -> MenuSchema(path, menu.kind, children, (own(menu) + commands + actions(path)).distinct(), arguments(path, menu))
        }
    }

    override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
        val menu = menu(path)
        val live = menu.live
        if (live != null) {
            while (true) {
                val tick = tick()
                val rows = lists.value[path].orEmpty().let { all -> if (menu.kind == NodeKind.Settings) all.take(1) else all.filter { filter?.matches(it) != false } }
                emit(ListEvent.Snapshot(rows.map { Item(it.id, it.values + live(it, tick)) }))
                delay(1000)
            }
        }
        emitAll(lists.map { all -> all[path].orEmpty().filter { filter?.matches(it) != false } }.distinctUntilChanged().map { ListEvent.Snapshot(it) })
    }

    override suspend fun get(path: MenuPath, id: String?, properties: List<String>?): Item? {
        val live = menu(path).live
        val row = lists.value[path].orEmpty().firstOrNull { id == null || it.id == id } ?: return null
        return if (live == null) row else Item(row.id, row.values + live(row, tick()))
    }

    override suspend fun count(path: MenuPath, filter: Filter?): Int {
        menu(path)
        return lists.value[path].orEmpty().count { filter?.matches(it) != false }
    }

    override suspend fun add(path: MenuPath, values: Map<String, String>): String = lock.withLock {
        writable(path)
        val id = ids(++created)
        change(path, "added") { it + Item(id, values) }
        id
    }

    override suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>) = lock.withLock {
        writable(path)
        val rows = lists.value[path].orEmpty()
        if (rows.none { id == null || it.id == id }) throw DeviceException(ErrorCategory.MissingItem, "no such item: $id")
        change(path, "changed") { all ->
            all.map { row ->
                if (id != null && row.id != id) return@map row
                val merged = row.values.toMutableMap()
                for ((name, value) in changes) if (value == null) merged.remove(name) else merged[name] = value
                Item(row.id, merged)
            }
        }
    }

    override suspend fun remove(path: MenuPath, ids: List<String>) = lock.withLock {
        writable(path)
        change(path, "removed") { all -> all.filterNot { it.id in ids } }
    }

    override suspend fun move(path: MenuPath, ids: List<String>, before: String?) = lock.withLock {
        if (!writable(path).ordered) throw DeviceException(ErrorCategory.Unsupported, "$path keeps no order")
        change(path, "moved") { all ->
            val moving = all.filter { it.id in ids }
            val rest = all.filterNot { it.id in ids }
            val at = if (before == null) rest.size else rest.indexOfFirst { it.id == before }.takeIf { it >= 0 } ?: throw DeviceException(ErrorCategory.MissingItem, "no such item: $before")
            rest.take(at) + moving + rest.drop(at)
        }
    }

    override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> {
        if (device.platform == Platform.RouterOs && path == MenuPath.Root && (command == "undo" || command == "redo")) return flow {
            lock.withLock {
                val undo = command == "undo"
                val at = if (undo) journal.undone else journal.undone - 1
                val change = journal.changes.getOrNull(at) ?: return@withLock
                journal = Journal(journal.changes, if (undo) at + 1 else at)
                publish(change.path, if (undo) change.before else change.after)
            }
        }
        menus[path.child(command)]?.command?.let { return it(arguments) }
        return when (command) {
            "reboot", "shutdown", "reset-configuration" -> flow { throw DeviceException(ErrorCategory.General, "this is a demo router: it restarts nothing and keeps nothing") }
            else -> emptyFlow()
        }
    }

    override suspend fun export(path: MenuPath): String = buildString {
        appendLine("# demo export of ${device.identity}, RouterOS ${device.version}")
        for ((menuPath, menu) in menus) {
            if (menu.kind == NodeKind.Command || !menu.writable || path.segments.size > menuPath.segments.size || menuPath.segments.take(path.segments.size) != path.segments) continue
            val skipped = shown[menuPath]?.first?.readonly.orEmpty()
            val rows = lists.value[menuPath].orEmpty().filter { it["dynamic"] != "true" }
            if (rows.isEmpty()) continue
            appendLine(menuPath.cli)
            for (row in rows) {
                val fields = row.values.filterKeys { it !in skipped && !it.startsWith(".") }.entries.joinToString(" ") { (name, value) -> "$name=" + if (' ' in value || value.isEmpty()) "\"$value\"" else value }
                appendLine((if (menu.kind == NodeKind.Settings) "set " else "add ") + fields)
            }
        }
    }

    override fun counters(path: MenuPath, properties: List<String>, filter: Filter?): Flow<Map<String, Map<String, String>>> {
        val live = menus[path]?.live ?: return emptyFlow()
        return flow {
            while (true) {
                val tick = tick()
                val rows = lists.value[path].orEmpty().filter { filter?.matches(it) != false }
                emit(rows.associate { row -> row.id to (row.values + live(row, tick)).filterKeys { it in properties } })
                delay(1000)
            }
        }
    }

    // the seconds since the session began, one count for every read: a counter grows alike in a table, a form and a chart
    private fun tick() = born.elapsedNow().inWholeSeconds.toInt()

    override fun close() {}

    private fun menu(path: MenuPath): DemoMenu = menus[path] ?: throw DeviceException(ErrorCategory.MissingItem, "no such menu: $path")

    private fun writable(path: MenuPath): DemoMenu = menu(path).also {
        if (!it.writable) throw DeviceException(ErrorCategory.PermissionDenied, "$path of a demo router is read only")
    }

    private fun change(path: MenuPath, action: String, edit: (List<Item>) -> List<Item>) {
        val before = lists.value[path].orEmpty()
        val after = edit(before)
        if (before == after) return
        if (device.platform == Platform.RouterOs) {
            val record = Item(ids(++serial), mapOf(
                "time" to Clock.System.now().toString(), "action" to "${path.cli} $action", "by" to "demo", "policy" to "write",
            ))
            val change = Change(path, before, after, record)
            journal = Journal(listOf(change) + journal.changes.drop(journal.undone).take(99))
        }
        publish(path, after)
    }

    private fun publish(path: MenuPath, rows: List<Item>) {
        val next = lists.value.toMutableMap()
        next[path] = rows
        if (device.platform == Platform.RouterOs) {
            val records = journal.changes.mapIndexed { index, change ->
                val undone = index < journal.undone
                change.record.copy(values = change.record.values + mapOf("undoable" to (!undone).toString(), "redoable" to undone.toString()))
            }
            next[history] = records + menus[history]?.rows.orEmpty().take(100 - records.size)
        }
        lists.value = next
        if (held.value) edits.value++
    }

    // the buttons of a RouterOS or Linux pack are shown; a command the demo does not define does nothing
    private fun actions(path: MenuPath): List<String> = when {
        device.platform == Platform.Ssh && path == ConnectionPage.path -> emptyList()
        device.platform == Platform.RouterOs || device.platform == Platform.Ssh -> shown[path]?.first?.actions.orEmpty().map { it.command }
        else -> emptyList()
    }

    private fun own(menu: DemoMenu): List<String> = when (menu.kind) {
        NodeKind.List -> listOf("print") + if (menu.writable) listOf("add", "set", "remove") + listOfNotNull("move".takeIf { menu.ordered }) else emptyList()
        NodeKind.Settings -> if (menu.writable) listOf("print", "set") else listOf("print")
        else -> emptyList()
    }

    private fun arguments(path: MenuPath, menu: DemoMenu): List<Argument> {
        val (info, pack) = shown[path] ?: (null to null)
        val form = info?.form?.let { pack?.forms?.get(it) }?.tabs?.flatMap { it.fields }.orEmpty()
        // the columns of a command are what it answers, not what it is asked
        val columns = if (menu.kind == NodeKind.Command) emptyList() else info?.columns.orEmpty()
        val names = (menu.fields.map { it.name } + columns + form + menu.rows.flatMap { it.values.keys })
            .filter { it != "-" && it != ".id" }.distinct()
        // the fields RouterOS describes in tik4net, as a session over the API gets them
        val known = if (device.platform == Platform.RouterOs) knownArguments(path) else emptyMap()
        // what a pack writes in units is a counter or a measure
        val fixed = info?.run { readonly + bytes + bits + kibi + groups }.orEmpty().toSet() + reported + listOfNotNull("version".takeIf { device.platform == Platform.Ssh })
        return names.map { name ->
            menu.fields.firstOrNull { it.name == name }
                ?: known[name]?.let { if (menu.writable && name !in fixed) it else it.copy(readOnly = true) }
                ?: Argument(name, kindOf(name, menu.rows), readOnly = !menu.writable || name in fixed)
        }
    }

    private fun kindOf(name: String, rows: List<Item>): ValueType {
        val values = rows.mapNotNull { it[name] }
        return if (name == "disabled" || values.isNotEmpty() && values.all { it in yesNo }) ValueType.YesNo else ValueType.Text()
    }

    private inner class Hold : SafeMode {
        override val active: Flow<Boolean> = held.asStateFlow()
        override val actions: Flow<Int> = edits.asStateFlow()

        override suspend fun enter(): Boolean = lock.withLock {
            if (!held.value) {
                saved = lists.value
                savedJournal = journal
                edits.value = 0
                held.value = true
            }
            true
        }

        override suspend fun commit() = lock.withLock { finish() }

        override suspend fun rollback() = lock.withLock {
            if (held.value) {
                lists.value = saved
                journal = savedJournal
            }
            finish()
        }

        private fun finish() {
            saved = emptyMap()
            savedJournal = Journal()
            held.value = false
            edits.value = 0
        }
    }
}
