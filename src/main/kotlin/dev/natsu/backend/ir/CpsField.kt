package dev.natsu.backend.ir

import dev.natsu.syntax.Span
import dev.natsu.type.Type

data class CpsField(val name: String,
                    val type: Type,
                    val initializer: Term,
                    val span: Span,
                    val lazy: Boolean = false)