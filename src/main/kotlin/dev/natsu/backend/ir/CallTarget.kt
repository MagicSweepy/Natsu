package dev.natsu.backend.ir

import dev.natsu.type.Type

sealed interface CallTarget {
    val type: Type
}