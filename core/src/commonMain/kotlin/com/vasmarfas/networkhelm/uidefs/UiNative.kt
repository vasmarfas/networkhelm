package com.vasmarfas.networkhelm.uidefs

import com.vasmarfas.networkhelm.packs.NATIVE_NO_KEY
import com.vasmarfas.networkhelm.packs.NATIVE_WRITABLE_KINDS
import com.vasmarfas.networkhelm.packs.PRESENCE
import com.vasmarfas.networkhelm.packs.PackNativeField
import com.vasmarfas.networkhelm.packs.PackNativeRef
import com.vasmarfas.networkhelm.packs.PackNativeRows

private val nativeKinds = setOf(
    "string", "number", "integer", "bignumber", "bool", "flag", "enm", "interval", "age", "fixedpoint", "decimal", "bigdecimal", "multistring", "multinumber", "macaddr",
    "ipaddr", "bytes", "bigbytes", "kbytes", "bitrate", "bigbitrate", "version", "ip6addr", "set", "numberrange", "unit", "bigunit", "numbar", "multibits",
    "multitristate", "packet", "raw", "network", "network6", "multibignumber", "stringarray", "multiraw", "netmask", "clocktime", "clockdate", "dateandtime", "timezone", "addr",
    "numberrangelist", "ipaddrandport", "hyperlink", "macnetwork", "multiipaddr", "multiip6addr", "script", "multilinestring", "as", "group", "numflag", "multinumberrange",
    "multinetwork", "multinetwork6", "bigfixedpoint", "bignumberrange", "biginterval", "multitristatearray",
)

private val wrappers = setOf("opt", "not", "union")

private val elementNamed = setOf("multinumber", "multibignumber", "multinetwork", "multitristate", "multitristatearray", "multibits")

private const val MAX_WRAPPERS = 10

private const val NO_ROW = 0xFFFFFFFFL

// the interface of an address is a row of the table of interfaces, which every router has at the same place
private val INTERFACE_NAMES = PackNativeRef(listOf(20, 0), listOf(0x10006))

internal val bitRates = setOf("bitrate", "bigbitrate")

internal val byteSizes = setOf("bytes", "bigbytes")

// the sizes WinBox counts in KiB, and the numbers it writes in groups of three digits
internal val kibiSizes = setOf("kbytes")

internal val groupedNumbers = setOf("bignumber", "bigdecimal", "decimal")

// a tuple is read a part at a time: Bandwidth (Tx and Rx) as two fields, Last Minute (In/Out) as In and Out, Orig./Repl. Bytes as Orig. Bytes and Repl. Bytes,
// FP Tx/Rx Rate as FP Tx Rate and FP Rx Rate, whatever its parts are called, so that a form shows the pair in one line, as WinBox does.
// A part that names the whole, Upload Max Limit of Max Limit, keeps its own name
internal fun UiField.parts(editable: Boolean = false): List<UiField>? {
    if (kind != "tuple") return null
    val base = label.substringBefore(" (")
    val named = label.substringAfter(" (", "").substringBefore(')').split('/').map(String::trim).filter { it.isNotEmpty() }
    val parts = node.children.filter { it.text("id") != null }
    val words = label.split(' ')
    val slashed = words.indexOfFirst { '/' in it }.takeIf { at -> named.isEmpty() && words.size > 1 && at >= 0 && words[at].split('/').size == parts.size && parts.size > 1 }
    return parts.mapIndexed { at, part ->
        val suffix = part.label.orEmpty().ifEmpty { named.getOrNull(at) ?: "${at + 1}".takeIf { parts.size > 1 }.orEmpty() }
        val title = when {
            slashed != null -> words.mapIndexed { index, word -> if (index == slashed) word.split('/')[at] else word }.joinToString(" ")
            suffix == base || suffix.startsWith("$base ") || suffix.endsWith(" $base") -> suffix
            else -> "$base $suffix".trim()
        }
        UiField(title, part.kind.orEmpty(), !editable || readonly || part.flag("ro"), part.number("width")?.toInt() ?: node.number("width")?.toInt(), part.inheriting(node.text("postfix")), needs)
    }.takeIf { it.isNotEmpty() }
}

// the unit of a number with a prefix is named by the node or by the tuple it stands in
private fun UiNode.inheriting(postfix: String?): UiNode =
    if (postfix == null || kind != "unit" && kind != "bigunit" || text("postfix") != null) this else UiNode(kind, attrs + ("postfix" to JgString(postfix)), children)

