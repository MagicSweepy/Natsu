package dev.natsu.type

sealed interface Kind

data object Star : Kind

data class Arrow(val arity: Int) : Kind

data object Unknown : Kind