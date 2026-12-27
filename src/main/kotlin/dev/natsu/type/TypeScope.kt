package dev.natsu.type

data class TypeParamInfo(val typeVar: TVar)

class TypeScope(private val parent: TypeScope?) {
    private val params = linkedMapOf<String, TypeParamInfo>()

    fun define(name: String, info: TypeParamInfo) {
        params[name] = info
    }

    fun find(name: String): TypeParamInfo? = params[name] ?: parent?.find(name)

    fun names(): List<String> {
        val result = LinkedHashSet<String>()
        var current: TypeScope? = this
        while (current != null) {
            result.addAll(current.params.keys)
            current = current.parent
        }
        return result.toList()
    }
}

class RowScope(private val fresh: Fresh, private val parent: RowScope?) {
    private val variables = linkedMapOf<String, RowVar>()

    fun findOrCreate(name: String, level: Int, rigid: Boolean): RowVar =
        find(name) ?: variables.getOrPut(name) { fresh.rowVar(level, name, rigid) }

    fun find(name: String): RowVar? = variables[name] ?: parent?.find(name)

    fun variables(): List<RowVar> = variables.values.toList()
}