package com.vasmarfas.networkhelm.uidefs

import com.vasmarfas.networkhelm.model.ABOUT
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.packs.CHANGELOG_FIELD
import com.vasmarfas.networkhelm.packs.GROUP_LINE
import com.vasmarfas.networkhelm.packs.MIRROR_AGE
import com.vasmarfas.networkhelm.packs.MIRROR_SINCE
import com.vasmarfas.networkhelm.packs.MIRROR_STAMP
import com.vasmarfas.networkhelm.packs.MIRROR_TIME
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.NATIVE_PATHS
import com.vasmarfas.networkhelm.packs.PRESENCE
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackAction
import com.vasmarfas.networkhelm.packs.PackCondition
import com.vasmarfas.networkhelm.packs.PackFill
import com.vasmarfas.networkhelm.packs.PackFlag
import com.vasmarfas.networkhelm.packs.PackForm
import com.vasmarfas.networkhelm.packs.PackFormTab
import com.vasmarfas.networkhelm.packs.PackGraph
import com.vasmarfas.networkhelm.packs.PackLink
import com.vasmarfas.networkhelm.packs.PackLookup
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.packs.PackNativeField
import com.vasmarfas.networkhelm.packs.PackOpen
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.PackRate
import com.vasmarfas.networkhelm.packs.PackTab
import com.vasmarfas.networkhelm.packs.PackWindow
import com.vasmarfas.networkhelm.routeros.schema.label
import com.vasmarfas.networkhelm.session.RouterFacts
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.stage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val packList = ListSerializer(Pack.serializer())
private val mirrorMap = MapSerializer(String.serializer(), PackNative.serializer())
private val keptJson = Json { ignoreUnknownKeys = true }

fun encodeUiPacks(packs: List<Pack>): String = keptJson.encodeToString(packList, packs)

fun decodeUiPacks(text: String): List<Pack>? = try {
    keptJson.decodeFromString(packList, text)
} catch (e: SerializationException) {
    null
}

fun encodeUiMirrors(mirrors: Map<String, PackNative>): String = keptJson.encodeToString(mirrorMap, mirrors)

fun decodeUiMirrors(text: String): Map<String, PackNative>? = try {
    keptJson.decodeFromString(mirrorMap, text)
} catch (e: SerializationException) {
    null
}

class UiMembers(val menus: List<String>, val commands: List<String>)

interface UiSchema {
    suspend fun members(path: MenuPath): UiMembers?

    suspend fun properties(path: MenuPath): List<String>
}

fun uiKnownPaths(menu: List<MenuEntry>, packs: Collection<Pack>): Map<String, String> = buildMap {
    fun walk(entries: List<MenuEntry>, group: String?) {
        for (entry in entries) {
            val path = entry.path
            if (path != null) { val _ = getOrPut(squeezed(group.orEmpty()) + "/" + squeezed(entry.title)) { path } }
            walk(entry.items, entry.title)
        }
    }
    walk(menu, null)
    for (pack in packs) {
        val tab = pack.window.tabs.firstOrNull() ?: continue
        val _ = getOrPut(squeezed(pack.menu.dropLast(1).joinToString("")) + "/" + squeezed(pack.menu.last())) { tab.path }
    }
}

// the hidden field a window of one type of a generic table reads the type of its rows from. A route has a type of its own besides, .type
const val TYPE_FIELD = ".row-type"

private object NoConsole : UiSchema {
    override suspend fun members(path: MenuPath): UiMembers? = null

    override suspend fun properties(path: MenuPath): List<String> = emptyList()
}

// every window of the descriptions as WinBox shows it, read and written over the WinBox port, none mapped onto a menu of the console, the windows of
// queries and actions among them: a button of a window opens one by the name of its entry, as Torch of an interface
suspend fun uiWindowPacks(entries: List<UiNode>, facts: RouterFacts?): List<Pack> {
    val windows = inherited(entries).map { entry -> UiNode(entry.kind, entry.attrs, entry.children.map { it.answered(facts) }) }
    val buttons = buildSet<String> {
        for (entry in windows) {
            if (entry.flag("nonpublic") || !entry.shown(facts)) continue
            for (window in entry.children) {
                if (!window.usable() || window.flag("hide") || !window.shown(facts)) continue
                for (button in window.children) {
                    if (button.kind != "contextmenu" || !button.flag("globalbutton") || button.flag("hide") || button.flag("nonpublic")) continue
                    button.text("open")?.let(::add)
                }
            }
        }
    }
    val linked = entries.filter { it.name in buttons }.groupBy { it.name }.values.mapNotNullTo(HashSet()) { same ->
        same.singleOrNull()?.takeIf { it.flag("nonpublic") && it.children.any(UiNode::usable) }?.name
    }
    val queries = uiQueries(entries, facts, linked)
    return uiPacks(windows, NoConsole, emptyMap(), natively = true, facts = facts, own = true, tools = queries, linked = linked) + queries
}

// own: every window is the router's, so windows that share a table of the object model, as Interfaces and Interface Queues, are told apart by entry and title;
// tools: the windows of queries and actions that a button or the menu of a row may open, by the name of their entry
suspend fun uiPacks(
    entries: List<UiNode>,
    schema: UiSchema,
    known: Map<String, String>,
    natively: Boolean = false,
    facts: RouterFacts? = null,
    bundled: Collection<Pack> = emptyList(),
    own: Boolean = false,
    tools: List<Pack> = emptyList(),
    linked: Set<String> = emptySet(),
): List<Pack> = coroutineScope {
    val resolver = UiResolver(schema, known, bundled)
    val limit = Semaphore(6)
    val handled = if (!natively) emptyMap() else {
        val windows = entries.flatMap { it.children }
        handlers(windows.filter { it.kind == "map" } + windows.filter { own && it.kind == "item" })
    }
    var done = 0
    val counted = Mutex()
    val made = entries.map { entry ->
        async {
            limit.withPermit {
                try {
                    uiPack(entry, resolver, schema, handled, facts, own, entry.name in linked)
                } catch (e: DeviceException) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }.also { counted.withLock { stage(Stage.Building(++done, entries.size)) } }
        }
    }.awaitAll().filterNotNull()
    val windows = tools.filter { !it.hidden }.associate { it.menu.last() to it.window.tabs.first().path } + made.associate { it.name to it.pack.window.tabs.first().path }
    val packs = made.map { it.pack } + bundled + tools
    val byEntry = tools.filter { it.hidden }.groupBy { it.menu.dropLast(1) }
    val hidden = buildMap<List<String>, String> {
        for (one in made) {
            val name = squeezed(one.name)
            for ((title, path) in one.hidden) put(listOf(name, squeezed(title)), path)
            if (one.name == one.pack.menu.last()) continue
            for (tool in byEntry[one.pack.menu].orEmpty()) {
                val tab = tool.window.tabs.firstOrNull() ?: continue
                put(listOf(name, squeezed(tab.title)), tab.path)
            }
        }
    }
    val targets = UiTargets(entries, packs, hidden)
    opening(made.map { it.linked(windows, targets, byEntry[it.pack.menu].orEmpty()) })
}

// a row of a generic table opens the window of its type, which may stand in another entry, as Bridge the rows of Interface
private fun opening(packs: List<Pack>): List<Pack> {
    val types = HashMap<List<Long>, MutableMap<String, String>>()
    for (pack in packs) for ((path, shown) in pack.paths) {
        val type = shown.where[TYPE_FIELD]?.singleOrNull() ?: continue
        types.getOrPut(shown.native?.handler ?: continue) { LinkedHashMap() }[type] = path
    }
    fun PackPath.open(): PackOpen? {
        val kinds = where[TYPE_FIELD]
        if (kinds?.size == 1 || native?.fields?.none { it.name == TYPE_FIELD } != false) return null
        return types[native.handler]?.filterKeys { kinds == null || it in kinds }?.takeIf { it.isNotEmpty() }?.let { PackOpen(TYPE_FIELD, it) }
    }
    return packs.map { pack -> if (pack.paths.values.all { it.open() == null }) pack else pack.changed(pack.paths.mapValues { (_, shown) -> shown.open()?.let { shown.copy(open = it) } ?: shown }) }
}

// a button that opens the window of an entry by the name of that entry, which is known when the packs of all entries are made
private class Pending(
    val label: String,
    val entry: String,
    val beside: String?,
    val below: String?,
    val depends: List<Map<String, String>>,
    val row: Int = 0,
    val at: Int = 0,
    val tab: String? = null,
    val fallback: String? = null,
    val source: UiNode? = null,
)