// the router tells whether such a value is set by its key alone and has no flag for it
internal fun UiNode.keyed() = kind == "opt" && text("id") == null

private fun UiNode.optional() = flag("opt") || keyed()

internal fun UiNode.handler(): List<Long>? = (attrs["path"] as? JgList)?.items?.map { (it as? JgNumber)?.value?.toLong() ?: return null }?.takeIf { it.isNotEmpty() }

internal class UiReference(val names: PackNativeRef, val window: UiNode, val hidden: Boolean = false)

internal typealias UiReferences = Map<List<Long>, Lazy<UiReference?>>

internal fun handlers(windows: List<UiNode>): UiReferences = buildMap {
    for (window in windows) {
        val handler = window.handler() ?: continue
        val _ = getOrPut(handler) { lazy { reference(handler, window) } }
    }
}

internal fun nameOf(title: String): String? = buildString(title.length) {
    var gap = false
    for (c in title.lowercase()) {
        if (c.isLetterOrDigit()) {
            if (gap) append('-')
            append(c)
            gap = false
        } else gap = isNotEmpty()
    }
}.takeIf { it.isNotEmpty() }

// the id of a field is a letter for the type and a number in hexadecimal; the letter is upper case for an array
private fun idKey(id: String): Int? = id.drop(1).toIntOrNull(16)

// the field that holds the id of the row, as User of Change Password
internal const val ROW_ID = "ufe0001"
internal const val ROW_IDS = "Ufe0001"

