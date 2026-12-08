package dev.natsu.backend.ir

import dev.natsu.syntax.Span

data class CpsParent(val name: String, val arguments: List<Term>, val span: Span)