// hidden: the windows of the entry that only buttons open, as Interface Lists of Interfaces, by their titles
private class Made(val name: String, val pack: Pack, val opens: Map<String, List<Pending>>, val menus: Map<String, List<UiMenu>> = emptyMap(), val hidden: Map<String, String> = emptyMap()) {
    // tools: the queries, actions and commands of the router. Those of this entry on the handler of a window, as Upload Backup of Cloud Backup, stand
    // in that window, where WinBox puts them in its panel. Those the menu of a row or a button opens stay there
    fun linked(windows: Map<String, String>, targets: UiTargets, own: List<Pack>): Pack {
        val menu = menus.mapValues { (_, items) -> targets.links(items) }
        if (opens.isEmpty() && menu.values.all { it.isEmpty() } && own.isEmpty()) return pack
        val paths = pack.paths.mapValues { (path, shown) ->
            val items = menu[path].orEmpty()
            val native = shown.native
            // a button that is an item of the menu of the row, filled from the row, as Password... of Users, stays out of the panel
            val links = opens[path].orEmpty().filter { link -> items.none { (it.global || it.fill.isNotEmpty()) && it.title == link.label } }
                .mapNotNull { link ->
                    val resolved = link.tab?.let { targets.tab(link.entry, it) }
                    (resolved ?: link.fallback ?: windows[link.entry]?.takeIf { link.tab == null })
                        ?.takeIf { target -> target != path && shown.links.none { it.path == target } }
                        ?.let { target ->
                            val tool = own.firstNotNullOfOrNull { it.paths[target]?.native }
                            val row = native != null && !native.single && tool?.handler == native.handler && tool.query?.required?.contains("id") == true
                            val vector = tool?.query?.selectedRows == true
                            val merge = link.source?.flag("mergeobjs") == true
                            if (merge && !vector || vector && (!row || link.source == null || link.source.text("on") != null && link.depends.isEmpty())) return@mapNotNull null
                            val fill = if (row) listOf(PackFill("id", ".id")) else emptyList()
                            PackLink(link.label, target, beside = link.beside, below = link.below, depends = link.depends, row = link.row, at = link.at, fill = fill, mergeRows = merge)
                        }
                }.distinctBy { it.path }
            val opened = (shown.menu + shown.links + items + links).mapTo(HashSet()) { it.path }
            // a command of a row, with the field id, is an item of the menu of the row that fills that field. The others work on the whole table, and
            // a window of settings shows them all in its panel
            val actions = if (native == null) emptyList() else own.mapNotNull { tool ->
                val target = tool.window.tabs.first().path
                val spec = tool.paths[target]?.native?.takeIf { target !in opened && it.handler == native.handler } ?: return@mapNotNull null
                if (spec.query?.selectedRows == true) return@mapNotNull null
                val row = !native.single && spec.query?.request?.any { it.name == "id" } == true
                PackLink(tool.window.title, target, global = !row, fill = if (row) listOf(PackFill("id", ".id")) else emptyList())
            }
            val panel = if (native?.single == true) actions else emptyList()
            val table = if (native?.single == true) emptyList() else actions
            if (links.isEmpty() && items.isEmpty() && actions.isEmpty()) shown else shown.copy(links = shown.links + links + panel, menu = shown.menu + items + table)
        }
        return Pack(pack.schema, pack.platform, pack.menu, pack.window, paths, pack.forms, pack.labels, pack.since, pack.until, pack.native, pack.prio, pack.hidden)
    }
}

private val toolKinds = setOf("doit", "query", "action")

private val everyElement = setOf("disabled", "dynamic", "invalid", "inactive", "comment")

private const val NATIVE_COLUMNS = 8

internal fun UiNode.usable() = (kind == "map" || kind == "item") && !flag("nonpublic") && text("inherit") == null && text("generic") == null && attrs["typeon"] == null

private fun UiNode.objectKey(): String? = (attrs["path"] as? JgList)?.items?.joinToString(",") { (it as? JgNumber)?.value?.toLong().toString() }

private fun command(title: String, commands: List<String>) =
    matchTitle(title, commands, loose = true) ?: title.removeSuffix(" Tool").takeIf { it != title }?.let { matchTitle(it, commands, loose = true) }

private suspend fun uiPack(entry: UiNode, resolver: UiResolver, schema: UiSchema, handled: UiReferences, facts: RouterFacts?, own: Boolean, linked: Boolean): Made? {
    // an entry that another window owns is no entry of the menu, but the window that window's button opens
    val owned = entry.attrs["owner"] != null || linked && entry.flag("nonpublic")
    if (entry.flag("nonpublic") && !owned) return null
    val title = entry.text("dname") ?: entry.label ?: return null
    val group = entry.text("group") ?: entry.text("section")
    if (entry.children.none { it.usable() }) return null
    val base = if (own || owned) null else resolver.entry(group, entry.name ?: title, title)
    // an entry without a menu of its own is read from the object model, and only where the router does not hide it behind a condition
    if (base == null && (handled.isEmpty() || !entry.shown(facts))) return null
    val settled = if (base == null) entry.children.mapNotNull { it.settled(facts) } else entry.children
    val children = if (own) settled else settled.map { it.answered(facts) }
    val windows = children.filter { it.usable() }
    if (windows.isEmpty()) return null
    val first = children.firstOrNull { it.kind == "map" || it.kind == "item" }
    // the windows of a selector are the modes of one window, chosen from a list beside its title
    val selector = entry.flag("selector")
    val tabs = mutableListOf<PackTab>()
    val paths = LinkedHashMap<String, PackPath>()
    val forms = LinkedHashMap<String, PackForm>()
    val opens = LinkedHashMap<String, List<Pending>>()
    val buttons = LinkedHashMap<String, MutableList<PackLink>>()
    val menus = LinkedHashMap<String, List<UiMenu>>()
    var firstKind: String? = null
    val keys = LinkedHashMap<UiNode, String>()
    val hidden = LinkedHashMap<String, String>()
    val places = Places()
    for (window in windows) {
        val form = uiForm(window)
        val candidates = if (base == null) emptyList() else resolver.windows(base, window.label.orEmpty(), window === first)
        // a read-only table whose menu names few of its fields is another table than the menu's, so the router's own is read
        val standing = if (candidates.isNotEmpty() && window.kind == "map" && window.flag("ro") && candidates.none { path -> covered(form, path, schema) }) nativeWindow(window, form, handled) else null
        val found = when {
            standing != null -> standing
            candidates.isEmpty() -> nativeWindow(window, form, handled, places.takeIf { own }?.place(entry.name ?: title, window))?.takeUnless { base != null && resolver.around(base).any { path -> covered(form, path, schema, 2) } }
            candidates.first().toString() in paths -> null
            // a table whose columns the console cannot name, as Cloud Backup of Files, is read from the router's own window, as WinBox shows it
            else -> candidates.firstNotNullOfOrNull { path ->
                uiWindow(entry, window, form, path, schema, handled)?.takeIf { window.kind != "map" || form.columns.isEmpty() || it.path.columns.isNotEmpty() }?.let { path.toString() to it }
            } ?: nativeWindow(window, form, handled)
        }
        val (key, made) = found ?: continue
        if (key in paths) continue
        paths[key] = made.path
        keys[window] = key
        made.form?.let { forms[key] = it }
        val items = if (window.kind == "map") contextMenus(window) else emptyList()
        if (items.isNotEmpty()) menus[key] = items
        // buttons of an object-model or settings window resolve their target tab or entry once all packs are made
        val panel = if (made.path.native == null && window.kind != "item") emptyList() else form.buttons.map {
            Pending(it.label, it.entry, made.place(it.beside), made.place(it.below), made.depends(it.needs), it.row, it.at, it.tab, resolver.known(it.group, it.entry)?.toString(), it.source)
        }
        val later = form.links.map { Pending(it.label, it.entry, null, null, made.depends(it.needs), tab = it.tab) } + panel
        if (later.isNotEmpty()) opens[key] = later
        if (own && window.kind == "item") {
            for (table in window.children) {
                if (table.kind != "table" || table.flag("nonpublic") || table.flag("hide") || table.text("on") != null || !table.shown(facts)) continue
                val model = (table.attrs["model"] as? JgObject)?.let(::uiNode)?.settled(facts)?.answered(facts) ?: continue
                if (model.kind != "map" || !model.flag("ro") || model.flag("hide") || model.flag("nonpublic")) continue
                val label = model.label?.takeIf { it.isNotBlank() } ?: continue
                val (path, nested) = nativeWindow(model, uiForm(model), handled, places.place(entry.name ?: title, model)) ?: continue
                paths[path] = nested.path
                nested.form?.let { forms[path] = it }
                menus[path] = contextMenus(model)
                buttons.getOrPut(key) { mutableListOf() } += PackLink(label, path)
            }
        }
        if (window.flag("hide")) hidden[window.label.orEmpty()] = key
        if (window.flag("hide") || window.flag(TYPED_ONLY)) continue
        val name = window.label.orEmpty().ifEmpty { title }
        if (tabs.isEmpty() || selector || firstKind == "map" && window.kind == "map") {
            if (tabs.isEmpty()) firstKind = window.kind
            tabs += PackTab(name, key)
        } else {
            hidden[name] = key
            buttons.getOrPut(tabs.last().path) { mutableListOf() } += PackLink(name, key)
        }
    }
    if (tabs.isEmpty()) return null
    for ((key, links) in buttons) paths[key] = (paths[key] ?: PackPath()).let { it.copy(links = it.links + links) }
    val prio = (entry.attrs["prio"] as? JgNumber)?.value?.toInt()
    return Made(entry.name ?: title, Pack(menu = listOfNotNull(group, title), window = PackWindow(title, tabs, selector), paths = paths, forms = forms, prio = prio, hidden = owned), opens, menus, hidden)
}

