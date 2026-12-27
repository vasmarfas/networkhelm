package com.vasmarfas.networkhelm.uidefs

// the field a generic window keeps the type of a row in, under a name of its own so the console way of the packs leaves the window as it was
internal const val TYPED_BY = "typedby"

// a window of one type that has no tab of its own and only opens the rows of its type
internal const val TYPED_ONLY = "typedonly"

// what a generic window says of itself alone, as All Routes that is hidden and Interface that adds nothing: the window of a type has marks of its own
private val ownMarks = setOf("title", "hide", "nonpublic", "nonaddable", "removable")

private class Section(val tab: UiNode?, val nodes: MutableList<UiNode>)

private fun sections(children: List<UiNode>): List<Section> {
    val out = mutableListOf(Section(null, mutableListOf()))
    for (node in children) if (node.kind == "tab") out += Section(node, mutableListOf()) else out.last().nodes += node
    return out
}

// a window that inherits a generic one, as Ethernet the generic Interface, is the generic window with its own parts in it, as WinBox builds it: a field
// it marks override takes the place of the generic field with its id, a tab it marks combine adds its fields to the generic tab of that name, and the
// tabs stand by their priority, so the generic Status and Traffic of an interface come last. The generic window stays a window of its own, the table of
// every type, and its field of the kind objtype names the type of a row by the title of the window of that type. A generic window may itself be of another
// one, as Interface of PPP of Interface: its table shows the rows of its types, which are types of both
internal fun inherited(entries: List<UiNode>): List<UiNode> {
    val windows = entries.flatMap { it.children }
    val named = windows.mapNotNull { node -> node.text("generic")?.let { it to node } }.toMap()
    if (named.isEmpty()) return entries
    val generics = named.mapValues { (_, window) -> window.text("inherit")?.let(named::get)?.let { merged(it, window) } ?: window }
    val typed = windows.filter { it.text("generic") == null }.groupBy { it.text("inherit") }
    val kinds = named.mapValues { (name, _) -> (listOf(name) + named.filterValues { it.text("inherit") == name }.keys).flatMap { typed[it].orEmpty() } }
    val types = kinds.mapValues { (_, members) -> JgObject(members.mapNotNull { window -> window.number("typevalue")?.let { it.toString() to JgString(window.label.orEmpty()) } }.toMap()) }
    // an entry without a name is no entry of the menu: its windows of a type stand behind the rows of the generic table, as GRE6 Tunnel behind Interface
    val strays = entries.filter { it.name == null }.flatMap { entry -> entry.children.filter { it.text("inherit") in named } }
    return entries.map { entry ->
        val adopted = strays.filter { stray -> named[stray.text("inherit")] in entry.children }.map { UiNode(it.kind, it.attrs + (TYPED_ONLY to JgFlag(true)), it.children) }
        val attrs = if (entry.name == null) entry.attrs + ("nonpublic" to JgFlag(true)) else entry.attrs
        UiNode(entry.kind, attrs, (entry.children.filter { it !in strays } + adopted).map(::offered).map { window ->
            val name = window.text("inherit") ?: window.text("generic")
            val generic = name?.let(generics::get) ?: return@map window
            val own = if (window === generic) generic else merged(generic, window)
            val several = window.text("generic")?.takeIf { it != name }?.let { mapOf("typevalue" to JgList(kinds.getValue(it).mapNotNull { kind -> kind.attrs["typevalue"] })) }.orEmpty()
            UiNode(own.kind, own.attrs - "generic" - "typeon" + typedBy(generic) + several, own.children.map { node -> typeOf(node, generic, types.getValue(name)) })
        })
    }
}

// New of the generic table makes rows of a hidden window that has a name for them, as PPPoE Client with pppoe-out, and such a row opens in it
private fun offered(window: UiNode): UiNode =
    if (window.flag("hide") && window.text("inherit") != null && window.text("prefix") != null) UiNode(window.kind, window.attrs - "hide" - "nonpublic" + (TYPED_ONLY to JgFlag(true)), window.children) else window

private fun typedBy(generic: UiNode): Map<String, JgValue> = generic.text("typeon")?.let { mapOf(TYPED_BY to JgString(it)) }.orEmpty()

// the type a row of the generic table is, as the enumeration of the field the generic window keeps it in
private fun typeOf(node: UiNode, generic: UiNode, named: JgObject): UiNode {
    if (node.kind != "objtype") return node
    val on = generic.text("typeon") ?: return node
    val id = generic.children.firstOrNull { it.name == on }?.attrs?.get("id") ?: return node
    return UiNode("enm", node.attrs + mapOf("id" to id, "ro" to JgFlag(true), "values" to JgObject(mapOf("type" to JgString("static"), "map" to named))), node.children)
}

private fun merged(generic: UiNode, own: UiNode): UiNode {
    // a field without an id of its own takes the place of the one of its name, as Type of Bridge
    val (overrides, rest) = own.children.partition { it.flag("override") }
    val base = sections(generic.children.map { node -> overrides.firstOrNull { over -> over.text("id")?.let { it == node.text("id") } ?: (node.kind != "tab" && over.name == node.name) } ?: node })
    val added = sections(rest)
    // what is no field of a tab, as the buttons of the windows, follows the tabs, the generic window's first: WinBox lists Torch before Blink
    val level = ArrayList<UiNode>()
    for (section in base + added) {
        level += section.nodes.filter { it.kind in WINDOW_KINDS }
        section.nodes.removeAll { it.kind in WINDOW_KINDS }
    }
    val tabs = base.drop(1).toMutableList()
    // the fields a window of one type has before a tab of its own go to the first tab of the generic window
    val first = tabs.firstOrNull()
    val loose = if (first == null) added.first().nodes else emptyList()
    first?.nodes?.addAll(added.first().nodes)
    for (section in added.drop(1)) {
        val same = section.tab?.takeIf { it.flag("combine") }?.let { tab -> tabs.firstOrNull { it.tab?.name == tab.name } }
        if (same != null) same.nodes += section.nodes else tabs += section
    }
    val children = base.first().nodes + loose + tabs.sortedBy { it.tab?.number("priority") ?: 0L }.flatMap { listOfNotNull(it.tab) + it.nodes } + level
    // a window of a type without a name of its own, as Ethernet, keeps the name of the generic one, which titles its rows: Interface > ether1
    return UiNode(own.kind, generic.attrs - ownMarks + (own.attrs - "inherit"), children)
}
