package dev.natsu.backend.ir

import dev.natsu.syntax.Span
import dev.natsu.type.Type

data class CpsObjectLiteral(val owner: String,
                            val parent: String?,
                            val parentArguments: List<Atom>,
                            val fields: List<CpsField>,
                            val methods: List<CpsMethod>,
                            val captures: List<Atom>,
                            val type: Type,
                            val span: Span)