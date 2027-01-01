package dev.natsu.type

class Unifier(private val fresh: Fresh) {
    private sealed interface Undo {
        fun undo()
    }

    private class RestoreBinding(val variable: TVar, val previous: Type?) : Undo {
        override fun undo() {
            variable.binding = previous
        }
    }

    private class RestoreLevel(val variable: TVar, val previous: Int) : Undo {
        override fun undo() {
            variable.level = previous
        }
    }

    private class RestoreRowBinding(val variable: RowVar, val previous: Row?) : Undo {
        override fun undo() {
            variable.binding = previous
        }
    }

    private class RestoreRowLevel(val variable: RowVar, val previous: Int) : Undo {
        override fun undo() {
            variable.level = previous
        }
    }

    private var recording = false
    private val journal = arrayListOf<Undo>()

    fun unify(first: Type, second: Type) {
        val left = TypeOps.prune(first)
        val right = TypeOps.prune(second)
        if (left === right)
            return
        if (isWildcard(left) || isWildcard(right))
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

        val leftApplication = flexibleApplication(left)
        val rightApplication = flexibleApplication(right)
        when {
            leftApplication != null && rightApplication == null -> {
                solveApplication(leftApplication, right)
                return
            }
            rightApplication != null && leftApplication == null -> {
                solveApplication(rightApplication, left)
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
            left is TLambda && right !is TLambda -> {
                val expanded = etaExpand(right, left.params.size) ?: throw TypeMismatchException(left, right)
                unify(left, expanded)
            }
            right is TLambda && left !is TLambda -> {
                val expanded = etaExpand(left, right.params.size) ?: throw TypeMismatchException(left, right)
                unify(expanded, right)
            }
            else                                -> throw TypeMismatchException(left, right)
        }
    }

    fun tryUnify(first: Type, second: Type): Boolean {
        val mark = journal.size
        val previous = recording
        recording = true
        return try {
            unify(first, second)
            true
        } catch (_: TypeMismatchException) {
            rollback(mark)
            false
        } finally {
            recording = previous
        }
    }

    fun tryUnifyAll(pairs: List<Pair<Type, Type>>): Boolean {
        val mark = journal.size
        val previous = recording
        recording = true
        return try {
            pairs.forEach { (first, second) -> unify(first, second) }
            true
        } catch (_: TypeMismatchException) {
            rollback(mark)
            false
        } catch (_: RowMismatchException) {
            rollback(mark)
            false
        } finally {
            recording = previous
        }
    }

    fun tryUnifyLabels(expected: RowLabel, actual: RowLabel): Boolean {
        if (expected.arguments.size != actual.arguments.size)
            return false
        val mark = journal.size
        val previous = recording
        recording = true
        return try {
            expected.arguments.zip(actual.arguments).forEach { (firstArg, secondArg) -> unify(firstArg, secondArg) }
            true
        } catch (_: TypeMismatchException) {
            rollback(mark)
            false
        } finally {
            recording = previous
        }
    }

    fun unifyRow(first: Row, second: Row) {
        val left = TypeOps.pruneRow(first)
        val right = TypeOps.pruneRow(second)
        if (left === right)
            return
        if (left is RowVar && right is OpenRow && right.labels.isEmpty() && TypeOps.pruneRow(right.tail) === left)
            return
        if (right is RowVar && left is OpenRow && left.labels.isEmpty() && TypeOps.pruneRow(left.tail) === right)
            return
        if (left is OpenRow && right is OpenRow &&
            left.labels == right.labels &&
            TypeOps.pruneRow(left.tail) === TypeOps.pruneRow(right.tail)
        ) {
            return
        }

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

        val previous = recording
        recording = true
        try {
            when {
                left is ClosedRow && right is ClosedRow -> {
                    val matched = matchRows(left.labels.toList(), right.labels.toList()) { remainingLeft, remainingRight ->
                        if (remainingLeft.isEmpty() && remainingRight.isEmpty()) Unit else null
                    }
                    if (matched == null) {
                        throw RowMismatchException(left, right)
                    }
                }
                left is ClosedRow && right is OpenRow   -> {
                    val matched = matchRows(left.labels.toList(), right.labels.toList()) { remainingLeft, remainingRight ->
                        if (remainingRight.isNotEmpty()) {
                            null
                        } else {
                            unifyRow(right.tail, ClosedRow(remainingLeft))
                            Unit
                        }
                    }
                    if (matched == null) {
                        throw RowMismatchException(left, right)
                    }
                }
                left is OpenRow && right is ClosedRow   -> {
                    val matched = matchRows(right.labels.toList(), left.labels.toList()) { remainingLeft, remainingRight ->
                        if (remainingRight.isNotEmpty()) {
                            null
                        } else {
                            unifyRow(left.tail, ClosedRow(remainingLeft))
                            Unit
                        }
                    }
                    if (matched == null) {
                        throw RowMismatchException(left, right)
                    }
                }
                left is OpenRow && right is OpenRow     -> {
                    val matched = matchRows(left.labels.toList(), right.labels.toList()) { remainingLeft, remainingRight ->
                        val tail = fresh.rowVar(maxOf(rowLevel(left), rowLevel(right)))
                        unifyRow(left.tail, OpenRow(remainingRight, tail))
                        unifyRow(right.tail, OpenRow(remainingLeft, tail))
                        Unit
                    }
                    if (matched == null) {
                        throw RowMismatchException(left, right)
                    }
                }
                else                                    -> throw RowMismatchException(left, right)
            }
        } finally {
            recording = previous
        }
    }

    private fun <T> matchRows(left: List<RowLabel>,
                              right: List<RowLabel>,
                              unmatched: MutableList<RowLabel> = arrayListOf(),
                              continuation: (Set<RowLabel>, Set<RowLabel>) -> T?): T? {
        if (right.isEmpty()) {
            val mark = journal.size
            val result = try {
                continuation(left.toSet(), unmatched.toSet())
            } catch (_: RowMismatchException) {
                null
            } catch (_: TypeMismatchException) {
                null
            }
            if (result == null) {
                rollback(mark)
            }
            return result
        }

        val label = right.first()
        val rest = right.drop(1)
        var index = 0
        while (index < left.size) {
            val candidate = left[index]
            if (candidate.name == label.name && candidate.arguments.size == label.arguments.size) {
                val mark = journal.size
                val result = try {
                    candidate.arguments.zip(label.arguments).forEach { (firstArg, secondArg) -> unify(firstArg, secondArg) }
                    val remaining = left.toMutableList().also { it.removeAt(index) }
                    matchRows(remaining, rest, unmatched, continuation)
                } catch (_: TypeMismatchException) {
                    null
                }
                if (result != null) {
                    return result
                }
                rollback(mark)
            }
            index++
        }

        unmatched.add(label)
        val result = matchRows(left, rest, unmatched, continuation)
        unmatched.removeAt(unmatched.size - 1)
        return result
    }

    fun unionRow(first: Row, second: Row): Row {
        val left = TypeOps.pruneRow(first)
        val right = TypeOps.pruneRow(second)
        return when {
            left is ClosedRow && right is ClosedRow -> ClosedRow(mergeLabels(left.labels + right.labels))
            left is OpenRow && right is ClosedRow   -> OpenRow(mergeLabels(left.labels + right.labels), left.tail)
            left is ClosedRow && right is OpenRow   -> OpenRow(mergeLabels(left.labels + right.labels), right.tail)
            left is OpenRow && right is OpenRow     -> {
                if (left.tail !== right.tail) {
                    unifyRow(left.tail, right.tail)
                }
                OpenRow(mergeLabels(left.labels + right.labels), left.tail)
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

    private fun mergeLabels(labels: Collection<RowLabel>): Set<RowLabel> {
        val merged = linkedSetOf<RowLabel>()
        val byName = linkedMapOf<String, RowLabel>()
        labels.forEach { label ->
            if (label.name == "exn") {
                merged.add(label)
                return@forEach
            }
            val existing = byName[label.name]
            if (existing == null) {
                byName[label.name] = label
            } else if (!tryUnifyLabels(existing, label)) {
                merged.add(label)
            }
        }
        merged.addAll(byName.values)
        return merged
    }

    fun removeLabels(row: Row, labels: Set<RowLabel>): Row
        = when (val pruned = TypeOps.pruneRow(row)) {
            is ClosedRow -> ClosedRow(pruned.labels - labels)
            is OpenRow   -> OpenRow(pruned.labels - labels, pruned.tail)
            is RowVar    -> pruned
        }

    // F a = t implies F := [x] =>> t[a := x]: the pattern solution for a higher-kinded variable.
    private fun flexibleApplication(type: Type): Pair<TVar, List<Type>>? {
        val pruned = TypeOps.prune(type)
        if (pruned !is TApp) return null
        val head = TypeOps.prune(pruned.const)
        if (head !is TVar || head.rigid || head.binding != null) return null
        if (head.kind != Unknown && head.kind != Arrow(pruned.args.size)) return null
        return head to pruned.args
    }

    private fun solveApplication(application: Pair<TVar, List<Type>>, other: Type) {
        val (variable, args) = application
        val binders = args.map { fresh.typeVar(variable.level, Star, null, rigid = true) }
        bind(variable, TLambda(binders, abstractOver(other, args.zip(binders))))
    }

    private fun abstractOver(type: Type, replacements: List<Pair<Type, TVar>>): Type {
        val pruned = TypeOps.prune(type)
        replacements.firstOrNull { (target, _) -> sameShape(target, pruned) }?.let { (_, binder) -> return binder }
        return when (pruned) {
            is TVar    -> pruned
            is TConst  -> pruned
            is TApp    -> TApp(abstractOver(pruned.const, replacements), pruned.args.map { abstractOver(it, replacements) })
            is TFun    -> TFun(pruned.params.map { abstractOver(it, replacements) },
                               abstractOver(pruned.result, replacements),
                               abstractRow(pruned.row, replacements))
            is TTuple  -> TTuple(pruned.elements.map { abstractOver(it, replacements) })
            is TLambda -> TLambda(pruned.params, abstractOver(pruned.body, replacements))
        }
    }

    private fun abstractRow(row: Row, replacements: List<Pair<Type, TVar>>): Row = when (val pruned = TypeOps.pruneRow(row)) {
        is ClosedRow -> ClosedRow(abstractLabels(pruned.labels, replacements))
        is OpenRow   -> OpenRow(abstractLabels(pruned.labels, replacements), abstractRow(pruned.tail, replacements))
        is RowVar    -> pruned
    }

    private fun abstractLabels(labels: Set<RowLabel>, replacements: List<Pair<Type, TVar>>): Set<RowLabel>
        = labels.map { label -> label.copy(arguments = label.arguments.map { abstractOver(it, replacements) }) }.toSet()

    // [X] =>> Box[X] and Box denote the same constructor; expand the bare form before comparing.
    private fun etaExpand(type: Type, arity: Int): Type? {
        val kind = TypeOps.kindOf(type)
        if (kind != Unknown && kind != Arrow(arity)) return null
        val binders = (0 until arity).map { fresh.typeVar(0, Star, null, rigid = true) }
        return TLambda(binders, if (arity == 0) type else TApp(type, binders))
    }

    private fun sameShape(left: Type, right: Type): Boolean {
        val first = TypeOps.prune(left)
        val second = TypeOps.prune(right)
        if (first === second) return true
        return when {
            first is TVar && second is TVar       -> false
            first is TConst && second is TConst   -> first.name == second.name
            first is TApp && second is TApp       -> first.args.size == second.args.size &&
                sameShape(first.const, second.const) &&
                first.args.zip(second.args).all { (leftArg, rightArg) -> sameShape(leftArg, rightArg) }
            first is TFun && second is TFun       -> first.params.size == second.params.size &&
                first.params.zip(second.params).all { (leftParam, rightParam) -> sameShape(leftParam, rightParam) } &&
                sameShape(first.result, second.result)
            first is TTuple && second is TTuple   -> first.elements.size == second.elements.size &&
                first.elements.zip(second.elements).all { (leftElement, rightElement) -> sameShape(leftElement, rightElement) }
            first is TLambda && second is TLambda -> first.params.size == second.params.size &&
                sameShape(first.body, second.body)
            else                                  -> false
        }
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
        record(RestoreBinding(variable, variable.binding))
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
        record(RestoreRowBinding(variable, variable.binding))
        variable.binding = pruned
    }

    private fun occursAdjust(variable: TVar, type: Type) {
        when (val pruned = TypeOps.prune(type)) {
            is TVar    -> {
                if (pruned === variable) {
                    throw TypeMismatchException(variable, pruned)
                }
                lowerLevel(pruned, variable.level)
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
            is RowVar    -> lowerRowLevel(pruned, variable.level)
            is ClosedRow -> pruned.labels.forEach { label -> label.arguments.forEach { occursAdjust(variable, it) } }
            is OpenRow   -> {
                pruned.labels.forEach { label -> label.arguments.forEach { occursAdjust(variable, it) } }
                occursAdjustRow(variable, pruned.tail)
            }
        }
    }

    private fun occursAdjustRow(variable: RowVar, row: Row) {
        when (val pruned = TypeOps.pruneRow(row)) {
            is RowVar    -> {
                if (pruned === variable) {
                    throw RowMismatchException(variable, pruned)
                }
                lowerRowLevel(pruned, variable.level)
            }
            is ClosedRow -> pruned.labels.forEach { label -> label.arguments.forEach { occursAdjustRowOfType(variable, it) } }
            is OpenRow   -> {
                pruned.labels.forEach { label -> label.arguments.forEach { occursAdjustRowOfType(variable, it) } }
                occursAdjustRow(variable, pruned.tail)
            }
        }
    }

    private fun occursAdjustRowOfType(variable: RowVar, type: Type) {
        when (val pruned = TypeOps.prune(type)) {
            is TVar    -> Unit
            is TConst  -> Unit
            is TApp    -> {
                occursAdjustRowOfType(variable, pruned.const)
                pruned.args.forEach { occursAdjustRowOfType(variable, it) }
            }
            is TFun    -> {
                pruned.params.forEach { occursAdjustRowOfType(variable, it) }
                occursAdjustRowOfType(variable, pruned.result)
                occursAdjustRow(variable, pruned.row)
            }
            is TTuple  -> pruned.elements.forEach { occursAdjustRowOfType(variable, it) }
            is TLambda -> occursAdjustRowOfType(variable, pruned.body)
        }
    }

    private fun lowerLevel(variable: TVar, level: Int) {
        if (variable.level > level) {
            record(RestoreLevel(variable, variable.level))
            variable.level = level
        }
    }

    private fun lowerRowLevel(variable: RowVar, level: Int) {
        if (variable.level > level) {
            record(RestoreRowLevel(variable, variable.level))
            variable.level = level
        }
    }

    private fun rowLevel(row: Row): Int = when (val pruned = TypeOps.pruneRow(row)) {
        is RowVar    -> pruned.level
        is ClosedRow -> 0
        is OpenRow   -> rowLevel(pruned.tail)
    }

    private fun record(undo: Undo) {
        if (recording) {
            journal.add(undo)
        }
    }

    private fun rollback(mark: Int) {
        while (journal.size > mark) {
            journal.removeAt(journal.size - 1).undo()
        }
    }

    private fun compatible(first: Kind, second: Kind): Boolean
        = first == Unknown || second == Unknown || first == second

    private fun isWildcard(type: Type): Boolean = (type as? TVar)?.wildcard == true
}