// the part of the key of an own window after its table: the entry and the title, and a number for a title the entry has twice
private class Places {
    private val taken = HashMap<String, Int>()

    fun place(entry: String, window: UiNode): String {
        val base = (nameOf(entry) ?: "entry") + "/" + (nameOf(window.label.orEmpty()) ?: "window")
        val seen = (taken[base] ?: 0) + 1
        taken[base] = seen
        return if (seen == 1) base else "$base-$seen"
    }
}

// place names the field of the window that a node of the description became, and depends says what the rules of a node ask of the fields
private class UiWindow(val path: PackPath, val form: PackForm?, val place: (UiNode?) -> String? = { null }, val depends: (List<UiRule>) -> List<Map<String, String>> = { emptyList() })

internal fun formTabs(
    form: UiForm,
    graphs: (UiTab) -> List<PackGraph> = { emptyList() },
    names: (UiField, UiTab) -> List<String>,
): List<PackFormTab> = form.tabs.mapNotNull { tab ->
    val fields = mutableListOf<String>()
    val anchors = if (tab.notes.isEmpty()) null else linkedMapOf<Int, String>()
    for ((index, item) in tab.items.withIndex()) {
        for (name in if (item == null) listOf(GROUP_LINE) else names(item, tab)) {
            if (name == GROUP_LINE && (fields.isEmpty() || fields.last() == GROUP_LINE)) continue
            if (name != GROUP_LINE && name in fields) continue
            if (anchors != null && name != GROUP_LINE && index !in anchors) anchors[index] = name
            fields += name
        }
    }
    while (fields.lastOrNull() == GROUP_LINE) fields.removeAt(fields.lastIndex)
    val charts = if (tab.graphs.isEmpty()) emptyList() else graphs(tab)
    val notes = if (anchors == null) emptyMap() else tab.notes.entries.groupBy { note ->
        anchors.entries.firstOrNull { it.key >= note.key }?.value.orEmpty()
    }.mapValues { (_, entries) -> entries.flatMap { it.value } }
    if (fields.isEmpty() && charts.isEmpty() && notes.isEmpty()) null else PackFormTab(tab.title, fields, inline = tab.inline, graphs = charts, notes = notes)
}

private data class Fit(val every: List<String>, val names: List<String>, val titles: List<String>, val matched: Properties)

private suspend fun covered(form: UiForm, path: MenuPath, schema: UiSchema, shares: Int = 3) =
    fit(form, path, schema).let { it.matched.used.count { name -> name != "name" } * shares >= it.titles.size }

private suspend fun fit(form: UiForm, path: MenuPath, schema: UiSchema): Fit {
    val every = schema.properties(path)
    val names = every.filter { it !in everyElement }
    val titles = (form.tabs.flatMap { tab -> tab.items.filterNotNull() } + form.columns).map { it.label }.distinct()
    return Fit(every, names, titles, inGroups(form, titles, names, matchTitles(titles, names, abbreviated = true).mapKeys { titles[it.key] }))
}

private suspend fun uiWindow(entry: UiNode, window: UiNode, form: UiForm, path: MenuPath, schema: UiSchema, handled: UiReferences): UiWindow? {
    val (every, names, titles, matched) = fit(form, path, schema)
    val members = schema.members(path)
    if (titles.size >= 3 && matched.used.none { it != "name" }) return null
    val locked = window.flag("ro")
    // the lines of a log are read whole from the object model, so every field of its window is taken, those the console prints too
    val log = window.flag("logstyle")
    // the console of a mirrored window holds its status, so the line of its status bar stays out
    val shown = (form.tabs.flatMap { tab -> tab.items.filterNotNull().map { tab to it } } + form.columns.map { null to it } + form.extras.filter { it.label != STATUS_BAR }.map { null to it })
        .filter { (tab, field) -> log || (field.readonly || locked) && matched.of(field, tab) == null }
    // the text box without a title in a window of settings is the one the router fills itself, which the console does not print
    val box = window.kind == "item" && shown.any { (_, field) -> field.isBox() }
    val native = natives(window, shown, if (log) emptySet() else names.toSet() + matched.used, handled, holders = box)
    val properties = native?.let { Properties(matched.general + it.named, matched.byTab) } ?: matched
    fun property(field: UiField, tab: UiTab? = null) = properties.of(field, tab)
    val formTabs = formTabs(form) { item, tab -> native?.parts?.get(item.label) ?: listOfNotNull(property(item, tab)) }
    val fields = form.tabs.flatMap { tab -> tab.items.filterNotNull().map { tab to it } }
    val labels = fields.mapNotNull { (tab, field) -> property(field, tab)?.takeIf { label(it) != field.label && sharesWord(label(it), field.label) }?.let { it to field.label } }.toMap() +
        native?.named?.entries?.associate { (title, name) -> name to title }.orEmpty()
    val readonly = fields.filter { it.second.readonly || locked }.flatMap { (tab, field) -> native?.parts?.get(field.label) ?: listOfNotNull(property(field, tab)) }.distinct()
    val autoset = fields.filter { it.second.autoset }.flatMap { (tab, field) -> native?.parts?.get(field.label) ?: listOfNotNull(property(field, tab)) }.distinct()
    val radios = fields.filter { it.second.isRadio() }.flatMap { (tab, field) -> native?.parts?.get(field.label) ?: listOfNotNull(property(field, tab)) }.distinct()
    val commands = members?.commands.orEmpty()
    val tools = entry.children.filter { it.kind in toolKinds && !it.flag("hide") && !it.flag("nonpublic") && window.objectKey() != null && it.objectKey() == window.objectKey() }
    val rows = window.kind == "map"
    val actions = (tools.filter { it.kind == "doit" }.mapNotNull { tool -> command(tool.label.orEmpty(), commands)?.let { PackAction(tool.label.orEmpty(), it, selection = rows, confirm = tool.text("confirm") != null) } } +
        form.commands.mapNotNull { name -> command(name, commands)?.let { PackAction(name, it, selection = rows) } }).distinctBy { it.command }
    val links = tools.filter { it.kind != "doit" }.mapNotNull { tool -> command(tool.label.orEmpty(), commands)?.let { PackLink(tool.label.orEmpty(), path.child(it).toString()) } }
    val flags = form.flags.mapNotNull { flag ->
        val property = if (flag.letter == "X" || flag.letter == "D") flag.name else every.firstOrNull { squeezed(it) == squeezed(flag.name) }
        property?.let { PackFlag(it, flag.letter) }
    }.takeIf { found -> found.any { it.property != "disabled" && it.property != "dynamic" } }.orEmpty()
    val key = path.toString()
    return UiWindow(
        PackPath(
            ordered = window.flag("ordered"),
            columns = form.columns.flatMap { native?.parts?.get(it.label) ?: listOfNotNull(property(it)) }.distinct(),
            readonly = readonly,
            form = key.takeIf { formTabs.isNotEmpty() },
            actions = actions,
            links = links,
            labels = labels,
            flags = flags,
            bits = native?.of(bitRates).orEmpty(),
            bytes = native?.of(byteSizes).orEmpty(),
            kibi = native?.of(kibiSizes).orEmpty(),
            groups = native?.of(groupedNumbers).orEmpty(),
            refresh = window.number("autorefresh"),
            native = native?.spec,
            mirror = if (rows || window.holder()) mirrorOf(window, form, properties, every, handled) else null,
            autoset = autoset,
            radios = radios,
        ),
        formTabs.takeIf { it.isNotEmpty() }?.let { PackForm(tabs = it) },
    )
}

