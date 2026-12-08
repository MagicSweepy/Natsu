package dev.natsu.backend.ir

import dev.natsu.syntax.Span

data class CpsClass(val name: String,
                    val params: List<CpsParam>,
                    val constructorFields: List<CpsParam>,
                    val parent: CpsParent?,
                    val traits: List<String>,
                    val fields: List<CpsField>,
                    val methods: List<CpsMethod>,
                    val span: Span,
                    val abstractMethods: List<CpsMethodSignature> = emptyList())