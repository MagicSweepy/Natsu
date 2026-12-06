package dev.natsu.type

import dev.natsu.diagnostic.Diagnostic

data class TypeCheckResult(val diagnostics: List<Diagnostic>, val inferred: Map<String, Type>)
