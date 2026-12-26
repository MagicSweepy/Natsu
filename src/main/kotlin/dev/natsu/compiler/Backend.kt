package dev.natsu.compiler

import dev.natsu.backend.JvmBackend
import dev.natsu.core.CoreProgram
import java.io.File

interface Backend {
    fun compile(program: CoreProgram): Map<String, ByteArray>

    fun buildJar(program: CoreProgram,
                 classes: Map<String, ByteArray>,
                 entry: String,
                 output: File): Int
}

object JvmCompilerBackend : Backend {
    override fun compile(program: CoreProgram): Map<String, ByteArray> =
        JvmBackend(program).compile()

    override fun buildJar(program: CoreProgram,
                          classes: Map<String, ByteArray>,
                          entry: String,
                          output: File): Int =
        JvmBackend(program).buildJar(classes, entry, output)
}
