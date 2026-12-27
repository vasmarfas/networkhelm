package com.vasmarfas.networkhelm.update

private val heading = Regex("""^#{1,2}\s+(.+)$""")
private val anchor = Regex("""<a\s+(?:name|id)=["'](english|русский|ru|en)["']\s*></a>""", RegexOption.IGNORE_CASE)
private val link = Regex("""\[([^]]+)]\([^)]+\)""")

fun Release.notes(language: String): String {
    val sections = mutableMapOf<String, MutableList<String>>()
    var section = ""
    var details = false
    var columns = emptyList<String>()
    for (raw in body.lineSequence()) {
        val line = raw.trimEnd()
        if (line.startsWith("<details")) details = true
        if (details) {
            if ("</details>" in line) details = false
            continue
        }
        if (line.startsWith("**Full Changelog**") || line.startsWith("## What's Changed") || line.startsWith("## New Contributors")) break
        if (line.startsWith('|')) {
            if (section.isEmpty()) continue
            val cells = line.trim('|').split('|').map { it.trim() }
            if (columns.isEmpty()) columns = cells
            else if (!cells.all { it.trim(':', '-').isEmpty() }) {
                sections.getOrPut(section) { mutableListOf() }.add(columns.zip(cells).joinToString(", ") { (key, value) -> "$key: $value" })
            }
            continue
        }
        columns = emptyList()
        if (line.startsWith("<!--") || line.startsWith("[English](#") || line.startsWith("[Русский](#")) continue
        val title = (heading.matchEntire(line) ?: anchor.matchEntire(line))?.groupValues?.get(1)?.lowercase()
        val key = when {
            title == "english" || title == "en" || title?.startsWith("what's new") == true -> "en"
            title == "русский" || title == "ru" || title?.startsWith("что изменилось") == true || title?.startsWith("что нового") == true -> "ru"
            else -> null
        }
        if (key != null) {
            section = key
            continue
        }
        if (line == "---") {
            if (section.isEmpty() && sections[""].orEmpty().any { it.isNotBlank() }) section = "ru"
            continue
        }
        sections.getOrPut(section) { mutableListOf() }.add(line)
    }
    fun text(key: String) = sections[key]?.joinToString("\n")?.trim()?.takeIf { it.isNotEmpty() }
    val chosen = if (language.substringBefore('-').equals("ru", true)) "ru" else "en"
    val notes = text(chosen) ?: text("en") ?: text("") ?: text("ru") ?: return ""
    return link.replace(notes, "$1").replace("**", "").replace("\u0060", "")
}