// the windows of the kinds of interfaces inherit the fields of the generic window of the table of all of them, and the descriptions make no
// window of either; their menus of the console are read from that table, each from the rows of its own kind
suspend fun uiInheritedMirrors(entries: List<UiNode>, schema: UiSchema, known: Map<String, String>, bundled: Collection<Pack> = emptyList()): Map<String, PackNative> {
    val generics = entries.flatMap { it.children }.filter { it.kind == "map" && it.handler() != null }.mapNotNull { node -> node.text("generic")?.let { it to node } }.toMap()
    if (generics.isEmpty()) return emptyMap()
    val handled = handlers(entries.flatMap { entry -> entry.children.filter { it.kind == "map" } })
    val resolver = UiResolver(schema, known, bundled)
    val found = LinkedHashMap<String, PackNative>()
    for (entry in entries) {
        val title = entry.text("dname") ?: entry.label ?: continue
        // the generic window of All Routes stands first and hidden, so the window of IPv4 routes is the one of the menu of the entry
        val first = entry.children.firstOrNull { (it.kind == "map" || it.kind == "item") && !it.flag("nonpublic") }
        for (window in entry.children) {
            if (window.kind != "map" || window.flag("nonpublic")) continue
            val generic = window.text("inherit")?.let(generics::get) ?: window.takeIf { it.text("generic") != null } ?: continue
            val base = resolver.entry(entry.text("group") ?: entry.text("section"), entry.name ?: title, title) ?: continue
            // the kind of a tunnel is named without the word, EoIP Tunnel by the menu eoip
            val label = window.label.orEmpty()
            val path = (resolver.windows(base, label, window === first || window === generic).firstOrNull() ?: resolver.windows(base, label.removeSuffix(" Tunnel"), false).firstOrNull())?.toString() ?: continue
            if (path in found) continue
            val merged = inherited(generic, window)
            val form = uiForm(merged)
            val (every, _, _, matched) = fit(form, MenuPath.parse(path), schema)
            // a window the menu names few of its own fields is the table of another menu, unless it is the window of the menu of its entry, as
            // IPv4 Routes with the attributes of BGP, OSPF and LDP the console does not print
            val own = window.children.toSet()
            val placed = form.tabs.flatMap { tab -> tab.items.filterNotNull().filter { it.node in own }.map { tab to it } }
            if (window === generic && !covered(form, MenuPath.parse(path), schema) || window !== first && placed.count { (tab, field) -> matched.of(field, tab) in every } * 2 < placed.size) continue
            val spec = mirrorOf(merged, form, matched, every, handled) ?: continue
            val kind = window.number("typevalue")
            val typeKey = generic.children.firstOrNull { it.name == generic.text("typeon") }?.text("id")?.drop(1)?.toIntOrNull(16)
            found[path] = when {
                kind == null -> spec
                typeKey == null -> continue
                else -> {
                    val type = spec.fields.firstOrNull { it.key == typeKey } ?: PackNativeField(KIND_FIELD, typeKey, "number", letter = "u")
                    spec.copy(fields = if (type in spec.fields) spec.fields else spec.fields + type, only = mapOf(type.name to kind.toString()))
                }
            }
        }
    }
    return found
}

// the window of a kind takes the fields of the generic window, its own fields of the same id in their place; the kind of a row, which the
// generic window shows by its name, is the number the table holds under typeon
private fun inherited(generic: UiNode, window: UiNode): UiNode {
    val typeon = generic.text("typeon")
    val kind = generic.children.firstOrNull { it.name == typeon && it.text("id") != null }
    fun shown(node: UiNode) = if (node.kind == "objtype" && kind != null) UiNode(kind.kind, kind.attrs - "nonpublic" + ("name" to JgString(node.name ?: "Type")), kind.children) else node
    if (generic === window) return UiNode(window.kind, window.attrs, window.children.map(::shown))
    val own = window.children.mapNotNull { child -> child.text("id")?.let { it to child } }.toMap()
    val ids = generic.children.mapNotNullTo(HashSet()) { it.text("id") }
    val children = generic.children.map { child -> child.text("id")?.let(own::get) ?: shown(child) } + window.children.filter { it.text("id") == null || it.text("id") !in ids }
    return UiNode(window.kind, generic.attrs - "generic" - "typeon" + (window.attrs - "inherit"), children)
}

private const val KIND_FIELD = ".kind"

// the fields every element of the object model has, which a window does not list
internal val ELEMENT_FIELDS = listOf(
    PackNativeField("comment", 0xFE0009, "string", letter = "s"),
    PackNativeField("disabled", 0xFE000A, "bool", letter = "b"),
    PackNativeField("dynamic", 0xFE0007, "bool", letter = "b"),
    PackNativeField("invalid", 0xFE0008, "bool", letter = "b"),
)

// the lines a window with an about node shows above a row, as managed by CAPsMAN
private val ABOUT_FIELD = PackNativeField(ABOUT, 0xFE001C, "multistring", letter = "S")

// the groups of fields of a read of the object model: the base ones and the counters, with those the refresh of a window asks for
private const val READ_BASE = 0x10000005L
private const val READ_COUNTERS = 0x2L

private val SECOND_POSTFIXES = setOf("s", " s", "sec", " sec")

// a table of the console in the shape of its window: each field the console prints and the description places, with its key, under the name of the console;
// a column or a flag the window cannot read leaves the table to the console, a field of the form it cannot read leaves the window of a row to it
private fun mirrorOf(window: UiNode, form: UiForm, properties: Properties, every: List<String>, handled: UiReferences): PackNative? {
    if (handled.isEmpty()) return null
    val handler = window.handler() ?: return null
    val fields = LinkedHashMap<String, PackNativeField>()
    val unread = HashSet<String>()
    val columns = form.columns.mapNotNullTo(HashSet()) { properties.of(it, null) }
    val placed = form.tabs.flatMap { tab -> tab.items.filterNotNull().map { tab to it } } + (form.columns + form.extras).map { null to it }
    for ((tab, whole) in placed) {
        // a tuple the console prints as one property stays one field the window does not read; one it prints a property for each part of,
        // as orig-bytes and repl-bytes of Orig./Repl. Bytes, is read a part at a time
        val split = whole.parts()?.takeIf { properties.of(whole, tab) !in every }
        for (field in split ?: listOf(whole)) {
            // the console splits an address with its port in two, and names the address part so
            val name = properties.of(field, tab)?.takeIf { it in every }
                ?: nameOf(field.label)?.let { if (split != null) it else "$it-address".takeIf { field.node.kind == "addr" } }?.takeIf { it in every }
                ?: continue
            if (name in fields) continue
            val native = nativeField(field, name, handled) ?: secretField(field, name) ?: sinceField(field, name)
            if (native == null) unread += name else fields[name] = consoleField(native, field.node.text("postfix"))
        }
    }
    // the fields of the panes of a deck stand for one value of the field that chooses the pane, as To Addresses for the actions of NAT;
    // the console names them by their titles, and one it names otherwise leaves the window of a row to the console
    for (node in window.panes()) {
        val label = node.label ?: continue
        val name = nameOf(label)?.takeIf { it in every }
        if (name == null) {
            unread += label
            continue
        }
        if (name in fields) continue
        val field = UiField(label, node.kind.orEmpty(), node.flag("ro"), null, node)
        val native = nativeField(field, name, handled) ?: secretField(field, name) ?: sinceField(field, name)
        if (native == null) unread += name else fields[name] = consoleField(native, node.text("postfix"))
    }
    for (flag in form.flags) {
        val node = flag.node ?: continue
        val name = (if (flag.letter == "X" || flag.letter == "D") flag.name else every.firstOrNull { squeezed(it) == squeezed(flag.name) }) ?: continue
        if (name in fields) continue
        // Disabled and Dynamic are flags of every element, which the window names without an id of its own
        val native = nativeField(UiField(flag.name, "flag", true, null, node), name, handled)?.let { consoleField(it) } ?: ELEMENT_FIELDS.firstOrNull { it.name == name }
        if (native == null) unread += name else fields[name] = native
    }
    for (field in ELEMENT_FIELDS) if (field.name in every && field.name !in fields) fields[field.name] = field
    unread -= fields.keys
    // a window of settings is its form, which has to be whole
    val single = window.kind == "item"
    if (fields.isEmpty() || unread.any { it in columns } || single && unread.isNotEmpty()) return null
    if (!single && window.children.any { it.kind == "about" }) fields[ABOUT] = ABOUT_FIELD
    val refreshed = window.number("refreshfilter") ?: 0L
    // the rows of an ordered table stand where the router keeps them, and the console has to print them in that order
    return PackNative(
        handler, fields.values.toList(), single = single, whole = true, partial = unread.isNotEmpty(), mask = READ_BASE or READ_COUNTERS or refreshed, move = window.flag("ordered"),
        most = window.number("maxobjs")?.toInt(),
    )
}

