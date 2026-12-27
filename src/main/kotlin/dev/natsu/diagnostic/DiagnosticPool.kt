package dev.natsu.diagnostic

import dev.natsu.syntax.Span

class DiagnosticPool {
    private val mutableItems = arrayListOf<Diagnostic>()

    val items: List<Diagnostic>
        get() = mutableItems

    val hasErrors: Boolean
        get() = mutableItems.any { it.warningLevel == WarningLevel.ERROR }

    fun error(message: String,
              span: Span,
              notes: List<String> = emptyList(),
              code: String? = null,
              fixes: List<DiagnosticFix> = emptyList()) {
        mutableItems.add(Diagnostic(WarningLevel.ERROR, message, span, notes, code, fixes))
    }

    fun warning(message: String,
                span: Span,
                notes: List<String> = emptyList(),
                code: String? = null,
                fixes: List<DiagnosticFix> = emptyList()) {
        mutableItems.add(Diagnostic(WarningLevel.WARNING, message, span, notes, code, fixes))
    }

    fun addAll(other: Iterable<Diagnostic>) {
        mutableItems.addAll(other)
    }
}
