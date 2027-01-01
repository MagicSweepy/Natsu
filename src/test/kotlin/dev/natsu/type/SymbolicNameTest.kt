package dev.natsu.type

import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SymbolicNameTest {
    private fun assertBackendsAgree(text: String, expected: String) {
        val interpreted = TestPlatform.run(text)
        val compiled = TestPlatform.runJvm(text)
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals(expected, interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `runs operator-token names for classes fields and parameters`() {
        assertBackendsAgree(
            """
            namespace demo

            class **(let *: Int, let &&: Int)

            def sum(*: Int, &&: Int): Int = * + &&

            def main(): Unit @io = {
              let box: ** = **(2, 3)
              println("${'$'}{box.*},${'$'}{box.&&}")
              println("${'$'}{sum(4, 5)}")
              let * = 5
              println("${'$'}{* * 2}")
            }
            """.trimIndent(),
            "2,3\n9\n10\n",
        )
    }

    @Test
    fun `runs pipe ampersand and percent names`() {
        assertBackendsAgree(
            """
            namespace demo

            class |(let &: Int, let %: Int)

            def main(): Unit @io = {
              let value: | = |(7, 8)
              println("${'$'}{value.&},${'$'}{value.%}")
            }
            """.trimIndent(),
            "7,8\n",
        )
    }

    @Test
    fun `imports operator-token class names explicitly`() {
        val sources = mapOf(
            "lib" to """
                namespace lib

                class *(let value: Int)
            """.trimIndent(),
            "app" to """
                namespace app

                using lib.{*}

                def main(): Unit @io = {
                  let value: * = *(5)
                  println("${'$'}{value.value}")
                }
            """.trimIndent(),
        )
        val interpreted = TestPlatform.runModule(sources, "app")
        val compiled = TestPlatform.runJvmModule(sources, "app")
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals("5\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `supports operator-token lambda parameters`() {
        assertBackendsAgree(
            """
            namespace demo

            def apply(f: (Int) -> Int): Int = f(4)

            def main(): Unit @io = {
              let f: (Int) -> Int = (*: Int) => * + 1
              println("${'$'}{apply(f)}")
              println("${'$'}{apply { * -> * + 2 }}")
            }
            """.trimIndent(),
            "5\n6\n",
        )
    }
}
