package dev.natsu.backend.ir

import dev.natsu.syntax.Span

data class CpsEnum(val name: String,
                   val traits: List<String>,
                   val cases: List<CpsEnumCase>,
                   val methods: List<CpsMethod>,
                   val span: Span)

data class CpsEnumCase(val name: String, val tag: Int, val fields: List<CpsParam>, val span: Span)