package dev.natsu.scope

import dev.natsu.syntax.Span

data class Reference(val file: String,
                     val span: Span,
                     val target: Symbol)
