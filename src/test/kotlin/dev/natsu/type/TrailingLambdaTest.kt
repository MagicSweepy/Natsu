package dev.natsu.type

import dev.natsu.test.TestPlatform
import dev.natsu.syntax.CallExpr
import dev.natsu.syntax.LambdaExpr
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TrailingLambdaTest {
    private fun assertBackendsAgree(text: String, expected: String) {
        val interpreted = TestPlatform.run(text)
        val compiled = TestPlatform.runJvm(text)
        assertEquals(expected, interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `parses trailing lambda as the last call argument`() {
        val parsed = TestPlatform.parse(
            """
            namespace app

            def use(f: (Int) -> Int): Int = f(1)

            def main(): Int = use { it + 1 }
            """.trimIndent(),
        )
        TestPlatform.assertNoErrors(parsed.diagnostics)
        val main = parsed.module.declarations.filterIsInstance<dev.natsu.syntax.FunctionDecl>().last()
        val call = assertIs<CallExpr>(main.body)
        assertEquals(1, call.arguments.size)
        val lambda = assertIs<LambdaExpr>(call.arguments.single().value)
        assertTrue(lambda.implicitParams, "leading lambda should use implicit parameters")
    }

    @Test
    fun `runs trailing lambdas with zero one and multiple parameters`() {
        assertBackendsAgree(
            """
            namespace app

            enum Box[A] {
              case Wrap(value: A)
            }

            enum LBox {
              case LWrap(value: Long)
            }

            def run(f: () -> Int): Int = f()

            def combine(f: (Int, Int) -> Int): Int = f(20, 22)

            def mapLong(box: LBox, f: (Long) -> Long): LBox =
              match (box) {
                case LWrap(value) -> LWrap(f(value))
              }

            def [A, B] Box[A].map(f: (A) -> B): Box[B] =
              match (self) {
                case Wrap(value) -> Wrap(f(value))
              }

            def [A] Box[A].unwrap(): A =
              match (self) {
                case Wrap(value) -> value
              }

            def main(): Unit @io = {
              let box = Wrap(41)
              println("${'$'}{run { 42 }}")
              println("${'$'}{combine { a, b -> a + b }}")
              println("${'$'}{box.map { it + 1 }.unwrap()}")
              println("${'$'}{box.map { x -> x + 1 }.unwrap()}")
              println("${'$'}{box.map() { it + 1 }.unwrap()}")
              println("${'$'}{mapLong(LWrap(1)) { it + 1 }}")
              let value = run {
                let x = 21
                x * 2
              }
              println("${'$'}value")
            }
            """.trimIndent(),
            "42\n42\n42\n42\n42\nLWrap(2)\n42\n",
        )
    }

    @Test
    fun `requires explicit parameters for multi parameter trailing lambdas`() {
        val checked = TestPlatform.check(
            """
            namespace app

            def combine(f: (Int, Int) -> Int): Int = f(1, 2)

            def main(): Int = combine { it + it }
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(checked.diagnostics,
                                      "Trailing lambda with 2 parameters must declare parameters explicitly")
    }
}