// the fields of the panes of the decks of a window, those of panes inside panes too
private fun UiNode.panes(): List<UiNode> = children.flatMap { child ->
    val panes = (child.attrs["panes"] as? JgList)?.items.orEmpty().flatMap { pane -> (pane as? JgObject)?.fields?.get("c")?.let(::uiNodes).orEmpty() }
    panes.filter { it.name != null && it.kind != "separator" } + UiNode(null, emptyMap(), panes).panes() + child.panes()
}

// a date the router keeps as the uptime it came at, in hundredths of a second
private fun sinceField(field: UiField, name: String): PackNativeField? {
    val node = field.node
    val id = node.text("id")?.takeIf { node.kind == "dateandtime" && node.flag("relative") } ?: return null
    return id.drop(1).toIntOrNull(16)?.let { PackNativeField(name, it, MIRROR_SINCE, scale = node.number("scale")?.toInt(), letter = id.take(1)) }
}

// a key or a password the console prints to a user who may see it; whether the window sends it too, the check of the mirror finds out
private fun secretField(field: UiField, name: String): PackNativeField? {
    val id = field.node.text("id")?.takeIf { field.node.kind == "secret" } ?: return null
    return id.drop(1).toIntOrNull(16)?.let { PackNativeField(name, it, "string", letter = id.take(1)) }
}

// the console prints a number without the unit WinBox puts after it, a number of seconds as a time, and a time and a date its own way
private fun consoleField(field: PackNativeField, postfix: String? = null): PackNativeField = PackNativeField(
    field.name,
    field.key,
    when (field.kind) {
        "interval", "clocktime" -> MIRROR_TIME
        "age" -> MIRROR_AGE
        "dateandtime" -> MIRROR_STAMP
        "unit", "bigunit" -> "number"
        // the offset of a time zone is printed as the signed number of its seconds
        "timezone" -> "integer"
        "number", "integer", "fixedpoint", "decimal", "bigdecimal" -> if (postfix in SECOND_POSTFIXES) MIRROR_TIME else field.kind
        else -> field.kind
    },
    field.names, field.scale, null, field.refers, field.letter, field.flag, field.pair, field.range, field.negation,
    field.members.map(::consoleField), field.parts.map(::consoleField), field.separator, offered = field.offered,
    optional = field.optional,
)

private class Natives(
    val spec: PackNative,
    val named: Map<String, String>,
    val parts: Map<String, List<String>>,
    val controllers: Map<UiNode, PackNativeField> = emptyMap(),
    // the fields greyed out while the values of other fields do not hold, by title
    val waits: Map<String, Map<String, String>> = emptyMap(),
    val editWhen: Map<String, List<Map<String, String>>> = emptyMap(),
) {
    fun of(kinds: Set<String>) = spec.fields.filter { it.kind in kinds }.map { it.name }
}

// a window of settings is read whole with the singleton command, unless the router names a command of its own or hides the window behind a condition
private fun UiNode.holder() = kind == "item" && attrs["getcmd"] == null && attrs["pred"] == null

private val monitors = setOf(listOf(20L, 51L), listOf(167L, 1L))

private fun UiField.isBox() = kind == "multilinestring" && label.isEmpty()

private fun UiField.isRadio() = kind == "enm" && node.flag("radio")

// own: the window is read over the WinBox port alone, a table that shows so many rows at most too, as Connections of Firewall; the console reads such a table for a window it mirrors
private fun natives(window: UiNode, fields: List<Pair<UiTab?, UiField>>, taken: Set<String>, handled: UiReferences, flags: List<UiFlag> = emptyList(), holders: Boolean = false, doits: List<UiDoit> = emptyList(), active: Boolean = false, own: Boolean = false, links: List<UiLink> = emptyList()): Natives? {
    if (handled.isEmpty()) return null
    val handler = window.handler() ?: return null
    val rows = window.kind == "map"
    val monitor = own && window.kind == "item" && window.flag("ro") && !window.flag("hide") && window.number("getcmd") == 4L && handler in monitors
    if (rows && !own && window.attrs["maxobjs"] != null) return null
    if (!rows && (!holders || !window.holder() && !monitor)) return null
    val used = taken.toMutableSet()
    val read = LinkedHashMap<String, PackNativeField>()
    val parts = LinkedHashMap<String, List<String>>()
    val editable = !window.flag("ro")
    // a tuple inside a group, behind an optional node or of parts without names is edited as one value: Rate of Dst. Limit, AS of a BGP instance and of a template
    val wholeTuples = if (!own) emptySet() else fields.flatMapTo(HashSet()) { (_, field) ->
        val node = field.node
        when {
            field.kind == "group" -> node.children.filter { it.kind == "tuple" }
            node.keyed() -> listOf(node).filter { it.children.any { child -> child.kind == "tuple" } }
            field.kind == "tuple" && editable && !field.readonly && !node.flag("separate") && node.children.all { it.label.isNullOrEmpty() } -> listOf(node)
            else -> emptyList()
        }
    }
    // a field no form shows has a name that starts with a dot, as the console's own .id does
    fun take(field: UiField, hidden: Boolean = false): String? {
        if (field.label in read) return null
        val title = if (field.isBox() && window.kind == "item") CHANGELOG_FIELD else field.label
        val name = nameOf(title)?.let { if (hidden) ".$it" else it }?.takeIf { it !in used } ?: return null
        val identity = window.kind == "map" && window.flag("nonaddable") && field.node.text("id")?.drop(1)?.toIntOrNull(16) == ELEMENT_ID
        val native = nativeField(field, name, handled, inside = field.node in wholeTuples, editable = editable && !field.readonly && !identity) ?: return null
        used += name
        read[field.label] = if (field.node.keyed() && native.flag == null) native.byKey() else native
        return name
    }
    for ((_, field) in fields) {
        if (field.node in wholeTuples && take(field) != null) continue
        val split = field.parts(own)
        if (split == null) {
            take(field)
        } else {
            val names = split.mapNotNull(::take)
            if (names.isNotEmpty()) parts[field.label] = names
        }
    }
    for (flag in flags) flag.node?.let { take(UiField(flag.name, "flag", true, null, it)) }
    // what every element of the object model has, where the window shows it: the switch and the comment of a row, its dynamic mark and the lines about it
    for (node in window.children) {
        val element = when (node.kind) {
            "enable" -> PackNativeField("disabled", 0xFE000A, "bool", letter = "b", writable = editable)
            "comment" -> PackNativeField("comment", 0xFE0009, "string", letter = "s", writable = editable)
            "dynamic", "invalid" -> ELEMENT_FIELDS.first { it.name == node.kind }
            "about" -> ABOUT_FIELD
            else -> null
        } ?: continue
        if (element.name in used) continue
        used += element.name
        read[if (element.name == "comment") "Comment" else element.name] = element
    }
    var controllers = emptyMap<UiNode, PackNativeField>()
    val waits = HashMap<String, Map<String, String>>()
    val editWhen = HashMap<String, List<Map<String, String>>>()
    if (taken.isEmpty()) {
        val byNode = fields.flatMap { (_, field) -> read[field.label]?.let { native -> field.node.layers().map { it to native } }.orEmpty() }.toMap().toMutableMap()
        for (flag in flags) flag.node?.let { node -> read[flag.name]?.let { byNode[node] = it } }
        for (node in window.children) if (node.kind == "dynamic" || node.kind == "invalid") read[node.kind]?.let { byNode[node] = it }
        // a condition may ask about a field that no form shows
        fun include(rules: List<UiRule>) {
            for (rule in rules) {
                if (rule.branches.isNotEmpty()) {
                    for (branch in rule.branches) include(branch)
                    continue
                }
                val node = rule.controller
                val label = node.label?.takeIf { node !in byNode } ?: continue
                take(UiField(label, node.kind.orEmpty(), true, null, node), hidden = true)
                read[label]?.let { byNode[node] = it }
            }
        }
        for ((_, field) in fields) include(field.needs)
        for (doit in doits) include(doit.needs)
        for (link in links) include(link.needs)
        // the parts of a tuple, as Major and Minor of CMIS Revision, stand under the rules of the tuple
        val needs = fields.flatMap { (_, field) -> listOf(field) + field.parts().orEmpty() }.filter { it.needs.isNotEmpty() }.associate { it.label to it.needs }
        for ((label, native) in read.entries.toList()) {
            val all = needs[label].orEmpty()
            if (native.writable && all.any { it.locks }) {
                val conditions = dependsOn(all.filter { it.locks }, byNode)
                if (conditions.isNotEmpty()) editWhen[native.name] = conditions
            }
            val rules = all.filterNot { it.locks }
            // one set of values greys the field, several are said only by hiding it
            val grayed = dependsOn(rules.filter { it.grays }, byNode)
            read[label] = native.dependingOn(dependsOn(if (grayed.size > 1) rules else rules.filter { !it.grays }, byNode))
            grayed.singleOrNull()?.let { waits[label] = it }
        }
        // the fields of a group, as Tos Value and Tos Mask of TOS, stand while the group is set, as WinBox shows them when the group is opened
        val labels = fields.associate { (_, field) -> field.node to field.label }
        for ((_, field) in fields) {
            if (field.kind != "group") continue
            val group = read[field.label]?.name ?: continue
            for (label in members(field, labels)) {
                val member = read[label] ?: continue
                read[label] = member.dependingOn(member.depends.ifEmpty { listOf(emptyMap()) }.map { it + (group to "true") })
            }
        }
        controllers = byNode
    }
    // the ACTIVE label of a window shows the flag 0xFE000A of its record, which is down for the active one
    if (active && read.isNotEmpty()) read["inactive"] = PackNativeField(".inactive", INACTIVE_KEY, "bool", letter = "b")
    val filter = LinkedHashMap<String, List<String>>()
    val condition = window.text("filteron")?.takeIf { own && rows }
    if (condition != null) {
        val rules = window.children.firstOrNull { it.kind == "cond" && it.name == condition }?.children?.takeIf { it.isNotEmpty() } ?: return null
        for (rule in rules) {
            val label = rule.text("on") ?: return null
            val node = window.children.firstOrNull { it.name == label && it.text("id") != null }
            if (node != null && label !in read) take(UiField(label, node.kind.orEmpty(), true, null, node), hidden = true)
            val controller = read[label] ?: return null
            val choices = answers(rule.attrs["pred"], controller, node?.attrs?.get("def")) ?: return null
            if (controller.name in filter || choices.isEmpty()) return null
            filter[controller.name] = choices
        }
    }
    return read.takeIf { it.isNotEmpty() }?.let { fields ->
        val spec = PackNative(
            handler,
            fields.values.toList(),
            single = !rows,
            edit = editable && fields.values.any { it.writable },
            add = rows && editable && !window.flag("nonaddable"),
            remove = rows && (editable && !window.flag("nonaddable") || window.flag("removable")),
            move = rows && editable && window.flag("ordered"),
            doits = doits.map { it.number }.distinct(),
            arrayCommands = doits.filter { it.arrayIds }.map { it.number }.distinct(),
            log = rows && window.flag("logstyle"),
            // the counters and the rates, as Bytes of a rule and the Traffic tab of an interface, come only in a read that asks for them, as WinBox does
            mask = READ_BASE or READ_COUNTERS or (window.number("refreshfilter") ?: 0L),
            most = window.number("maxobjs")?.toInt(),
            autostart = own && window.flag("autostart"),
            monitor = monitor,
            filter = filter,
        )
        Natives(spec, fields.mapValues { (_, field) -> field.name }, parts, controllers, waits, editWhen)
    }
}

