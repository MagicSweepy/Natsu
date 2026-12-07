package dev.natsu.runtime

sealed interface MethodOwner {
    val name: String
    val methods: Map<String, MethodRuntime>
}

data object ObjectOwner : MethodOwner {
    override val name: String = "<object>"
    override val methods: Map<String, MethodRuntime> = emptyMap()
}

data class MethodRef(val owner: MethodOwner, val method: MethodRuntime)