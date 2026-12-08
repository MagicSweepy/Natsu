package dev.natsu

import dev.natsu.syntax.ASTDumper
import dev.natsu.test.TestPlatform
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class ExamplesTest {
    @Test
    fun `parses example files`() {
        examples().forEach { file ->
            val result = TestPlatform.parse(file.readText(Charsets.UTF_8), file.path)
            TestPlatform.assertNoErrors(result.diagnostics)
        }
    }

    @Test
    fun `snapshots example ASTs`() {
        examples().forEach { file ->
            val result = TestPlatform.parse(file.readText(Charsets.UTF_8), file.path)
            TestPlatform.assertNoErrors(result.diagnostics)
            TestPlatform.assertSnapshot("examples/${file.nameWithoutExtension}.ast", ASTDumper().dump(result.module))
        }
    }

    @Test
    fun `runs the hello world example`() {
        TestPlatform.assertOutput(TestPlatform.runExample("helloworld"), "Hello, World\n")
    }

    @Test
    fun `runs the effect example`() {
        TestPlatform.assertOutput(TestPlatform.runExample("effect"), "Hello, Natsu\n")
    }

    private fun examples(): List<File> {
        val examples = File("examples")
            .listFiles { file -> file.isFile && file.extension == "nat" }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue(examples.isNotEmpty(), "no .nat examples found")
        return examples
    }
}
