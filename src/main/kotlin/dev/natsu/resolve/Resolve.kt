package dev.natsu.resolve

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.syntax.ModuleAST

object Resolve {
    fun resolve(module: ModuleAST): ResolveResult {
        val diagnostics = DiagnosticPool()
        val scope = Resolver(diagnostics).resolve(module)
        return ResolveResult(scope, diagnostics.items)
    }
}
