package dev.natsu.type

class Unifier(private val fresh: Fresh) {
    fun unify(first: Type, second: Type) {
        val left = TypeOps.prune(first)
        val right = TypeOps.prune(second)
        if (left === right)
            return

        when {
            left is TVar && right is TVar -> {
                if (left.rigid && !right.rigid) {
                    bind(right, left)
                } else {
                    bind(left, right)
                }
                return
            }
            left is TVar                  -> {
                bind(left, right)
                return
            }
            right is TVar                 -> {
                bind(right, left)
                return
            }
        }

        when {
            left is TConst && right is TConst  -> {
                if (left.name != right.name) {
                    throw TypeMismatchException(left, right)
                }
            }
            left is TApp && right is TApp      -> {
                if (left.args.size != right.args.size) {
                    throw TypeMismatchException(left, right)
                }
                unify(left.const, right.const)
                left.args.zip(right.args).forEach { (firstArg, secondArg) -> unify(firstArg, secondArg) }
            }
            left is TFun && right is TFun      -> {
                if (left.params.size != right.params.size) {
                    throw TypeMismatchException(left, right)
                }
                left.params.zip(right.params).forEach { (firstParam, secondParam) -> unify(firstParam, secondParam) }
                unify(left.result, right.result)
                unifyRow(left.row, right.row)
            }
            left is TTuple && right is TTuple  -> {
                if (left.elements.size != right.elements.size) {
                    throw TypeMismatchException(left, right)
                }
                left.elements.zip(right.elements).forEach { (firstElement, secondElement) ->
                    unify(firstElement, secondElement)
                }
            }
            left is TLambda && right is TLambda -> {
                if (left.params.size != right.params.size) {
                    throw TypeMismatchException(left, right)
                }
                val typeMap = left.params.zip(right.params.map { it as Type }).toMap()
                unify(TypeOps.substitute(left.body, typeMap, emptyMap()), right.body)
            }
            else                                -> throw TypeMismatchException(left, right)
        }
    }

    fun unifyRow(first: Row, second: Row) {
        val left = TypeOps.pruneRow(first)
        val right = TypeOps.pruneRow(second)
        if (left === right)
            return

        when {
            left is RowVar && right is RowVar -> {
                if (left.rigid && !right.rigid) {
                    bindRow(right, left)
                } else {
                    bindRow(left, right)
                }
                return
            }
            left is RowVar                    -> {
                bindRow(left, right)
                return
            }
            right is RowVar                   -> {
                bindRow(right, left)
                return
            }
        }

        when {
            left is ClosedRow && right is ClosedRow -> {
                if (left.labels != right.labels) {
                    throw RowMismatchException(left, right)
                }
            }
            left is ClosedRow && right is OpenRow   -> {
                if (!left.labels.containsAll(right.labels)) {
                    throw RowMismatchException(left, right)
                }
                unifyRow(right.tail, ClosedRow(left.labels - right.labels))
            }
            left is OpenRow && right is ClosedRow   -> {
                if (!right.labels.containsAll(left.labels)) {
                    throw RowMismatchException(left, right)
                }
                unifyRow(left.tail, ClosedRow(right.labels - left.labels))
            }
            left is OpenRow && right is OpenRow     -> {
                val onlyLeft = left.labels - right.labels
                val onlyRight = right.labels - left.labels
                val tail = fresh.rowVar(maxOf(rowLevel(left), rowLevel(right)))
                unifyRow(left.tail, OpenRow(onlyRight, tail))
                unifyRow(right.tail, OpenRow(onlyLeft, tail))
            }
            else                                    -> throw RowMismatchException(left, right)
        }
    }

