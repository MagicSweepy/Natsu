package dev.natsu.diagnostic

import dev.natsu.syntax.Span

data class Diagnostic(val warningLevel: WarningLevel,
                      val message: String,
                      val span: Span,
                      val notes: List<String> = emptyList(),
                      val code: String? = null)