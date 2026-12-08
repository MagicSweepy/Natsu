package dev.natsu.backend.ir

import dev.natsu.type.Type

sealed interface Atom {
    val type: Type
}