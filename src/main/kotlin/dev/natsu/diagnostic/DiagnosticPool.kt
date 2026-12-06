package dev.natsu.diagnostic

import dev.natsu.syntax.Span

class DiagnosticPool {
    private val mutableItems = arrayListOf<Diagnostic>()

    val items: List<Diagnostic>
        get() = mutableItems

    val hasErrors: Boolean
        get() = mutableItems.any { it.warningLevel == WarningLevel.ERROR }

    fun error(message: String, span: Span, notes: List<String> = emptyList()) {
        mutableItems.add(Diagnostic(WarningLevel.ERROR, message, span, notes))
    }

    fun warning(message: String, span: Span, notes: List<String> = emptyList()) {
        mutableItems.add(Diagnostic(WarningLevel.WARNING, message, span, notes))
    }

    fun addAll(other: Iterable<Diagnostic>) {
        mutableItems.addAll(other)
    }
}