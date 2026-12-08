package dev.natsu.core

data class CoreProgram(val functions: List<CFunction>,
                       val classes: List<CClass>,
                       val traits: List<CTrait>,
                       val enums: List<CEnum>,
                       val effects: List<CEffect>,
                       val objects: List<CObject>,
                       val exposes: List<CExpose>,
                       val values: List<CValue>) {
    companion object {
        val EMPTY: CoreProgram = CoreProgram(emptyList(), emptyList(), emptyList(), emptyList(),
                                             emptyList(), emptyList(), emptyList(), emptyList())
    }

    fun append(other: CoreProgram): CoreProgram = CoreProgram(functions + other.functions,
                                                              classes + other.classes,
                                                              traits + other.traits,
                                                              enums + other.enums,
                                                              effects + other.effects,
                                                              objects + other.objects,
                                                              exposes + other.exposes,
                                                              values + other.values)
}