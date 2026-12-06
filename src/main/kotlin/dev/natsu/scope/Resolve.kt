package dev.natsu.scope

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ModuleAST

object Resolve {
    fun resolve(module: ModuleAST): ResolveResult =
        resolve(SourceFile("<memory>", ""), module)

    fun resolve(source: SourceFile, module: ModuleAST, modules: ModuleTable = ModuleTable.EMPTY): ResolveResult {
        val diagnostics = DiagnosticPool()
        val scope = Resolver(source, diagnostics, modules).resolve(module)
        return ResolveResult(scope, diagnostics.items)
    }
}
