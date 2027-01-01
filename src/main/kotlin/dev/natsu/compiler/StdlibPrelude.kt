package dev.natsu.compiler

import dev.natsu.core.CoreProgram
import dev.natsu.scope.ResolveResult

object StdlibPrelude {
    val namespaces: Set<String> by lazy { Stdlib.preludeNamespaces().toSet() }

    private val loaded: Frontend.LoadResult? by lazy {
        val preludeNamespaces = Stdlib.preludeNamespaces()
        if (preludeNamespaces.isEmpty()) return@lazy null
        val rootFiles = Stdlib.read(preludeNamespaces.first())
        if (rootFiles.isEmpty()) return@lazy null
        Frontend { namespace -> Stdlib.read(namespace) }
            .load(rootFiles.first(), includeModuleFiles = true)
    }

    val resolved: List<ResolveResult>
        get() = loaded?.modules?.map { it.resolved }.orEmpty()

    val program: CoreProgram
        get() = loaded?.program ?: CoreProgram.EMPTY
}
