package dev.natsu.backend.ir

import dev.natsu.syntax.Span
import dev.natsu.type.Type

data class CpsExposeLiteral(val owner: String,
                            val params: List<CpsParam>,
                            val hasParameterList: Boolean,
                            val members: List<CpsMethod>,
                            val target: String,
                            val captures: List<Atom>,
                            val type: Type,
                            val span: Span)