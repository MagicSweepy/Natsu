package dev.natsu.type

object TypePrinter {
    fun print(type: Type): String = when (val pruned = TypeOps.prune(type)) {
        is TVar      -> if (pruned.wildcard) "?" else pruned.name ?: "t${pruned.id}"
        is TConst    -> pruned.name
        is TApp      -> printApplication(pruned)
        is TFun      -> "(${pruned.params.joinToString(", ") { print(it) }}) -> ${print(pruned.result)} @${printRow(pruned.row)}"
        is TTuple    -> pruned.elements.joinToString(", ", "(", ")") { print(it) }
        is TLambda   -> "[${pruned.params.joinToString(", ") { it.name ?: "t${it.id}" }}] =>> ${print(pruned.body)}"
    }

    fun printRow(row: Row): String = when (val pruned = TypeOps.pruneRow(row)) {
        is ClosedRow -> if (pruned.labels.isEmpty()) "pure" else formatRow(pruned.labels)
        is OpenRow   -> formatRow(pruned.labels) + " | " + printRow(pruned.tail)
        is RowVar    -> pruned.binding?.let { printRow(it) } ?: (pruned.name ?: "row${pruned.id}")
    }

    private fun printApplication(type: TApp): String {
        val arguments = type.args.joinToString(", ") { print(it) }
        return "${print(type.const)}[$arguments]"
    }

    private fun formatRow(labels: Set<RowLabel>): String
        = if (labels.size == 1) printLabel(labels.first()) else labels.map { printLabel(it) }.sorted().joinToString(", ", "(", ")")

    fun printLabel(label: RowLabel): String
        = if (label.arguments.isEmpty()) label.name
          else label.name + label.arguments.joinToString(", ", "[", "]") { print(it) }
}