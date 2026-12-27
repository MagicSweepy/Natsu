package dev.natsu.diagnostic

import dev.natsu.syntax.Span

data class DiagnosticEdit(val span: Span, val replacement: String)

data class DiagnosticFix(val title: String, val edits: List<DiagnosticEdit>)

data class Diagnostic(val warningLevel: WarningLevel,
                      val message: String,
                      val span: Span,
                      val notes: List<String> = emptyList(),
                      val code: String? = null,
                      val fixes: List<DiagnosticFix> = emptyList())
