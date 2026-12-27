package dev.natsu.scope

data class ModuleExport(val namespace: String, val name: String, val kind: SymbolKind)

interface ModuleCatalog {
    fun namespaces(): List<String>

    fun exports(namespace: String): List<ModuleExport>

    companion object {
        val EMPTY: ModuleCatalog = object : ModuleCatalog {
            override fun namespaces(): List<String> = emptyList()

            override fun exports(namespace: String): List<ModuleExport> = emptyList()
        }
    }
}