// the flag, the negation and the value of an optional field are one field of the record, and a rule may ask about each of them
private fun UiNode.layers(): List<UiNode> = listOf(this) + if (kind == "opt" || kind == "not") children.flatMap { it.layers() } else emptyList()

// the titles of the fields a group holds
// a field of a group may share its title with another field, as Limit of Connection Limit with the group Limit, so it is known by its node
private fun members(group: UiField, labels: Map<UiNode, String>): List<String> =
    group.node.children.mapNotNull { labels[it] }

private const val SAME = '\u0001'

private const val ELEMENT_ID = 0xFE0001
private const val INACTIVE_KEY = 0xFE000A

private const val MAX_ALTERNATIVES = 16

// a field of a form stands in a place: its title, its id and the rules it stands under; places that share a title, as the modes of Quick Set share IP Address,
// are told apart by a number behind it; a column or a field of a group keeps the title of the place that has its id, or of the first place of its title
private fun UiForm.distinct(): UiForm {
    // a place without an id, as Rate of the Statistics of a rule beside the tuple Rate of its Limit, is its own node
    val places = HashMap<String, MutableMap<Pair<Any?, List<Pair<UiNode, JgValue?>>>, String>>()
    fun labelOf(field: UiField): String {
        val byPlace = places.getOrPut(field.label) { LinkedHashMap() }
        return byPlace.getOrPut((field.node.text("id") ?: field.node) to field.needs.map { it.controller to it.pred }) { if (byPlace.isEmpty()) field.label else "${field.label}$SAME${byPlace.size + 1}" }
    }
    fun renamed(field: UiField, label: String) = UiField(label, field.kind, field.readonly, field.width, field.node, field.needs, field.autoset)
    val stood = tabs.map { tab -> UiTab(tab.title, tab.items.map { item -> item?.let { renamed(it, labelOf(it)) } }, tab.inline, tab.graphs, tab.notes) }
    fun alias(field: UiField): UiField {
        val byPlace = places[field.label] ?: return renamed(field, labelOf(field))
        val id = field.node.text("id")
        return renamed(field, byPlace.entries.firstOrNull { it.key.first == (id ?: field.node) }?.value ?: byPlace.values.first())
    }
    // a field of a group is a field of its own, unless the form shows the same place
    fun own(field: UiField) = places[field.label]?.entries?.firstOrNull { it.key.first == (field.node.text("id") ?: field.node) }?.let { renamed(field, it.value) } ?: renamed(field, labelOf(field))
    return UiForm(stood, columns.map(::alias), flags, commands, links, extras.map(::own), doits, buttons, active)
}

// what the rules of a field ask, said in the texts the form shows: sets of values of other fields of which one must hold; a rule that cannot be said so asks nothing
internal fun dependsOn(needs: List<UiRule>, native: Map<UiNode, PackNativeField>): List<Map<String, String>> {
    var alternatives = listOf(emptyMap<String, String>())
    for (rule in needs) {
        if (rule.branches.isNotEmpty()) {
            val choices = rule.branches.flatMap { dependsOn(it, native).ifEmpty { return emptyList() } }
            if (alternatives.size * choices.size > MAX_ALTERNATIVES) return emptyList()
            alternatives = alternatives.flatMap { known -> choices.map { known + it } }
            continue
        }
        val controller = native[rule.controller] ?: continue
        // the flag of an optional field asks whether it is set at all, which a value asked of the same field already says; its negation
        // asks what the values the rule names say too
        val flagged = rule.controller.kind == "opt"
        val texts = when (rule.controller.kind) {
            "opt" -> presence(rule.pred) ?: continue
            "not" -> continue
            else -> answers(rule.pred, controller, rule.controller.attrs["def"]) ?: continue
        }
        if (texts.isEmpty()) continue
        // the values a rule names are one text, "a|b", which a form greys a field by as well as it hides one
        val wanted = if (texts.none { it.startsWith("!") || it.startsWith("&") }) listOf(texts.joinToString("|")) else texts
        alternatives = alternatives.flatMap { known -> if (flagged && controller.name in known) listOf(known) else wanted.map { known + (controller.name to it) } }
        if (alternatives.size > MAX_ALTERNATIVES) return emptyList()
    }
    return alternatives.takeIf { it.any { known -> known.isNotEmpty() } }.orEmpty()
}

// what a rule asks of the text of its field, as conditionHolds reads it: a list of values, "!a|b" none of them, "&mask=bits" the bits of a number, behind "!" other bits; a field the
// record does not hold has the default of its description, and the text "" stands for it in the list. A field behind a flag that is down is no value at all: the
// default is what it starts with when it is set, and the flag asks about it
internal fun answers(pred: JgValue?, controller: PackNativeField, default: JgValue?): List<String>? {
    val fields = (pred as? JgObject)?.fields ?: return null
    val absent = when {
        controller.flag != null -> null
        default is JgNumber -> textOf(default.value.toLong(), controller)
        else -> if (controller.kind == "enm") null else textOf(0, controller)
    }
    return when ((fields["type"] as? JgString)?.text) {
        "not" -> {
            val inner = answers(fields["pred"], controller, default)?.takeIf { values -> values.none { it.startsWith("!") || it.startsWith("&") && values.size > 1 } } ?: return null
            listOf("!" + inner.joinToString("|"))
        }
        "or" -> (fields["pred"] as? JgList)?.items?.map { answers(it, controller, default) ?: return null }?.flatten()
        "string" -> (fields["value"] as? JgString)?.text?.let { listOf(it) }
        "bitmap" -> {
            val mask = (fields["mask"] as? JgNumber)?.value?.toLong() ?: return null
            val bits = (fields["value"] as? JgNumber)?.value?.toLong() ?: return null
            val empty = absent?.toLongOrNull()?.let { it and mask == bits } == true
            listOf("&$mask=$bits" + if (empty) "|" else "")
        }
        "bool", "number" -> {
            val numbers = when (val value = fields["value"]) {
                is JgNumber -> listOf(value.value.toLong())
                is JgList -> value.items.map { (it as? JgNumber)?.value?.toLong() ?: return null }
                else -> return null
            }
            val texts = numbers.map { textOf(it, controller) ?: return null }
            texts + listOfNotNull("".takeIf { absent != null && absent in texts })
        }
        else -> null
    }
}

