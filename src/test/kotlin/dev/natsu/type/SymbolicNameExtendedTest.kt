package dev.natsu.type

import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SymbolicNameExtendedTest {
    private fun assertBackendsAgree(text: String, expected: String) {
        val interpreted = TestPlatform.run(text)
        val compiled = TestPlatform.runJvm(text)
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals(expected, interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `supports symbolic type parameter names`() {
        assertBackendsAgree(
            """
            namespace demo

            class Box[&](let value: &)

            def identity[&](value: &): & = value

            def main(): Unit @io = {
              let box: Box[Int] = Box(5)
              println("${'$'}{identity(box.value)}")
            }
            """.trimIndent(),
            "5\n",
        )
    }

    @Test
    fun `supports symbolic named argument labels`() {
        assertBackendsAgree(
            """
            namespace demo

            def add(*: Int): Int = *

            def main(): Unit @io = println("${'$'}{add(* = 42)}")
            """.trimIndent(),
            "42\n",
        )
    }

    @Test
    fun `supports symbolic enum cases and pattern variables`() {
        assertBackendsAgree(
            """
            namespace demo

            enum Choice {
              case *
              case &(value: Int)
            }

            def describe(choice: Choice): Int =
              match (choice) {
                case *() -> 7
                case &(*) -> * + 1
              }

            def bump(value: Int): Int =
              match (value) {
                case ? -> ? + 1
              }

            def first(pair: (Int, Int)): Int = {
              let (*, ?) = pair
              *
            }

            def main(): Unit @io = {
              println("${'$'}{describe(*)}")
              println("${'$'}{describe(&(4))}")
              println("${'$'}{bump(9)}")
              println("${'$'}{first((3, 4))}")
            }
            """.trimIndent(),
            "7\n5\n10\n3\n",
        )
    }

    @Test
    fun `supports qualified symbolic enum case patterns`() {
        val sources = mapOf(
            "lib" to """
                namespace lib

                enum Choice {
                  case *
                  case &(value: Int)
                }

                def star(): Choice = *
                def amp(value: Int): Choice = &(value)
            """.trimIndent(),
            "app" to """
                namespace app

                using lib.*

                def describe(choice: Choice): Int =
                  match (choice) {
                    case lib.*() -> 7
                    case lib.&(*) -> * + 1
                  }

                def main(): Unit @io = {
                  println("${'$'}{describe(star())}")
                  println("${'$'}{describe(amp(4))}")
                }
            """.trimIndent(),
        )
        val interpreted = TestPlatform.runModule(sources, "app")
        val compiled = TestPlatform.runJvmModule(sources, "app")
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals("7\n5\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `supports symbolic effect and operation names`() {
        assertBackendsAgree(
            """
            namespace demo

            effect & {
              def *(value: Int): Int
            }

            def answer(): Int @& = *(41)

            def main(): Unit @io = {
              let result = handle { answer() } with {
                *(value) -> resume(value + 1)
              }
              println("${'$'}{result}")
            }
            """.trimIndent(),
            "42\n",
        )
    }
}
