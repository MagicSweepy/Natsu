package dev.natsu.type

import dev.natsu.core.CoreDumper
import dev.natsu.core.CoreProgram
import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InlineTest {
    private fun assertBackendsAgree(text: String, expected: String) {
        val interpreted = TestPlatform.run(text)
        val compiled = TestPlatform.runJvm(text)
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals(expected, interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    private fun functionDump(program: CoreProgram, name: String): String {
        val dump = CoreDumper().dump(program)
        val marker = "  def $name"
        val start = dump.indexOf(marker)
        assertTrue(start >= 0, dump)
        val next = Regex("(?m)^  (?:def|class|trait|enum|effect|object|expose|value) ")
            .find(dump, start + marker.length)?.range?.first ?: dump.length
        return dump.substring(start, next)
    }

    @Test
    fun `inlines top-level functions and honors noninline`() {
        val text = """
            namespace app

            inline def shift(x: Int): Int = {
              let y = x + 1
              y * y
            }

            noninline def plain(x: Int): Int = x + 10

            def main(): Unit @io = {
              let y = 10
              println("${'$'}{shift(y)} ${'$'}{plain(y)}")
            }
        """.trimIndent()
        assertBackendsAgree(text, "121 20\n")

        val mainDump = functionDump(TestPlatform.lower(text), "app#main")
        assertFalse(mainDump.contains("app#shift"), mainDump)
        assertTrue(mainDump.contains("app#plain"), mainDump)
    }

    @Test
    fun `inlines member functions with fields and arguments`() {
        val text = """
            namespace app

            class Box(let value: Int) {
              inline def add(amount: Int): Int = value + amount
            }

            def main(): Unit @io = {
              let box = Box(10)
              println("${'$'}{box.add(5)}")
            }
        """.trimIndent()
        assertBackendsAgree(text, "15\n")

        val mainDump = functionDump(TestPlatform.lower(text), "app#main")
        assertFalse(mainDump.contains("select add"), mainDump)
        assertTrue(mainDump.contains("select value"), mainDump)
    }

    @Test
    fun `inlines extension functions`() {
        val text = """
            namespace app

            inline def Int.tripled(): Int = self * 3

            def main(): Unit @io = {
              let x = 4
              println("${'$'}{x.tripled()}")
            }
        """.trimIndent()
        assertBackendsAgree(text, "12\n")

        val mainDump = functionDump(TestPlatform.lower(text), "app#main")
        assertFalse(mainDump.contains("app#tripled"), mainDump)
    }

    @Test
    fun `inlines imported functions with caller-local hygiene`() {
        val sources = mapOf(
            "lib" to """
                namespace lib

                inline def double(x: Int): Int = {
                  let t = x + x
                  t
                }
            """.trimIndent(),
            "app" to """
                namespace app

                using lib.{double}

                def main(): Unit @io = {
                  let t = 10
                  println("${'$'}{double(t) + t}")
                }
            """.trimIndent(),
        )
        val interpreted = TestPlatform.runModule(sources, "app")
        val compiled = TestPlatform.runJvmModule(sources, "app")
        assertEquals("30\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)

        val mainDump = functionDump(TestPlatform.load(sources, "app").program, "app#main")
        assertFalse(mainDump.contains("lib#double"), mainDump)
    }

    @Test
    fun `rejects combining inline and noninline`() {
        val parsed = TestPlatform.parse(
            """
            namespace app

            inline noninline def value(): Int = 1
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(parsed.diagnostics, "inline and noninline cannot be combined")
    }
}
