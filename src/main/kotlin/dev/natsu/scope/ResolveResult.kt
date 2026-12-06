package dev.natsu.scope

import dev.natsu.diagnostic.Diagnostic

data class ResolveResult(val moduleScope: ModuleScope, val diagnostics: List<Diagnostic>)