    fun unionRow(first: Row, second: Row): Row {
        val left = TypeOps.pruneRow(first)
        val right = TypeOps.pruneRow(second)
        return when {
            left is ClosedRow && right is ClosedRow -> ClosedRow(left.labels + right.labels)
            left is OpenRow && right is ClosedRow   -> OpenRow(left.labels + right.labels, left.tail)
            left is ClosedRow && right is OpenRow   -> OpenRow(left.labels + right.labels, right.tail)
            left is OpenRow && right is OpenRow     -> {
                if (left.tail !== right.tail) {
                    unifyRow(left.tail, right.tail)
                }
                OpenRow(left.labels + right.labels, left.tail)
            }
            left is RowVar && right is ClosedRow    -> OpenRow(right.labels, left)
            left is ClosedRow && right is RowVar    -> OpenRow(left.labels, right)
            left is RowVar && right is OpenRow      -> OpenRow(right.labels, left)
            left is OpenRow && right is RowVar      -> OpenRow(left.labels, right)
            left is RowVar && right is RowVar       -> {
                if (left !== right) {
                    unifyRow(left, right)
                }
                left
            }
            else                                    -> left
        }
    }

    fun removeLabels(row: Row, labels: Set<String>): Row
        = when (val pruned = TypeOps.pruneRow(row)) {
            is ClosedRow -> ClosedRow(pruned.labels - labels)
            is OpenRow   -> OpenRow(pruned.labels - labels, pruned.tail)
            is RowVar    -> pruned
        }

    private fun bind(variable: TVar, type: Type) {
        val pruned = TypeOps.prune(type)
        if (pruned === variable)
            return
        if (variable.rigid) {
            throw TypeMismatchException(variable, pruned)
        }
        if (!compatible(variable.kind, TypeOps.kindOf(pruned))) {
            throw TypeMismatchException(variable, pruned)
        }
        occursAdjust(variable, pruned)
        variable.binding = pruned
    }

    private fun bindRow(variable: RowVar, row: Row) {
        val pruned = TypeOps.pruneRow(row)
        if (pruned === variable)
            return
        if (variable.rigid) {
            throw RowMismatchException(variable, pruned)
        }
        occursAdjustRow(variable, pruned)
        variable.binding = pruned
    }

    private fun occursAdjust(variable: TVar, type: Type) {
        when (val pruned = TypeOps.prune(type)) {
            is TVar    -> {
                if (pruned === variable) {
                    throw TypeMismatchException(variable, pruned)
                }
                pruned.level = minOf(pruned.level, variable.level)
            }
            is TConst  -> Unit
            is TApp    -> {
                occursAdjust(variable, pruned.const)
                pruned.args.forEach { occursAdjust(variable, it) }
            }
            is TFun    -> {
                pruned.params.forEach { occursAdjust(variable, it) }
                occursAdjust(variable, pruned.result)
                occursAdjustRow(variable, pruned.row)
            }
            is TTuple  -> pruned.elements.forEach { occursAdjust(variable, it) }
            is TLambda -> occursAdjust(variable, pruned.body)
        }
    }

    private fun occursAdjustRow(variable: TVar, row: Row) {
        when (val pruned = TypeOps.pruneRow(row)) {
            is RowVar    -> {
                val item = pruned
                item.level = minOf(item.level, variable.level)
            }
            is ClosedRow -> Unit
            is OpenRow   -> occursAdjustRow(variable, pruned.tail)
        }
    }

    private fun occursAdjustRow(variable: RowVar, row: Row) {
        when (val pruned = TypeOps.pruneRow(row)) {
            is RowVar    -> {
                if (pruned === variable) {
                    throw RowMismatchException(variable, pruned)
                }
                pruned.level = minOf(pruned.level, variable.level)
            }
            is ClosedRow -> Unit
            is OpenRow   -> occursAdjustRow(variable, pruned.tail)
        }
    }

    private fun rowLevel(row: Row): Int = when (val pruned = TypeOps.pruneRow(row)) {
        is RowVar    -> pruned.level
        is ClosedRow -> 0
        is OpenRow   -> rowLevel(pruned.tail)
    }

    private fun compatible(first: Kind, second: Kind): Boolean
        = first == Unknown || second == Unknown || first == second
}