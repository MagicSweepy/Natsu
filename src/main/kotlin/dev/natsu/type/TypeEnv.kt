package dev.natsu.type

data class ValueInfo(val scheme: Scheme,
                     val effect: String? = null,
                     val isMutable: Boolean = false,
                     val objectInfo: ObjectInfo? = null,
                     val isState: Boolean = false,
                     val stateDepth: Int = 0,
                     val isResume: Boolean = false,
                     val resumeDepth: Int = 0,
                     val isLocalFunction: Boolean = false,
                     val capturesStateScope: Boolean = false,
                     val capturesResumeScope: Boolean = false,
                     val vararg: Boolean = false)

class TypeEnv(private val parent: TypeEnv?) {
    private val values = linkedMapOf<String, ValueInfo>()

    fun define(name: String, info: ValueInfo) {
        values[name] = info
    }

    fun lookup(name: String): ValueInfo? = values[name] ?: parent?.lookup(name)

    fun lookupLocal(name: String): ValueInfo? = values[name]

    fun child(): TypeEnv = TypeEnv(this)

    fun visibleNames(): List<String> {
        val result = LinkedHashSet<String>()
        var current: TypeEnv? = this
        while (current != null) {
            result.addAll(current.values.keys)
            current = current.parent
        }
        return result.toList()
    }
}