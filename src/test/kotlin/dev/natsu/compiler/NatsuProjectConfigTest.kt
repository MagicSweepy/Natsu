package dev.natsu.compiler

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NatsuProjectConfigTest {
    @Test
    fun `parses sources and module mappings`() {
        val config = NatsuProjectConfig.parse(
            """
            name = "demo"
            source-roots = ["src/main/natsu"]
            dependencies = ["../shared"]

            [[modules]]
            namespace = "app"
            root = "modules"
            """.trimIndent(),
        )

        assertEquals("demo", config.name)
        assertEquals(listOf("src/main/natsu"), config.sourceRoots)
        assertEquals(listOf(NatsuProjectConfig.Module("app", "modules")), config.modules)
        assertEquals(listOf("../shared"), config.dependencies)
        assertEquals(listOf("src/main/natsu", "modules"), config.roots())
        assertEquals(listOf("src/main/natsu", "modules", "../shared"), config.allRoots())
    }

    @Test
    fun `rejects malformed or duplicate module declarations`() {
        assertFailsWith<IllegalStateException> {
            NatsuProjectConfig.parse("source-roots = [")
        }
        assertFailsWith<IllegalStateException> {
            NatsuProjectConfig.parse(
                """
                source-roots = ["src"]
                [[modules]]
                namespace = "app"
                root = "modules"
                [[modules]]
                namespace = "app"
                root = "other"
                """.trimIndent(),
            )
        }
        assertFailsWith<IllegalStateException> {
            NatsuProjectConfig.parse("name = \"demo\"")
        }
    }

    @Test
    fun `rejects paths escaping the project`() {
        assertFailsWith<IllegalStateException> {
            NatsuProjectConfig.parse("source-roots = [\"../shared\"]")
        }
        assertFailsWith<IllegalStateException> {
            NatsuProjectConfig.parse("source-roots = [\"/absolute\"]")
        }
        assertFailsWith<IllegalStateException> {
            NatsuProjectConfig.parse("source-roots = [\"src\"]\ndependencies = [\"/absolute\"]")
        }
    }

    @Test
    fun `finds the nearest project file`() {
        val root = java.nio.file.Files.createTempDirectory("natsu-config").toFile()
        try {
            val config = java.io.File(root, "natsu.toml")
            config.writeText("source-roots = [\"src\"]")
            val nested = java.io.File(root, "src/app").apply { mkdirs() }
            val source = java.io.File(nested, "Main.nat").apply { writeText("namespace app\n") }

            assertTrue(NatsuProjectConfig.find(source)?.absoluteFile == config.absoluteFile)
        } finally {
            root.deleteRecursively()
        }
    }
}
