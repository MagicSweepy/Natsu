package dev.natsu.backend.ir

data class CpsProgram(val functions: List<CpsFunction>,
                      val classes: List<CpsClass>,
                      val traits: List<CpsTrait>,
                      val enums: List<CpsEnum>,
                      val objects: List<CpsObject>,
                      val exposes: List<CpsExpose>,
                      val values: List<CpsValue>) {
    companion object {
        val EMPTY: CpsProgram = CpsProgram(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
}