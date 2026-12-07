package dev.natsu.core

import dev.natsu.syntax.Span
import dev.natsu.type.Type

sealed interface CExpr {
    val type: Type
    val span: Span
}