package dev.natsu.type

data class RowLabel(val name: String, val arguments: List<Type> = emptyList())

data class ClosedRow(val labels: Set<RowLabel>) : Row

data class OpenRow(val labels: Set<RowLabel>, val tail: Row) : Row

class RowVar(val id: Int, var level: Int, val rigid: Boolean = false, val name: String? = null) : Row {
    var binding: Row? = null
}

fun labelsOf(vararg names: String): Set<RowLabel> = names.mapTo(linkedSetOf()) { RowLabel(it) }