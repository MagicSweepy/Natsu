package dev.natsu.type

import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals

class NumericSemanticsTest {
    private fun assertBackendsAgree(text: String, expected: String) {
        val interpreted = TestPlatform.run(text)
        val compiled = TestPlatform.runJvm(text)
        assertEquals(expected, interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `wraps fixed width integer arithmetic`() {
        assertBackendsAgree(
            """
            namespace num

            def main(): Unit @io = {
              println("${'$'}{2147483647 + 1}")
              println("${'$'}{(-2147483648) / -1}")
              println("${'$'}{2147483647 * 2}")
              println("${'$'}{9223372036854775807 + 1}")
            }
            """.trimIndent(),
            "-2147483648\n-2147483648\n-2\n-9223372036854775808\n",
        )
    }

    @Test
    fun `types integer literals from context`() {
        assertBackendsAgree(
            """
            namespace num

            def byteId(value: Byte): Byte = value
            def longValue(): Long = 4294967296

            def main(): Unit @io = {
              let b: Byte = 127
              let s: Short = 32767
              let l: Long = 1
              let inferred = 3000000000
              println("${'$'}{b + 1}")
              println("${'$'}{s + 1}")
              println("${'$'}{l + 1}")
              println("${'$'}inferred ${'$'}{inferred + 1}")
              println("${'$'}{byteId(127)} ${'$'}{longValue()}")
              println("${'$'}{-2147483648}")
            }
            """.trimIndent(),
            "-128\n-32768\n2\n3000000000 3000000001\n127 4294967296\n-2147483648\n",
        )
    }

    @Test
    fun `rejects literals that do not fit the contextual type`() {
        val byteResult = TestPlatform.check(
            """
            namespace num

            def main(): Unit = {
              let b: Byte = 200
              ()
            }
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(byteResult.diagnostics, "Expected Byte, found Int")

        val intResult = TestPlatform.check(
            """
            namespace num

            def main(): Unit = {
              let i: Int = 3000000000
              ()
            }
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(intResult.diagnostics, "Expected Int, found Long")
    }

    @Test
    fun `does not convert variables implicitly`() {
        val result = TestPlatform.check(
            """
            namespace num

            def main(): Unit = {
              let i: Int = 1
              let l: Long = i
              ()
            }
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(result.diagnostics, "Expected Long, found Int")
    }

    @Test
    fun `saturates double to int conversion`() {
        assertBackendsAgree(
            """
            namespace num

            def main(): Unit @io = {
              println("${'$'}{doubleToInt(1.0e20)}")
              println("${'$'}{doubleToInt(-1.0e20)}")
              println("${'$'}{doubleToInt(42.9)}")
            }
            """.trimIndent(),
            "2147483647\n-2147483648\n42\n",
        )
    }
}
