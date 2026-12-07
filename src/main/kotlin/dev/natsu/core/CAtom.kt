package dev.natsu.core

import dev.natsu.syntax.Span
import dev.natsu.type.Type

sealed interface CAtom {
    val type: Type
    val span: Span
}