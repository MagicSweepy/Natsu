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
        is ClosedRow -> row
        is OpenRow   -> OpenRow(row.labels, substituteRow(row.tail, typeMap, rowMap))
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
            }
            is TTuple  -> pruned.elements.forEach { freeTypeVars(it, target) }
            is TLambda -> {
                val inner = freeTypeVars(pruned.body)
                target.addAll(inner - pruned.params.toSet())
            }
        }
        return target
    }

    fun freeRowVars(row: Row, target: MutableSet<RowVar> = linkedSetOf()): Set<RowVar> {
        when (val pruned = pruneRow(row)) {
            is RowVar    -> target.add(pruned)
            is ClosedRow -> Unit
            is OpenRow   -> freeRowVars(pruned.tail, target)
        }
        return target
    }

    fun rowLabels(row: Row): Set<String> = when (val pruned = pruneRow(row)) {
        is ClosedRow -> pruned.labels
        is OpenRow   -> pruned.labels
        is RowVar    -> emptySet()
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