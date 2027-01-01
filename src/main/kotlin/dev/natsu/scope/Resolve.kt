package dev.natsu.scope

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.source.ModuleSourceMap
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ModuleAST

object Resolve {
    fun resolve(module: ModuleAST): ResolveResult =
        resolve(SourceFile("<memory>", ""), module)

    fun resolve(source: SourceFile,
                module: ModuleAST,
                modules: ModuleTable = ModuleTable.EMPTY,
                sourceMap: ModuleSourceMap? = null,
                catalog: ModuleCatalog = ModuleCatalog.EMPTY,
                preludeNamespaces: Set<String> = emptySet()): ResolveResult {
        val diagnostics = DiagnosticPool()
        val scope = Resolver(source, diagnostics, modules, sourceMap, catalog, preludeNamespaces).resolve(module)
        return ResolveResult(scope, diagnostics.items)
    }
}
