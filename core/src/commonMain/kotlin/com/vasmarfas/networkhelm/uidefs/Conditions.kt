package com.vasmarfas.networkhelm.uidefs

import com.vasmarfas.networkhelm.session.RouterFacts

private fun JgValue?.text() = (this as? JgString)?.text

private fun JgValue?.number() = (this as? JgNumber)?.value?.toInt()

// the answer of a condition that asks about the router; null where it asks about the fields of a form
internal fun holds(condition: JgValue, facts: RouterFacts): Boolean? {
    val fields = (condition as? JgObject)?.fields ?: return null
    return when (fields["type"].text()) {
        "syscap" -> fields["value"].number()?.let { bit -> facts.capabilities.getOrNull(bit / 32)?.let { word -> ((word shr (bit % 32)) and 1L) == 1L } ?: false }
        "board" -> fields["value"].text()?.let { name -> if ((fields["re"].number() ?: 0) != 0) matches(name, facts.board) else name == facts.family || name == facts.board }
        "arch" -> fields["value"].text()?.let { it == facts.arch }
        "quickset" -> fields["bit"].number()?.let { bit -> facts.quickSet?.let { word -> ((word shr bit) and 1L) == 1L } ?: false }
        "addon" -> fields["value"].text()?.let { it in facts.addons }
        "supportmsgid", "winbox" -> true
        "not" -> fields["pred"]?.let { holds(it, facts) }?.not()
        "or" -> (fields["pred"] as? JgList)?.items?.map { holds(it, facts) }?.let { answers -> if (true in answers) true else if (null in answers) null else false }
        else -> null
    }
}

// a pattern of the router that is no regular expression: IllegalArgumentException on the JVM, a SyntaxError of the browser in JavaScript
private fun matches(pattern: String, name: String?): Boolean? = try {
    name?.let { Regex(pattern).containsMatchIn(it) } ?: false
} catch (e: Throwable) {
    null
}

internal fun UiNode.shown(facts: RouterFacts?): Boolean = attrs["pred"]?.let { condition -> facts != null && holds(condition, facts) == true } ?: true

// a window the router's conditions let through stands as the description has it, without the condition
internal fun UiNode.settled(facts: RouterFacts?): UiNode? = when {
    attrs["pred"] == null -> this
    shown(facts) -> UiNode(kind, attrs - "pred", children)
    else -> null
}

// a condition of a window that asks only about the router, as Overall Stats of an ethernet on no x86, is answered once: what stands under a condition
// that holds stands without it, and what stands under one that fails goes, a tab with all it holds
internal fun UiNode.answered(facts: RouterFacts?): UiNode {
    if (facts == null) return this
    val answers = children.filter { it.kind == "cond" && it.name != null && it.children.isNotEmpty() && it.children.all { rule -> rule.text("on") == null } }
        .mapNotNull { cond -> cond.children.map { rule -> rule.attrs["pred"]?.let { holds(it, facts) } }.takeIf { null !in it }?.let { cond.name to (false !in it) } }.toMap()
    if (answers.isEmpty()) return this
    val kept = ArrayList<UiNode>()
    var dropping = false
    for (node in children) {
        if (node.kind == "tab") dropping = false
        if (node.kind == "cond" && node.name in answers) continue
        // the parts of the window that follow the fields of its last tab are the window's, not the tab's
        val gone = dropping && node.kind !in WINDOW_KINDS
        when (node.text("on")?.let(answers::get)) {
            false -> if (node.kind == "tab") dropping = true
            true -> if (!gone) kept += UiNode(node.kind, node.attrs - "on", node.children)
            null -> if (!gone) kept += node
        }
    }
    return UiNode(kind, attrs, kept)
}

// the parts of a window that are no fields of a tab: its conditions, flags, buttons and the marks of its rows
internal val WINDOW_KINDS = setOf("cond", "flag", "enable", "comment", "dynamic", "about", "statusbar", "doit", "contextmenu", "active", "columnalias")
