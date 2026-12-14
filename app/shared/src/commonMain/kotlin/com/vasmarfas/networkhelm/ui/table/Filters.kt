package com.vasmarfas.networkhelm.ui.table

import com.vasmarfas.networkhelm.search.span
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

enum class FilterOperator { Is, IsNot, Contains, ContainsNot, In }

@Serializable
data class Condition(val column: String, val operator: FilterOperator, val value: String) {
    @Transient
    private val subnet = if (operator == FilterOperator.In) span(value) else null

    fun matches(cell: String?): Boolean {
        if (value.isEmpty()) return true
        val text = cell.orEmpty()
        return when (operator) {
            FilterOperator.Is -> text == value
            FilterOperator.IsNot -> text != value
            FilterOperator.Contains -> text.contains(value, ignoreCase = true)
            FilterOperator.ContainsNot -> !text.contains(value, ignoreCase = true)
            FilterOperator.In -> subnet != null && span(text)?.within(subnet) == true
        }
    }
}

fun operatorsFor(sample: String?): List<FilterOperator> =
    if (sample != null && span(sample) != null) FilterOperator.entries else FilterOperator.entries - FilterOperator.In