private fun textOf(number: Long, controller: PackNativeField): String? = when {
    controller.kind == "bool" || controller.kind == "flag" || controller.kind == "group" || controller.kind == PRESENCE -> (number != 0L).toString()
    controller.kind == "enm" -> controller.names[number]
    // a number with names reads as the name, tcp for the protocol 6
    controller.kind == "number" || controller.kind == "integer" -> controller.names[number] ?: number.toString()
    else -> null
}

// set: "!" holds for any value, and "" for a field the record does not hold
private fun presence(pred: JgValue?): List<String>? {
    val fields = (pred as? JgObject)?.fields?.takeIf { (it["type"] as? JgString)?.text == "bool" } ?: return null
    return listOf(if ((fields["value"] as? JgNumber)?.value?.toLong() == 0L) "" else "!")
}

private fun nativeWindow(window: UiNode, originalForm: UiForm, handled: UiReferences, place: String? = null): Pair<String, UiWindow>? {
    val form = originalForm.distinct()
    // a table without a title of its own is a list the dropdowns of other windows draw their names from, and no window of the menu. A hidden window
    // is one the buttons of other windows open, unless it saves with a command of its own, as Change Password of Users, which the client does not send
    if (window.flag("hide") && window.attrs["setcmd"] != null || window.label.isNullOrEmpty() || !window.flag("ro") && window.text("title") == null) return null
    val native = natives(window, (form.tabs.flatMap { tab -> tab.items.filterNotNull().map { tab to it } } + form.columns.map { null to it } + form.extras.map { null to it }), emptySet(), handled, form.flags, holders = true, doits = form.doits, active = form.active, own = true, links = form.links + form.buttons) ?: return null
    // the window of one type of a generic table, as Ethernet of Interfaces, shows the rows of that type, which the hidden field of the type tells
    val typeNode = window.text(TYPED_BY)?.let { on -> window.children.firstOrNull { it.name == on && it.text("id") != null } }
    // a new row goes out with the type of the window, which its form does not show
    val typed = (window.attrs["typevalue"] as? JgNumber)?.let { mapOf("def" to it) }.orEmpty()
    val type = typeNode?.let { node -> nativeField(UiField(node.name.orEmpty(), node.kind.orEmpty(), true, null, UiNode(node.kind, node.attrs + typed, node.children)), TYPE_FIELD, handled, editable = typed.isNotEmpty()) }
    val lookups = buildMap<String, PackLookup> {
        for (column in form.columns) {
            if (column.kind != "lookup" || column.label in native.named || native.spec.single) continue
            val node = column.node
            val handler = node.handler()?.takeIf { it != native.spec.handler && it in handled } ?: continue
            val source = native.named[node.text("src")] ?: continue
            if (native.spec.fields.none { it.name == source && it.kind == "macaddr" && !it.secret }) continue
            val name = nameOf(column.label) ?: continue
            if (name in native.named.values || values.any { it.name == name }) continue
            val key = node.text("dst")?.let(::nameOf) ?: continue
            val value = node.text("val")?.let(::nameOf) ?: continue
            put(column.label, PackLookup(name, handler, source, key, value))
        }
    }
    val spec = if (type == null && lookups.isEmpty()) native.spec else native.spec.copy(fields = native.spec.fields + listOfNotNull(type), lookups = lookups.values.toList())
    val typeValues = when (val told = window.attrs["typevalue"].takeIf { type != null }) {
        is JgList -> told.items
        else -> listOfNotNull(told)
    }.mapNotNull { (it as? JgNumber)?.value?.toLong()?.toString() }
    val flagged = form.flags.mapNotNull { flag -> native.named[flag.name]?.let { PackFlag(it, flag.letter) } }
    val shown = native.named.filterKeys { title -> form.flags.none { it.name == title } }.filterValues { !it.startsWith(".") }
    val columns = form.columns.flatMap { native.parts[it.label] ?: listOfNotNull(native.named[it.label] ?: lookups[it.label]?.name) }.distinct().ifEmpty { shown.values.take(NATIVE_COLUMNS) }
    val labels = (form.tabs.flatMap { tab -> tab.items.filterNotNull() } + form.extras).associate { it.node to it.label }
    val gauges = buildMap {
        for ((node, label) in labels) {
            if (node.text("type") != "X_valuebar") continue
            val maximum = node.text("maxid") ?: continue
            val name = native.named[label] ?: continue
            val limit = labels.entries.firstOrNull { it.key.text("id") == maximum }?.value ?: continue
            put(name, native.named[limit] ?: continue)
        }
    }
    val rates = ratesOf(form, native)
    val tabs = formTabs(form, { graphsOf(it, native, rates) }) { item, _ ->
        native.parts[item.label] ?: rates[item.label]?.let { listOf(it.first) } ?: (listOf(item.label) + if (item.kind == "group") members(item, labels) else emptyList()).mapNotNull(native.named::get)
    }
    val key = NATIVE_PATHS + "/" + native.spec.handler.joinToString("/") + (place?.let { "/$it" } ?: typeValues.singleOrNull()?.let { "/t$it" } ?: "")
    val titles = form.tabs.flatMap { tab -> tab.items.filterNotNull() }.associate { it.node to it.label }
    val place = { node: UiNode? -> node?.let { titles[it] }?.let { title -> native.parts[title]?.lastOrNull() ?: native.named[title] } }
    // a button that stands beside a field or under it is one of its place; the others of a command are one button
    val actions = form.doits.groupBy { Triple(it.number to it.global, place(it.beside), place(it.below)) }.map { (at, same) ->
        val alternatives = same.map { dependsOn(it.needs, native.controllers) }
        PackAction(
            same.first().title, at.first.first.toString(), selection = window.kind == "map" && !at.first.second, confirm = same.any { it.confirm }, argument = "id",
            arrayIds = same.first().arrayIds,
            depends = if (alternatives.any { it.isEmpty() }) emptyList() else alternatives.flatten(), tabs = same.map { it.tab }.filter { it.isNotEmpty() }.distinct(), beside = at.second, below = at.third, row = same.first().row, at = same.first().at,
        )
    }
    return key to
        UiWindow(
            PackPath(
                ordered = window.flag("ordered"),
                columns = columns,
                actions = actions,
                readonly = native.spec.fields.filter { !native.spec.edit || !it.writable }.map { it.name } + spec.lookups.map { it.name },
                form = key.takeIf { tabs.isNotEmpty() },
                labels = native.named.entries.associate { (title, name) -> name to title.substringBefore(SAME) } + rates.entries.associate { (title, rate) -> rate.first to title.substringBefore(SAME) } + lookups.entries.associate { (title, lookup) -> lookup.name to title },
                flags = flagged,
                bits = native.of(bitRates),
                bytes = native.of(byteSizes),
                kibi = native.of(kibiSizes),
                groups = native.of(groupedNumbers),
                gauges = gauges,
                refresh = window.number("autorefresh"),
                where = if (typeValues.isEmpty()) emptyMap() else mapOf(TYPE_FIELD to typeValues),
                native = spec,
                radios = form.tabs.flatMap { tab -> tab.items.filterNotNull() }.filter { it.isRadio() }.flatMap { native.parts[it.label] ?: listOfNotNull(native.named[it.label]) }.distinct(),
                rates = rates.values.associate { it },
            ),
            tabs.takeIf { it.isNotEmpty() }?.let { PackForm(title = titleOf(window, native), tabs = it, only = gates(native), editWhen = native.editWhen) },
            place,
        ) { needs -> dependsOn(needs, native.controllers) }
}

