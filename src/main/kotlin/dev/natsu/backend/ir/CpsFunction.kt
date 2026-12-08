package dev.natsu.backend.ir

import dev.natsu.syntax.Span
import dev.natsu.type.Type

data class CpsFunction(val name: String,
                       val abi: Abi,
                       val params: List<CpsParam>,
                       val resultType: Type,
                       val body: Term,
                       val span: Span,
                       val tailrec: Boolean = false)