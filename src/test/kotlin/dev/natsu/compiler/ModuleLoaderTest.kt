package dev.natsu.compiler

import dev.natsu.source.SourceFile
import dev.natsu.test.TestPlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModuleLoaderTest {
    @Test
    fun `loads bundled stdlib from an arbitrary directory`() {
        val directory = Files.createTempDirectory("natsu-stdlib").toFile()
        try {
            val loader = ModuleLoader.directory(directory)
            val loaded = Frontend(loader::read).load(SourceFile("app.nat",
                """
                namespace app

                using natsu.collection.{of2}

                def main(): Unit @io = println("${'$'}{of2(1, 2)}")
                """.trimIndent()))
            TestPlatform.assertNoErrors(loaded)
            assertEquals("Cons(1, Cons(2, Nil))\n", TestPlatform.runLoaded(loaded).output)
            assertEquals("Cons(1, Cons(2, Nil))\n",
                         TestPlatform.runJvmProgram(loaded.program, loaded.rootMain).output)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `local modules shadow bundled ones`() {
        val directory = Files.createTempDirectory("natsu-local").toFile()
        try {
            val module = File(directory, "natsu/Option.nat")
            module.parentFile.mkdirs()
            module.writeText("namespace natsu\n\ndef marker(): Int = 7\n", Charsets.UTF_8)
            val loader = ModuleLoader.directory(directory)
            val files = loader.read("natsu")
            assertEquals(1, files.size)
            assertEquals(module.path, files.single().path)

            val loaded = Frontend(loader::read).load(SourceFile("app.nat",
                """
                namespace app

                using natsu.marker

                def main(): Unit @io = println("${'$'}{marker()}")
                """.trimIndent()))
            TestPlatform.assertNoErrors(loaded)
            assertEquals("7\n", TestPlatform.runLoaded(loaded).output)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `bundled stdlib index lists every source file`() {
        val root = File("src/main/resources/stdlib")
        val files = root.walkTopDown()
            .filter { it.isFile && it.extension == "nat" }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .sorted()
            .toList()
        assertEquals(files, Stdlib.entries, "update src/main/resources/stdlib/index.toml")
    }

    @Test
    fun `missing modules are still reported`() {
        val directory = Files.createTempDirectory("natsu-missing").toFile()
        try {
            val loaded = Frontend(ModuleLoader.directory(directory)::read).load(SourceFile("app.nat",
                """
                namespace app

                using missing.module.*

                def main(): Unit @io = println("no")
                """.trimIndent()))
            assertTrue(loaded.hasErrors)
            TestPlatform.assertDiagnostic(loaded.diagnostics.flatMap { it.diagnostics },
                                          "Module 'missing.module' not found")
        } finally {
            directory.deleteRecursively()
        }
    }
}
