package dev.natsu.syntax

import dev.natsu.diagnostic.Diagnostic

data class ParseResult(val module: ModuleAST, val diagnostics: List<Diagnostic>)