package dev.natsu.type

class Fresh {
    private var nextType = 0
    private var nextRow = 0

    fun typeVar(level: Int, kind: Kind = Star, name: String? = null, rigid: Boolean = false): TVar
        = TVar(nextType++, name, level, kind, rigid)

    fun rowVar(level: Int, name: String? = null, rigid: Boolean = false): RowVar
        = RowVar(nextRow++, level, rigid, name)
}