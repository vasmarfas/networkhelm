package com.vasmarfas.networkhelm.ui.table

import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.search.span
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

enum class FilterOperator { Is, IsNot, Contains, ContainsNot, In }

private val yesNo = listOf("yes", "no")

internal class FilterField(private val argument: Argument?, flag: Boolean, val connection: Boolean = false) {
    private val type = argument?.type
    private val boolean = flag || type == ValueType.YesNo || type == ValueType.Flag || type == ValueType.Switch
    val choices = if (boolean) yesNo else argument?.choices.orEmpty()
    val fixed = boolean || argument?.fixed == true || type is ValueType.Enumeration && type.closed && !type.multiple && argument?.editable != true
    val labels = if (boolean) emptyMap() else argument?.labels.orEmpty()

    fun value(raw: String?): String? {
        if (connection && boolean && raw.isNullOrEmpty()) return null
        val text = raw ?: argument?.default?.takeIf { type == ValueType.Flag || type is ValueType.Enumeration }
        if (!boolean) return text.orEmpty()
        if (type == ValueType.Switch) return if (ValueType.Switch.on(raw)) "yes" else "no"
        if (argument?.type == ValueType.Flag) {
            if (text == argument.word(true)) return "yes"
            if (text == argument.word(false)) return "no"
        }
        return when (text?.lowercase()) {
            in ValueType.Flag.on -> "yes"
            null, "", "false", "no", "off", "0", "disabled" -> "no"
            else -> text.orEmpty()
        }
    }
}

private fun String.markNumber() = if (startsWith("0x", ignoreCase = true)) drop(2).toUIntOrNull(16) else toUIntOrNull()

@Serializable
data class Condition(val column: String, val operator: FilterOperator, val value: String) {
    @Transient
    private val subnet = if (operator == FilterOperator.In) span(value) else null
    @Transient
    private val mark = if (column == "connection-mark" && (operator == FilterOperator.Is || operator == FilterOperator.IsNot)) value.markNumber() else null

    internal fun matches(cell: String?, field: FilterField? = null): Boolean {
        if (value.isEmpty()) return true
        if (field?.connection == true && mark != null) {
            val current = if (cell.isNullOrEmpty()) 0u else cell.markNumber()
            return if (operator == FilterOperator.Is) current == mark else current != mark
        }
        val text = if (field == null) cell.orEmpty() else field.value(cell) ?: return false
        val expected = field?.value(value) ?: value
        return when (operator) {
            FilterOperator.Is -> text == expected
            FilterOperator.IsNot -> text != expected
            FilterOperator.Contains -> text.contains(value, ignoreCase = true)
            FilterOperator.ContainsNot -> !text.contains(value, ignoreCase = true)
            FilterOperator.In -> subnet != null && span(text)?.within(subnet) == true
        }
    }
}

fun operatorsFor(sample: String?): List<FilterOperator> =
    if (sample != null && span(sample) != null) FilterOperator.entries else FilterOperator.entries - FilterOperator.In
