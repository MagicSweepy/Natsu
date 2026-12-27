package dev.natsu.compiler

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StdlibManifestTest {
    @Test
    fun `parses namespaces and their files`() {
        val manifest = StdlibManifest.parse(
            """
            version = 1

            [[modules]]
            namespace = "a"
            files = ["a/One.nat", "a/Two.nat"]

            [[modules]]
            namespace = "a.b"
            files = ["a/b/Three.nat"]
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                StdlibManifest.Module("a", listOf("a/One.nat", "a/Two.nat")),
                StdlibManifest.Module("a.b", listOf("a/b/Three.nat")),
            ),
            manifest.modules,
        )
    }

    @Test
    fun `rejects malformed TOML`() {
        val error = assertFailsWith<IllegalStateException> {
            StdlibManifest.parse("version = 1\nmodules = [")
        }
        assertTrue(error.message.orEmpty().contains("Invalid stdlib manifest"))
    }

    @Test
    fun `rejects unsupported versions`() {
        val error = assertFailsWith<IllegalStateException> {
            StdlibManifest.parse("version = 2\nmodules = []")
        }
        assertTrue(error.message.orEmpty().contains("Unsupported stdlib manifest version"))
    }

    @Test
    fun `rejects duplicate namespaces and files`() {
        assertFailsWith<IllegalStateException> {
            StdlibManifest.parse(
                """
                version = 1
                [[modules]]
                namespace = "a"
                files = ["a/One.nat"]
                [[modules]]
                namespace = "a"
                files = ["a/Two.nat"]
                """.trimIndent(),
            )
        }
        assertFailsWith<IllegalStateException> {
            StdlibManifest.parse(
                """
                version = 1
                [[modules]]
                namespace = "a"
                files = ["a/One.nat"]
                [[modules]]
                namespace = "b"
                files = ["a/One.nat"]
                """.trimIndent(),
            )
        }
    }

    @Test
    fun `rejects paths outside the resource tree`() {
        listOf("../a/One.nat", "/a/One.nat", "a/../One.nat", "a\\One.nat", "a/One.txt").forEach { path ->
            assertFailsWith<IllegalStateException>(path) {
                StdlibManifest.parse(
                    """
                    version = 1
                    [[modules]]
                    namespace = "a"
                    files = ["$path"]
                    """.trimIndent(),
                )
            }
        }
    }
}
