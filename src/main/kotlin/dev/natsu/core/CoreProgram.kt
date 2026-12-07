package dev.natsu.core

data class CoreProgram(val functions: List<CFunction>,
                       val classes: List<CClass>,
                       val traits: List<CTrait>,
                       val enums: List<CEnum>,
                       val effects: List<CEffect>,
                       val objects: List<CObject>,
                       val exposes: List<CExpose>,
                       val values: List<CValue>)