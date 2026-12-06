package dev.natsu.type

data class ClosedRow(val labels: Set<String>) : Row

data class OpenRow(val labels: Set<String>, val tail: Row) : Row

class RowVar(val id: Int, var level: Int, val rigid: Boolean = false, val name: String? = null) : Row {
    var binding: Row? = null
}