package dev.natsu.resolve

import dev.natsu.diagnostic.Diagnostic

data class ResolveResult(val moduleScope: Scope, val diagnostics: List<Diagnostic>)
