package dev.natsu.backend.ir

import dev.natsu.type.Type

data class CpsParam(val name: String, val type: Type, val byName: Boolean = false)