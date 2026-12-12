package dev.natsu.backend.ir

import dev.natsu.syntax.Span

data class CpsTrait(val name: String,
                    val methods: List<CpsMethod>,
                    val span: Span,
                    val abstractMethods: List<CpsMethodSignature> = emptyList(),
                    val parents: List<String> = emptyList())
