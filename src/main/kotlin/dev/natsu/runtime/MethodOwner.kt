package dev.natsu.runtime

sealed interface MethodOwner {
    val name: String
    val methods: Map<String, MethodRuntime>
}

data class MethodRef(val owner: MethodOwner, val method: MethodRuntime)