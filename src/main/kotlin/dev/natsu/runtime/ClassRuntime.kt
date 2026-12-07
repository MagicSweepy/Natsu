package dev.natsu.runtime

data class ClassRuntime(val name: String,
                        val params: List<RuntimeParameter>,
                        val methods: Map<String, MethodRuntime>)