// inside a list of messages a part may be a tuple of parts or an address that is the whole message, and neither has an id
internal fun nativeField(field: UiField, name: String, windows: UiReferences, inside: Boolean = false, editable: Boolean = false, writing: Set<String> = NATIVE_WRITABLE_KINDS): PackNativeField? {
    // a flag up while the record holds a field, as Managed of the ports of a bridge
    field.node.text("hasid")?.takeIf { field.node.kind == "flag" }?.let { has -> return idKey(has)?.let { PackNativeField(name, it, PRESENCE, letter = "b") } }
    var node = field.node
    var flag: Int? = null
    var negation: Int? = null
    while (node.kind == "opt" || node.kind == "not") {
        val own = node.text("id")?.let(::idKey)
        if (node.kind == "opt") flag = own else negation = own
        node = node.children.firstOrNull { it.text("id") != null || it.kind in wrappers || it.kind == "tuple" || inside && it.kind == "addr" } ?: return null
    }
    flag = flag ?: node.text("optid")?.let(::idKey)
    // an enumeration with a node of another kind inside takes a value of that kind besides the names it lists, both under the one id
    val custom = node.takeIf { it.kind == "enm" }?.children?.firstOrNull()?.takeIf { it.kind in nativeKinds && it.text("id") == null }
    val customId = node.text("id")
    if (custom != null && customId != null) {
        val own = UiNode(node.kind, node.attrs - "c", emptyList())
        val extra = UiNode(custom.kind, custom.attrs + ("id" to JgString(customId)), custom.children)
        val members = listOf(own, extra).mapNotNull { nativeField(UiField(field.label, it.kind.orEmpty(), true, null, it), name, windows, inside, editable, writing) }
        return members.takeIf { it.size == 2 }?.let { PackNativeField(name, it.first().key, "union", flag = flag, negation = negation, members = it, writable = editable && it.all { member -> member.writable }) }
    }
    if (node.kind == "union") {
        val members = node.children.mapNotNull { nativeField(UiField(field.label, it.kind.orEmpty(), true, null, it), name, windows, inside, editable, writing) }
        return members.takeIf { all -> all.isNotEmpty() && all.none { it.key == NATIVE_NO_KEY } }
            ?.let { PackNativeField(name, it.first().key, "union", flag = flag, negation = negation, members = it, writable = editable && it.all { member -> member.writable }) }
    }
    // a tuple behind the flag of an optional field or a negation, as Nth of a rule and Limit of its Connection Limit, reads as its parts
    if (node.kind == "tuple" && (inside || flag != null || negation != null)) {
        // the writer tells which part a value leaves out only at its end, as the interface of a server of a DHCPv6 relay
        val edit = editable && node.children.dropLastWhile { it.optional() }.none { it.optional() }
        val parts = node.children.map { part ->
            val native = nativeField(UiField(part.label.orEmpty(), part.kind.orEmpty(), true, null, part), name, windows, inside = true, editable = edit, writing = writing) ?: return null
            if (part.keyed() && native.flag == null) native.byKey() else native
        }
        return parts.takeIf { it.isNotEmpty() }?.let { PackNativeField(name, NATIVE_NO_KEY, "tuple", flag = flag, negation = negation, parts = it, separator = node.text("sep"), writable = edit && it.all { part -> part.writable }) }
    }
    if (inside && node.kind == "addr" && node.text("id") == null) return PackNativeField(name, NATIVE_NO_KEY, "addr", refers = INTERFACE_NAMES, flag = flag, negation = negation, writable = editable && "addr" in writing)
    if (node.kind == "tags") {
        val id = node.text("id")?.takeIf { it.startsWith('M') } ?: return null
        val tag = node.children.singleOrNull()?.takeIf { it.kind == "tag" && it.children.size == 2 } ?: return null
        val label = tag.children.singleOrNull { it.kind == "string" && it.text("id")?.startsWith('s') == true } ?: return null
        val part = nativeField(UiField("Label", "string", true, null, label), "Label", windows, inside = true) ?: return null
        val options = tag.children.singleOrNull { it.kind == "enmbools" }?.attrs?.get("bools") as? JgList ?: return null
        val signs = options.items.map { uiNode(it as? JgObject ?: return null) }
        if (signs.firstOrNull()?.name != "" || signs.first().text("id") != null || (node.number("min") ?: 0) > 1) return null
        val flags = signs.drop(1).map { sign ->
            val prefix = sign.name?.takeIf { it == "+" || it == "-" } ?: return null
            val key = sign.text("id")?.takeIf { it.startsWith('b') }?.let(::idKey) ?: return null
            PackNativeField(prefix, key, "bool", letter = "b")
        }
        if (flags.isEmpty() || flags.distinctBy { it.key }.size != flags.size || flags.distinctBy { it.name }.size != flags.size) return null
        return PackNativeField(
            name, idKey(id) ?: return null, "tags", part.names, letter = "M", flag = flag, negation = negation,
            parts = listOf(part) + flags, writable = editable && "tags" in writing, optional = node.flag("opt"), choices = part.choices,
        )
    }
    if (node.kind == "multi") {
        val id = node.text("id") ?: return null
        val element = node.children.singleOrNull() ?: return null
        val part = nativeField(UiField(field.label, element.kind.orEmpty(), true, null, element), name, windows, inside = true, editable = editable, writing = writing) ?: return null
        return PackNativeField(name, idKey(id) ?: return null, "multi", letter = id.take(1), flag = flag, negation = negation, parts = listOf(part), writable = editable && "multi" in writing && part.writable)
    }
    // a password or a secret goes to the router as the string it is. One inside a list or a tuple would show in the text of its line, so it stays out
    val secret = node.kind == "secret" || node.kind == "password"
    if (secret && inside) return null
    val kind = (if (secret) "string" else node.kind)?.takeIf { it in nativeKinds } ?: return null
    // a moment counted on the clock of the router since it started is no date
    if (kind == "dateandtime" && node.flag("relative")) return null
    // the child of a list says what its numbers are: ranges, communities of BGP written as two halves, intervals of a day, or addresses with a mask
    val child = node.children.firstOrNull()
    val intervals = child?.takeIf { it.kind == "tuple" && it.children.size == 2 && it.children.all { part -> part.kind == "interval" } }
    if (kind == "multinumberrange" && child?.kind != "numberrange" && child?.kind != "community" && intervals == null || kind == "multinetwork" && child?.kind != "network") return null
    val id = node.text("id") ?: return null
    val key = idKey(id) ?: return null
    // the element of a list or of a set of bits names its values, as the flags of TCP Flags of a rule
    val described = if (kind in elementNamed) node.children.firstOrNull() ?: node else node
    val values = described.attrs["values"] as? JgObject
    val dynamic = dynamicOf(values)
    // the rows of a window behind a name for all or a list of names stand where the router describes it, and a window it does not describe leaves the names alone
    val behind = dynamic.isNotEmpty() && dynamic.first() !== values
    val lookup = dynamic.mapNotNull { reference(it, windows) }.reduceRightOrNull { one, next -> UiReference(one.names.copy(also = next.names), one.window, one.hidden || next.hidden) }
    val missing = dynamic.isNotEmpty() && !behind && lookup == null && kind != "string" && kind != "multistring"
    if (missing && !(inside && kind == "enm" && id.startsWith('u'))) return null
    val refers = when {
        // a string already holds the text, the other window is only where the choices of the dropdown come from
        dynamic.isNotEmpty() && kind != "string" && kind != "multistring" -> lookup?.names
        kind == "hyperlink" -> reference(node.attrs["path"], windows)?.names
        kind == "addr" -> INTERFACE_NAMES
        else -> null
    }
    // a link is the number of a row, which tells nothing where the window behind it has no name for its rows
    if (kind == "hyperlink" && refers == null) return null
    // the second value of a pair field lies under its own id: the mask of a network, the top of a range, the port of an address
    val pair = (node.text("maskid") ?: node.text("highid") ?: node.text("portid") ?: node.text("oid").takeIf { kind == "multitristatearray" })?.let(::idKey)
    val shown = when {
        kind == "multiraw" && child?.kind == "macaddr" -> "multimacaddr"
        kind != "multinumberrange" -> kind
        child?.kind == "community" -> "multicommunity"
        intervals != null -> "multiintervalrange"
        else -> kind
    }
    val names = when {
        kind == "numflag" -> flagLetters(node)
        kind == "flag" && node.flag("inv") -> mapOf(0L to "true", 1L to "false")
        else -> valueNames(values)
    }
    // a word after a number stands a space apart, 31 p/s as WinBox shows it, and a rate takes the prefix of its unit right before it
    val postfix = node.text("postfix")?.let { unit -> if (kind != "unit" && kind != "bigunit" && unit.firstOrNull()?.isLetter() == true) " $unit" else unit }
    // a group is set or not as a whole, as WinBox opens and closes it
    val optional = node.flag("opt") || field.node.flag("opt") || kind == "group"
    // a row that is not chosen is the number WinBox starts the field with, and a number may name another one for it
    val unset = if (node.flag("opt")) node.number("optval") ?: node.number("def")?.takeIf { it == NO_ROW && it !in names } else null
    return PackNativeField(
        name, key, shown, names, (described.number("scale") ?: node.number("scale"))?.toInt(), postfix, refers, id.take(1), flag, pair,
        described.flag("range"), negation, separator = intervals?.text("sep"), writable = editable && shown in writing && !missing && lookup?.hidden != true,
        offered = dynamic.isNotEmpty() && (kind == "string" || kind == "multistring"),
        optional = optional,
        default = if (flag == null && !optional) defaultOf(node.attrs["def"], kind, names, postfix) else null,
        choices = if (kind == "string" || kind == "multistring") lookup?.names else null,
        secret = secret,
        unset = unset?.takeIf { it != 0L },
    )
}

