package dev.natsu.compiler

object PrimitiveTypes {
    val names: Set<String> by lazy { Stdlib.primitiveTypes }

    fun isPrimitive(name: String): Boolean = name in names
}
