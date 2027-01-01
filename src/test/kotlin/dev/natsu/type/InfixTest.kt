package dev.natsu.type

import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals

class InfixTest {
    private fun assertBackendsAgree(text: String, expected: String) {
        val interpreted = TestPlatform.run(text)
        val compiled = TestPlatform.runJvm(text)
        assertEquals(expected, interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `supports infix top-level member and extension calls`() {
        assertBackendsAgree(
            """
            namespace app

            infix def combine(left: Int, right: Int): Int = left * 10 + right

            class Box(let value: Int) {
              infix def merge(other: Int): Box = Box(value + other)
            }

            infix def Box.withRight(right: Box): Int = self.value * 10 + right.value

            def main(): Unit @io = {
              println("${'$'}{1 combine 2}")
              println("${'$'}{combine(1, 2)}")
              let box = Box(1) merge 2
              println("${'$'}{box.value}")
              let left = Box(3)
              let right = Box(4)
              println("${'$'}{left withRight right}")
            }
            """.trimIndent(),
            "12\n12\n3\n34\n",
        )
    }

    @Test
    fun `parses infix precedence relative to ordinary operators`() {
        assertBackendsAgree(
            """
            namespace app

            infix def combine(left: Int, right: Int): Int = left * 10 + right

            def main(): Unit @io = {
              println("${'$'}{1 combine 2 * 3}")
              println("${'$'}{1 + 2 combine 3}")
              println("${'$'}{1 combine 2 + 3}")
              println("${'$'}{1 combine 2 == 12}")
              println("${'$'}{1 combine 2 combine 3}")
            }
            """.trimIndent(),
            "16\n33\n15\ntrue\n123\n",
        )
    }

    @Test
    fun `supports generic infix functions`() {
        assertBackendsAgree(
            """
            namespace app

            infix def around[A, B](left: A, right: B): (A, B) = (left, right)

            def main(): Unit @io = {
              let pair = 1 around "x"
              println("${'$'}{pair.0} ${'$'}{pair.1}")
            }
            """.trimIndent(),
            "1 x\n",
        )
    }

    @Test
    fun `supports imported infix functions`() {
        val sources = mapOf(
            "lib" to """
                namespace lib

                infix def combine(left: Int, right: Int): Int = left * 10 + right
            """.trimIndent(),
            "app" to """
                namespace app

                using lib.{combine}

                def main(): Unit @io = println("${'$'}{1 combine 2}")
            """.trimIndent(),
        )
        val interpreted = TestPlatform.runModule(sources, "app")
        val compiled = TestPlatform.runJvmModule(sources, "app")
        assertEquals("12\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `rejects functions that are not declared infix`() {
        val result = TestPlatform.check(
            """
            namespace app

            def plain(left: Int, right: Int): Int = left + right

            def main(): Int = 1 plain 2
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(result.diagnostics, "No infix function 'plain' for Int and Int")
    }

    @Test
    fun `rejects wrong infix arity`() {
        val parsed = TestPlatform.parse(
            """
            namespace app

            infix def combine(left: Int, right: Int, third: Int): Int = left
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(parsed.diagnostics, "Infix function 'combine' must declare 2 parameter(s)")
    }
}
