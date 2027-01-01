package dev.natsu.compiler

import dev.natsu.source.SourceFile
import java.io.File
import java.nio.file.Files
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
        assertEquals(3, compiled.modules.size)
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
    fun `builds a jar including sibling module files`() {
        val directory = Files.createTempDirectory("natsu-module-jar").toFile()
        val jar = File(directory, "app.jar")
        try {
            val moduleDirectory = File(directory, "app").apply { mkdirs() }
            File(moduleDirectory, "Helper.nat").writeText(
                """
                namespace app

                def helper(): Int = 42
                """.trimIndent(),
                Charsets.UTF_8,
            )
            val main = File(moduleDirectory, "Main.nat")
            main.writeText(
                """
                namespace app

                def main(): Unit @io = println("${'$'}{helper()}")
                """.trimIndent(),
                Charsets.UTF_8,
            )

            NatsuCompiler.forDirectory(directory)
                .buildJar(SourceFile(main.path, main.readText()), jar, includeModuleFiles = true)

            val java = File(System.getProperty("java.home"), "bin/java.exe")
                .takeIf { it.isFile }
                ?: File(System.getProperty("java.home"), "bin/java")
            val process = ProcessBuilder(java.path, "-jar", jar.path)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
            assertEquals(0, process.waitFor(), output)
            assertEquals("42\n", output.replace("\r\n", "\n"))
        } finally {
            directory.deleteRecursively()
        }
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
