package dev.natsu.scope

class ModuleTable(modules: Map<String, ModuleScope>) {
    private val modules: Map<String, ModuleScope> = modules.toMap()

    companion object {
        val EMPTY: ModuleTable = ModuleTable(emptyMap())
    }

    fun find(namespace: String): ModuleScope? = modules[namespace]

    fun all(): Collection<ModuleScope> = modules.values
}
