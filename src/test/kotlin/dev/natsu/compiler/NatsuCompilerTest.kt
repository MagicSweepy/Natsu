package dev.natsu.compiler

import dev.natsu.source.SourceFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NatsuCompilerTest {
    private fun compiler(sources: Map<String, String>): NatsuCompiler =
        NatsuCompiler { namespace ->
            listOfNotNull(sources[namespace]?.let { SourceFile("$namespace.nat", it) })
        }

    @Test
    fun `compiles modules and exposes classes and entry`() {
        val compiled = compiler(
            mapOf(
                "lib" to """
                    namespace lib

                    def helper(): Int = 41
                """.trimIndent(),
                "app" to """
                    namespace app

                    using lib.helper

                    def main(): Unit @io = println("${'$'}{helper() + 1}")
                """.trimIndent(),
            ),
        ).compile(SourceFile("app.nat", """
            namespace app

            using lib.helper

            def main(): Unit @io = println("${'$'}{helper() + 1}")
        """.trimIndent()))

        assertEquals("app#main", compiled.entry)
        assertTrue(compiled.classes.keys.any { it.endsWith("natsu/gen/app/Module") }, compiled.classes.keys.toString())
        assertTrue(compiled.classes.keys.any { it.endsWith("natsu/gen/lib/Module") }, compiled.classes.keys.toString())
        assertTrue(compiled.program.functions.any { it.name == "app#main" })
        assertEquals(2, compiled.modules.size)
    }

    @Test
    fun `uses the injected backend`() {
        var compiledProgram = false
        val backend = object : Backend {
            override fun compile(program: dev.natsu.core.CoreProgram): Map<String, ByteArray> {
                compiledProgram = true
                return mapOf("fake/Module" to byteArrayOf(1, 2, 3))
            }

            override fun buildJar(program: dev.natsu.core.CoreProgram,
                                  classes: Map<String, ByteArray>,
                                  entry: String,
                                  output: java.io.File): Int = 0
        }
        val source = "namespace app\n\ndef main(): Unit @io = println(\"ok\")"
        val compiled = NatsuCompiler(
            { namespace -> listOfNotNull(if (namespace == "app") SourceFile("app.nat", source) else null) },
            backend,
        ).compile(SourceFile("app.nat", source))

        assertTrue(compiledProgram)
        assertEquals(setOf("fake/Module"), compiled.classes.keys)
        assertEquals("app#main", compiled.entry)
    }

    @Test
    fun `load reports diagnostics and compile rejects errors`() {
        val sources = mapOf(
            "app" to """
                namespace app

                def main(): Unit @io = missing()
            """.trimIndent(),
        )
        val root = SourceFile("app.nat", sources.getValue("app"))
        val natsu = compiler(sources)
        val loaded = natsu.load(root)
        assertTrue(loaded.hasErrors)
        val error = assertFailsWith<NatsuCompilationException> { natsu.compile(root) }
        val diagnostic = error.diagnostics.flatMap { it.diagnostics }.first { it.message.contains("missing") }
        assertEquals("unknown-name", diagnostic.code)
    }
}