// the default of a field in the words the reader writes its value in; a kind whose words the default does not tell has none. A new record of
// WinBox starts at zero, so an enumeration without a default shows the name of 0, accept of the action of a rule
private fun defaultOf(def: JgValue?, kind: String, names: Map<Long, String>, postfix: String?): String? = when (def) {
    null -> names[0L].takeIf { kind == "enm" }
    is JgString -> def.text.takeIf { kind == "string" && it.isNotEmpty() }
    is JgNumber -> def.value.toLong().let { number ->
        when (kind) {
            "enm" -> names[number]
            "bool", "flag" -> names[number] ?: (number != 0L).toString()
            "number", "integer" -> names[number] ?: (number.toString() + postfix.orEmpty())
            else -> null
        }
    }
    else -> null
}

// a flag number names the values it may hold in a map of the node: under each the name and the letter that stands for it
private fun flagLetters(node: UiNode): Map<Long, String> = (node.attrs["c"] as? JgObject)?.fields.orEmpty().mapNotNull { (bit, words) ->
    val letter = ((words as? JgList)?.items?.getOrNull(1) as? JgString)?.text?.takeIf { it.isNotEmpty() }
    bit.toLongOrNull()?.let { number -> letter?.let { number to it } }
}.toMap()

// enumfilter and defenum wrap the list a field names, and defenum adds a member of its own
// the dynamic lists of the values of a node, whether one stands alone, behind the names of a default or a filter, or beside static names or another list
private fun dynamicOf(values: JgObject?, depth: Int = 0): List<JgObject> {
    if (values == null || depth > MAX_WRAPPERS) return emptyList()
    return when ((values.fields["type"] as? JgString)?.text) {
        "dynamic" -> listOf(values)
        "enumfilter", "defenum" -> dynamicOf(values.fields["values"] as? JgObject, depth + 1)
        "pair" -> (values.fields["c"] as? JgList)?.items.orEmpty().flatMap { dynamicOf(it as? JgObject, depth + 1) }
        else -> emptyList()
    }
}

