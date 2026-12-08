package dev.natsu.backend.ir

import dev.natsu.syntax.Span

data class CpsExpose(val name: String,
                     val params: List<CpsParam>,
                     val hasParameterList: Boolean,
                     val members: List<CpsMethod>,
                     val target: String,
                     val span: Span)