// WinBox titles the window of a row by the name of the window and the fields its description names the row by: Interface > ether1; a row without
// such fields has the name of the window alone
private fun titleOf(window: UiNode, native: Natives): String? {
    val name = window.name?.takeIf { it.isNotEmpty() } ?: return null
    val named = when (val value = window.attrs["nameval"]) {
        is JgString -> native.named[value.text]?.let { "{$it}" }
        is JgObject -> {
            val first = (value.fields["first"] as? JgString)?.text?.let(native.named::get)
            val second = (value.fields["second"] as? JgString)?.text?.let(native.named::get)
            val between = (value.fields["sep"] as? JgString)?.text.orEmpty()
            first?.let { "{$it}" + (second?.let { other -> "$between{$other}" }.orEmpty()) }
        }
        else -> null
    }
    return if (named == null) name else "$name > $named"
}

private val rateKinds = setOf("changerate", "bigchangerate", "bigbitchangerate")

// a rate is a field of the form the window works out of the counter its description names by title, by the title of the rate
private fun ratesOf(form: UiForm, native: Natives): Map<String, Pair<String, PackRate>> {
    val taken = native.named.values.toMutableSet()
    return form.tabs.flatMap { it.items.filterNotNull() }.filter { it.kind in rateKinds }.mapNotNull { item ->
        val of = item.node.text("value")?.let(native.named::get) ?: return@mapNotNull null
        val name = nameOf(item.label.substringBefore(SAME))?.let { if (it in taken) "$it-rate" else it }?.takeIf { taken.add(it) } ?: return@mapNotNull null
        item.label to (name to PackRate(of, bits = item.kind == "bigbitchangerate", postfix = item.node.text("postfix")))
    }.toMap()
}

// the curves of a graph name the fields they draw by title: a field, a rate, or a part of a pair, Tx of Tx/Rx Rate
private fun graphsOf(tab: UiTab, native: Natives, rates: Map<String, Pair<String, PackRate>>): List<PackGraph> {
    val pairs = tab.items.filterNotNull().filter { it.kind == "tuple" }.flatMap { item ->
        item.node.children.filter { it.text("id") != null }.zip(native.parts[item.label].orEmpty()).mapNotNull { (part, name) -> part.label?.let { it to name } }
    }.toMap()
    val bitFields = native.of(bitRates).toSet()
    return tab.graphs.mapNotNull { graph ->
        val curves = (graph.attrs["curves"] as? JgList)?.items.orEmpty().mapNotNull { curve ->
            val title = ((curve as? JgObject)?.fields?.get("value") as? JgString)?.text ?: return@mapNotNull null
            rates[title]?.first ?: native.named[title] ?: pairs[title]
        }
        val bits = curves.isNotEmpty() && curves.all { name -> name in bitFields || rates.values.any { it.first == name && it.second.bits } }
        curves.takeIf { it.isNotEmpty() }?.let { PackGraph(graph.name.orEmpty(), it, bits) }
    }
}

// a field greyed out by the values of others waits for them in the form, the way the conditions of a pack read: a list of values, any value for "!",
// and the other words of conditionHolds as they are
internal fun gateValues(wanted: String) = when {
    wanted == "!" -> listOf("*")
    wanted.startsWith("!") || wanted.startsWith("&") -> listOf(wanted)
    else -> wanted.split('|')
}

private fun gates(native: Natives): List<PackCondition> = native.waits.entries.groupBy({ it.value }, { it.key }).map { (where, titles) ->
    PackCondition(titles.flatMap { native.parts[it] ?: listOfNotNull(native.named[it]) }, where.mapValues { gateValues(it.value) })
}

private class Properties(val general: Map<String, String>, val byTab: Map<UiTab, Map<String, String>>) {
    fun of(field: UiField, tab: UiTab? = null): String? = byTab[tab]?.get(field.label) ?: general[field.label]

    val used get() = general.values + byTab.values.flatMap { it.values }
}

private fun inGroups(form: UiForm, titles: List<String>, names: List<String>, mapped: Map<String, String>): Properties {
    val general = mapped.toMutableMap()
    val byTab = HashMap<UiTab, Map<String, String>>()
    fun among(labels: List<String>, group: List<String>): Map<String, String> {
        val inner = group.filter { name -> group.count { it.substringAfter('.') == name.substringAfter('.') } == 1 }
        return matchTitles(labels, inner.map { it.substringAfter('.') }, pairLast = false, abbreviated = true).entries.associate { (at, rest) -> labels[at] to inner.first { it.substringAfter('.') == rest } }
    }
    val inside = names.filter { '.' in it }
    val taken = mapped.values.toMutableSet()
    for (tab in form.tabs) {
        val labels = tab.items.filterNotNull().map { it.label }.filter { it !in mapped }.distinct()
        val found = among(labels, inside.filter { squeezed(it.substringBefore('.')) == squeezed(tab.title) && it !in taken })
        if (found.isNotEmpty()) byTab[tab] = found
        taken += found.values
    }
    general += among(titles.filter { it !in general && byTab.values.none { found -> it in found } }, inside.filter { it !in taken })
    return Properties(general, byTab)
}

private class UiResolver(private val schema: UiSchema, private val known: Map<String, String>, bundled: Collection<Pack> = emptyList()) {
    private val bundledTabs = bundled.mapNotNullTo(HashSet()) { it.window.tabs.firstOrNull()?.path }
    private val linked = buildMap {
        for (pack in bundled) for ((path, window) in pack.paths) {
            for (link in window.links) if (link.path.startsWith("$path/")) put(path to squeezed(link.title), MenuPath.parse(link.path))
        }
    }
    private val cache = HashMap<MenuPath, UiMembers?>()
    private val lock = Mutex()

    private suspend fun members(path: MenuPath): UiMembers? {
        lock.withLock { if (path in cache) return cache[path] }
        val fresh = schema.members(path)
        lock.withLock { cache[path] = fresh }
        return fresh
    }

    private suspend fun menus(path: MenuPath) = members(path)?.let { it.menus + it.commands }.orEmpty()

    fun known(group: String?, title: String): MenuPath? = known[squeezed(group.orEmpty()) + "/" + squeezed(title)]?.let(MenuPath::parse)

    suspend fun entry(group: String?, name: String, title: String): MenuPath? {
        for (key in listOf(title, name)) known[squeezed(group.orEmpty()) + "/" + squeezed(key)]?.let { return MenuPath.parse(it).takeIf { path -> members(path) != null } }
        // an entry in a group of its own name, as Wireless of the wireless package, is the item of the top level when a bundled window shows it
        if (group != null && squeezed(group) == squeezed(title)) {
            known["/" + squeezed(title)]?.takeIf { it in bundledTabs }?.let { return MenuPath.parse(it).takeIf { path -> members(path) != null } }
        }
        val root = menus(MenuPath.Root)
        val directories = when {
            group == null -> listOf(MenuPath.Root, MenuPath.parse("interface"), MenuPath.parse("ppp"))
            else -> listOfNotNull(matchTitle(group, root)?.let { MenuPath(listOf(it)) })
        }
        for (directory in directories) {
            // an entry of the top level names a menu: set, add and print are commands of the directory, not its windows
            val names = if (group == null) members(directory)?.menus.orEmpty() else menus(directory)
            for (key in listOf(name, title)) matchTitle(key, names)?.let { return directory.child(it) }
        }
        val words = wordsOf(name)
        for (cut in 1 until words.size) {
            val first = matchTitle(words.take(cut).joinToString(" "), root) ?: continue
            val rest = words.drop(cut).joinToString(" ")
            val inside = MenuPath(listOf(first))
            return (matchTitle(rest, menus(inside))?.let { inside.child(it) } ?: inside.takeIf { squeezed(rest) == "settings" })?.takeIf { members(it) != null }
        }
        return null
    }

    suspend fun around(base: MenuPath): List<MenuPath> {
        val inside = members(base) ?: return emptyList()
        val parent = base.parent?.takeIf { it.segments.isNotEmpty() }
        val beside = parent?.let { up -> members(up)?.menus.orEmpty().filter { it != base.segments.last() }.map(up::child) }.orEmpty()
        return listOf(base) + inside.menus.map(base::child) + beside
    }

    suspend fun windows(base: MenuPath, title: String, first: Boolean): List<MenuPath> {
        val inside = members(base) ?: return emptyList()
        val own = "print" in inside.commands || "set" in inside.commands
        val parent = base.parent?.takeIf { it.segments.isNotEmpty() }
        val beside = parent?.let { members(it)?.menus }.orEmpty().filter { it != base.segments.last() }
        return listOfNotNull(
            base.takeIf { first && own },
            linked[base.toString() to squeezed(title)],
            matchTitle(title, inside.menus)?.let(base::child),
            parent?.let { up -> matchTitle(title, beside)?.let(up::child) },
        ).filter { members(it) != null }.distinct()
    }
}
