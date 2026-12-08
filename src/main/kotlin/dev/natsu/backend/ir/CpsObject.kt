package dev.natsu.backend.ir

import dev.natsu.syntax.Span

data class CpsObject(val name: String,
                     val parent: CpsParent?,
                     val traits: List<String>,
                     val fields: List<CpsField>,
                     val methods: List<CpsMethod>,
                     val span: Span)