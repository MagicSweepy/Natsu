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

                using natsu.collection.{listOf}

                def main(): Unit @io = println("${'$'}{listOf(1, 2)}")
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
    fun `merges a class and companion object from sibling files`() {
        val directory = Files.createTempDirectory("natsu-companion").toFile()
        try {
            val module = File(directory, "demo").apply { mkdirs() }
            File(module, "Foo.nat").writeText(
                "namespace demo\n\nclass Foo(let value: Int)\n",
                Charsets.UTF_8,
            )
            File(module, "Bar.nat").writeText(
                "namespace demo\n\nobject Foo {\n  def create(value: Int): Foo = Foo(value)\n}\n",
                Charsets.UTF_8,
            )
            val loaded = Frontend(ModuleLoader.directory(directory)::read).load(SourceFile("app.nat",
                """
                namespace app

                using demo.{Foo}

                def main(): Unit @io = println("${'$'}{Foo.create(3).value}")
                """.trimIndent()))
            TestPlatform.assertNoErrors(loaded)
            assertEquals("3\n", TestPlatform.runLoaded(loaded).output)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `reports duplicate declarations across sibling files`() {
        val directory = Files.createTempDirectory("natsu-duplicate").toFile()
        try {
            val module = File(directory, "demo").apply { mkdirs() }
            File(module, "A.nat").writeText(
                "namespace demo\n\ndef helper(): Int = 1\n",
                Charsets.UTF_8,
            )
            File(module, "B.nat").writeText(
                "namespace demo\n\ndef helper(): Int = 2\n",
                Charsets.UTF_8,
            )
            val loaded = Frontend(ModuleLoader.directory(directory)::read).load(SourceFile("app.nat",
                """
                namespace app

                using demo.helper

                def main(): Unit @io = println("${'$'}{helper()}")
                """.trimIndent()))
            assertTrue(loaded.hasErrors)
            TestPlatform.assertDiagnostic(loaded.diagnostics.flatMap { it.diagnostics },
                                          "Duplicate declaration of 'helper'")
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
