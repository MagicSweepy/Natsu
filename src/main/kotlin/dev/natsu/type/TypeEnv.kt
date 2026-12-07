package dev.natsu.type

data class ValueInfo(val scheme: Scheme,
                     val effect: String? = null,
                     val isMutable: Boolean = false,
                     val objectInfo: ObjectInfo? = null)

class TypeEnv(private val parent: TypeEnv?) {
    private val values = linkedMapOf<String, ValueInfo>()

    fun define(name: String, info: ValueInfo) {
        values[name] = info
    }

    fun lookup(name: String): ValueInfo? = values[name] ?: parent?.lookup(name)

    fun lookupLocal(name: String): ValueInfo? = values[name]

    fun child(): TypeEnv = TypeEnv(this)
}