private fun valueNames(values: JgObject?, depth: Int = 0): Map<Long, String> {
    if (values == null || depth > MAX_WRAPPERS) return emptyMap()
    return when ((values.fields["type"] as? JgString)?.text) {
        "pair" -> (values.fields["c"] as? JgList)?.items.orEmpty().fold(emptyMap<Long, String>()) { all, part -> all + valueNames(part as? JgObject, depth + 1) }
        "static" -> staticNames(values.fields["map"])
        "enumfilter" -> valueNames(values.fields["values"] as? JgObject, depth + 1)
        "defenum" -> {
            val own = (values.fields["defname"] as? JgString)?.text?.takeIf { it.isNotEmpty() }?.let { label -> (values.fields["defid"] as? JgNumber)?.value?.toLong()?.let { it to label } }
            valueNames(values.fields["values"] as? JgObject, depth + 1) + listOfNotNull(own)
        }
        else -> emptyMap()
    }
}

private fun staticNames(map: JgValue?): Map<Long, String> = when (map) {
    is JgObject -> map.fields.mapNotNull { (number, word) -> number.toLongOrNull()?.let { it to (word as? JgString)?.text.orEmpty() } }.filter { it.second.isNotEmpty() }.toMap()
    is JgList -> map.items.withIndex().mapNotNull { (at, word) -> (word as? JgString)?.text?.let { at.toLong() to it } }.toMap()
    else -> emptyMap()
}

// the rows of a window a dynamic list names, without those the router leaves out of the dropdown
private fun reference(list: JgObject, windows: UiReferences): UiReference? {
    val all = reference(list.fields["path"], windows) ?: return null
    return UiReference(all.names.copy(only = rowsOf(list.fields["pred"], all.window)), all.window, all.hidden)
}

// the condition asks a field of the row, as the type of an interface; one the client cannot read leaves every row
private fun rowsOf(pred: JgValue?, window: UiNode): PackNativeRows? {
    val asked = (pred as? JgObject)?.fields?.takeIf { (it["type"] as? JgString)?.text == "slot" } ?: return null
    val slot = (asked["slot"] as? JgString)?.text ?: return null
    val node = window.children.firstOrNull { it.name == slot && it.text("id") != null }
    val field = (if (node == null) ELEMENT_FIELDS.firstOrNull { it.name == slot } else nativeField(UiField(slot, node.kind.orEmpty(), true, null, node), slot, emptyMap())) ?: return null
    return answers(asked["pred"], field, node?.attrs?.get("def"))?.let { PackNativeRows(field.key, field.letter, it) }
}

private fun reference(path: JgValue?, windows: UiReferences): UiReference? {
    val handler = (path as? JgList)?.items?.map { (it as? JgNumber)?.value?.toLong() ?: return null } ?: return null
    return windows[handler]?.value
}

private fun reference(handler: List<Long>, target: UiNode): UiReference? {
    val (titles, separator) = when (val named = target.attrs["nameval"]) {
        is JgString -> listOf(named.text) to ""
        is JgObject -> listOfNotNull((named.fields["first"] as? JgString)?.text, (named.fields["second"] as? JgString)?.text) to ((named.fields["sep"] as? JgString)?.text ?: "")
        else -> return null
    }
    val fields = uiForm(target).tabs.flatMap { tab -> tab.items.filterNotNull() }
    val keys = titles.mapNotNull { title -> fields.firstOrNull { it.label == title && it.kind == "string" }?.node?.text("id")?.let(::idKey) }
    if (keys.isNotEmpty()) return UiReference(PackNativeRef(handler, keys, separator), target)
    // Resources/Hardware names a device by std_descr, which has no place on its tabs
    val title = target.text("nameval") ?: return null
    val field = target.children.singleOrNull { it.name == title && it.flag("nonpublic") && it.kind == "string" } ?: return null
    val key = field.text("id")?.takeIf { it.startsWith('s') }?.let(::idKey) ?: return null
    return UiReference(PackNativeRef(handler, listOf(key)), target, hidden = true)
}
