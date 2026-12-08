package dev.natsu.type

object TypeOps {
    fun prune(type: Type): Type = when (type) {
        is TVar -> {
            val binding = type.binding
            if (binding == null) {
                type
            } else {
                val pruned = prune(binding)
                type.binding = pruned
                pruned
            }
        }
        is TApp    -> {
            val const = prune(type.const)
            if (const is TLambda && const.params.size == type.args.size) {
                prune(substitute(const.body, const.params.zip(type.args).toMap(), emptyMap()))
            } else {
                TApp(const, type.args.map { prune(it) })
            }
        }
        is TFun    -> TFun(type.params.map { prune(it) }, prune(type.result), pruneRow(type.row))
        is TTuple  -> TTuple(type.elements.map { prune(it) })
        is TLambda -> type
        is TConst  -> type
    }

    fun pruneRow(row: Row): Row
    {
        return when (row) {
            is RowVar    -> {
                val binding = row.binding
                if (binding == null) {
                    row
                } else {
                    val pruned = pruneRow(binding)
                    row.binding = pruned
                    pruned
                }
            }

            is ClosedRow -> row
            is OpenRow   -> {
                val labels = row.labels.toMutableSet()
                var tail = row.tail
                while (true) {
                    when (val pruned = pruneRow(tail)) {
                        is ClosedRow -> return ClosedRow(labels + pruned.labels)
                        is OpenRow   -> {
                            labels.addAll(pruned.labels)
                            tail = pruned.tail
                        }

                        is RowVar    -> return OpenRow(labels, pruned)
                    }
                }
                error("unreachable")
            }
        }
    }

    fun substitute(type: Type,
                   typeMap: Map<TVar, Type>,
                   rowMap: Map<RowVar, Row>): Type = when (type) {
        is TVar    -> typeMap[type] ?: type.binding?.let { substitute(it, typeMap, rowMap) } ?: type
        is TConst  -> type
        is TApp    -> TApp(substitute(type.const, typeMap, rowMap), type.args.map { substitute(it, typeMap, rowMap) })
        is TFun    -> TFun(type.params.map { substitute(it, typeMap, rowMap) },
                           substitute(type.result, typeMap, rowMap),
                           substituteRow(type.row, typeMap, rowMap))
        is TTuple  -> TTuple(type.elements.map { substitute(it, typeMap, rowMap) })
        is TLambda -> {
            val innerTypes = typeMap - type.params.toSet()
            TLambda(type.params, substitute(type.body, innerTypes, rowMap))
        }
    }

    fun substituteRow(row: Row,
                      typeMap: Map<TVar, Type>,
                      rowMap: Map<RowVar, Row>): Row = when (row) {
        is RowVar    -> rowMap[row] ?: row.binding?.let { substituteRow(it, typeMap, rowMap) } ?: row
        is ClosedRow -> ClosedRow(substituteLabels(row.labels, typeMap, rowMap))
        is OpenRow   -> OpenRow(substituteLabels(row.labels, typeMap, rowMap), substituteRow(row.tail, typeMap, rowMap))
    }

    private fun substituteLabels(labels: Set<RowLabel>,
                                 typeMap: Map<TVar, Type>,
                                 rowMap: Map<RowVar, Row>): Set<RowLabel> =
        labels.mapTo(linkedSetOf()) { label ->
            if (label.arguments.isEmpty()) label
            else RowLabel(label.name, label.arguments.map { substitute(it, typeMap, rowMap) })
        }

    fun freeTypeVars(type: Type, target: MutableSet<TVar> = linkedSetOf()): Set<TVar> {
        when (val pruned = prune(type)) {
            is TVar    -> target.add(pruned)
            is TConst  -> Unit
            is TApp    -> {
                freeTypeVars(pruned.const, target)
                pruned.args.forEach { freeTypeVars(it, target) }
            }
            is TFun    -> {
                pruned.params.forEach { freeTypeVars(it, target) }
                freeTypeVars(pruned.result, target)
                freeTypeVarsOfRow(pruned.row, target)
            }
            is TTuple  -> pruned.elements.forEach { freeTypeVars(it, target) }
            is TLambda -> {
                val inner = freeTypeVars(pruned.body)
                target.addAll(inner - pruned.params.toSet())
            }
        }
        return target
    }

    private fun freeTypeVarsOfRow(row: Row, target: MutableSet<TVar>) {
        when (val pruned = pruneRow(row)) {
            is RowVar    -> Unit
            is ClosedRow -> pruned.labels.forEach { label -> label.arguments.forEach { freeTypeVars(it, target) } }
            is OpenRow   -> {
                pruned.labels.forEach { label -> label.arguments.forEach { freeTypeVars(it, target) } }
                freeTypeVarsOfRow(pruned.tail, target)
            }
        }
    }

    fun freeRowVars(row: Row, target: MutableSet<RowVar> = linkedSetOf()): Set<RowVar> {
        when (val pruned = pruneRow(row)) {
            is RowVar    -> target.add(pruned)
            is ClosedRow -> pruned.labels.forEach { label -> label.arguments.forEach { freeRowVarsOfType(it, target) } }
            is OpenRow   -> {
                pruned.labels.forEach { label -> label.arguments.forEach { freeRowVarsOfType(it, target) } }
                freeRowVars(pruned.tail, target)
            }
        }
        return target
    }

    private fun freeRowVarsOfType(type: Type, target: MutableSet<RowVar>) {
        when (val pruned = prune(type)) {
            is TVar    -> Unit
            is TConst  -> Unit
            is TApp    -> {
                freeRowVarsOfType(pruned.const, target)
                pruned.args.forEach { freeRowVarsOfType(it, target) }
            }
            is TFun    -> {
                pruned.params.forEach { freeRowVarsOfType(it, target) }
                freeRowVarsOfType(pruned.result, target)
                freeRowVars(pruned.row, target)
            }
            is TTuple  -> pruned.elements.forEach { freeRowVarsOfType(it, target) }
            is TLambda -> freeRowVarsOfType(pruned.body, target)
        }
    }

    fun rowLabels(row: Row): Set<RowLabel> = when (val pruned = pruneRow(row)) {
        is ClosedRow -> normalizeLabels(pruned.labels)
        is OpenRow   -> normalizeLabels(pruned.labels)
        is RowVar    -> emptySet()
    }

    private fun normalizeLabels(labels: Set<RowLabel>): Set<RowLabel>
        = labels.mapTo(linkedSetOf()) { label ->
            if (label.arguments.isEmpty()) label
            else RowLabel(label.name, label.arguments.map { prune(it) })
        }

    fun kindOf(type: Type): Kind = when (val pruned = prune(type)) {
        is TVar    -> pruned.kind
        is TConst  -> pruned.kind
        is TApp    -> Star
        is TFun    -> Star
        is TTuple  -> Star
        is TLambda -> Arrow(pruned.params.size)
    }
}