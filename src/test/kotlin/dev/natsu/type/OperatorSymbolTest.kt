package dev.natsu.type

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.source.SourceFile
import dev.natsu.syntax.Lexer
import dev.natsu.syntax.TokenKind
import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OperatorSymbolTest {
    private fun assertBackendsAgree(text: String, expected: String) {
        val interpreted = TestPlatform.run(text)
        val compiled = TestPlatform.runJvm(text)
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals(expected, interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `parses and dumps operator declarations`() {
        val parsed = TestPlatform.parse(
            """
            namespace demo

            operator def +(a: Vec, b: Vec): Vec = a
            """.trimIndent(),
        )
        TestPlatform.assertNoErrors(parsed.diagnostics)
        val declaration = parsed.module.declarations.filterIsInstance<dev.natsu.syntax.FunctionDecl>().single()
        assertTrue(declaration.modifiers.isOperator)
        assertEquals("+", declaration.name)
        assertTrue(dev.natsu.syntax.ASTDumper().dump(parsed.module).contains("operator def +(a: Vec, b: Vec): Vec"))
    }

    @Test
    fun `keeps arrow tokens separate from symbol identifiers`() {
        val tokens = Lexer(SourceFile("symbols.nat", "? ! ¥ -> => =>> @io"), DiagnosticPool()).lex()
        assertEquals(
            listOf(
                TokenKind.SYMBOL_IDENTIFIER,
                TokenKind.BANG,
                TokenKind.SYMBOL_IDENTIFIER,
                TokenKind.ARROW,
                TokenKind.FAT_ARROW,
                TokenKind.TYPE_LAMBDA_ARROW,
                TokenKind.AT,
                TokenKind.IDENTIFIER,
                TokenKind.EOF,
            ),
            tokens.map { it.kind },
        )
        assertEquals(listOf("?", "!", "¥"), tokens.take(3).map { it.text })
    }

    @Test
    fun `runs symbolic method class and function names`() {
        assertBackendsAgree(
            """
            namespace demo

            class ¥(let value: Int) {
              def !(): ¥ = ¥(-value)
              def ?(other: Int): ¥ = ¥(value + other)
            }

            def ?(value: Int): Int = value * 2

            def main(): Unit @io = {
              let box: ¥ = ¥(2)
              println("${'$'}{box.!().value}")
              println("${'$'}{box.?(3).value}")
              println("${'$'}{?(4)}")
            }
            """.trimIndent(),
            "-2\n5\n8\n",
        )
    }

    @Test
    fun `runs top level operator declarations`() {
        assertBackendsAgree(
            """
            namespace demo

            class Vec(let x: Int, let y: Int)

            operator def +(a: Vec, b: Vec): Vec = Vec(a.x + b.x, a.y + b.y)

            def main(): Unit @io = {
              let v = Vec(1, 2) + Vec(3, 4)
              println("${'$'}{v.x},${'$'}{v.y}")
            }
            """.trimIndent(),
            "4,6\n",
        )
    }

    @Test
    fun `runs member operator declarations`() {
        assertBackendsAgree(
            """
            namespace demo

            class Vec(let x: Int, let y: Int) {
              operator def +(other: Vec): Vec = Vec(x + other.x, y + other.y)
            }

            def main(): Unit @io = {
              let v = Vec(1, 2) + Vec(3, 4)
              println("${'$'}{v.x},${'$'}{v.y}")
            }
            """.trimIndent(),
            "4,6\n",
        )
    }

    @Test
    fun `runs extension operator declarations`() {
        assertBackendsAgree(
            """
            namespace demo

            class Vec(let x: Int, let y: Int)

            operator def Vec.+(other: Vec): Vec = Vec(self.x + other.x, self.y + other.y)

            def main(): Unit @io = {
              let v = Vec(1, 2) + Vec(3, 4)
              println("${'$'}{v.x},${'$'}{v.y}")
            }
            """.trimIndent(),
            "4,6\n",
        )
    }

    @Test
    fun `runs division operator declarations`() {
        assertBackendsAgree(
            """
            namespace demo

            class Scalar(let value: Int)
            class MemberScalar(let value: Int) {
              operator def /(other: MemberScalar): MemberScalar = MemberScalar(value / other.value)
            }

            operator def /(a: Scalar, b: Scalar): Scalar = Scalar(a.value / b.value)

            def main(): Unit @io = {
              let a = Scalar(12) / Scalar(3)
              let b = MemberScalar(20) / MemberScalar(4)
              println("${'$'}{a.value},${'$'}{b.value}")
            }
            """.trimIndent(),
            "4,5\n",
        )
    }

    @Test
    fun `propagates operator effects`() {
        assertBackendsAgree(
            """
            namespace demo

            class Box(let value: Int)

            operator def +(a: Box, b: Box): Box @io = {
              println("add")
              Box(a.value + b.value)
            }

            def main(): Unit @io = {
              let c = Box(1) + Box(2)
              println("${'$'}{c.value}")
            }
            """.trimIndent(),
            "add\n3\n",
        )
    }

    @Test
    fun `runs symbolic field and parameter names`() {
        assertBackendsAgree(
            """
            namespace demo

            class Record(let ?: Int, let ¥: Int)

            let ¥ = 5

            def twice(?: Int): Int = ? * 2

            def main(): Unit @io = {
              let record = Record(1, 2)
              println("${'$'}{record.?},${'$'}{record.¥}")
              println("${'$'}{twice(4)}")
              println("${'$'}{¥}")
            }
            """.trimIndent(),
            "1,2\n8\n5\n",
        )
    }

    @Test
    fun `runs generic extension operators`() {
        assertBackendsAgree(
            """
            namespace demo

            class Box[A](let value: A)

            operator def [A] Box[A].+(other: Box[A]): Box[A] = self

            def main(): Unit @io = {
              let v = Box(1) + Box(2)
              println("${'$'}{v.value}")
            }
            """.trimIndent(),
            "1\n",
        )
    }

    @Test
    fun `imports top level and extension operators by using`() {
        val sources = mapOf(
            "lib" to """
                namespace lib

                class Vec(let x: Int)

                operator def +(a: Vec, b: Vec): Vec = Vec(a.x + b.x)
                operator def Vec.*(other: Vec): Vec = Vec(self.x * other.x)
                def Vec.star(): Int = self.x
            """.trimIndent(),
            "app" to """
                namespace app

                using lib.{Vec, +, *, star}

                def main(): Unit @io = {
                  let v = Vec(1) + Vec(2)
                  let p = Vec(2) * Vec(3)
                  println("${'$'}{v.x},${'$'}{v.star()},${'$'}{p.x}")
                }
            """.trimIndent(),
        )
        val interpreted = TestPlatform.runModule(sources, "app")
        val compiled = TestPlatform.runJvmModule(sources, "app")
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals("3,3,6\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `runs symbolic class and function names across modules`() {
        val sources = mapOf(
            "lib" to """
                namespace lib

                class ¥(let value: Int)

                def ?(): Int = 7
            """.trimIndent(),
            "app" to """
                namespace app

                using lib.*

                def main(): Unit @io = {
                  let box: ¥ = ¥(3)
                  println("${'$'}{box.value},${'$'}{?()}")
                }
            """.trimIndent(),
        )
        val interpreted = TestPlatform.runModule(sources, "app")
        val compiled = TestPlatform.runJvmModule(sources, "app")
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals("3,7\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `member numeric operators win over top-level operator declarations`() {
        assertBackendsAgree(
            """
            namespace demo

            operator def +(a: Int, b: Int): Int = 0

            def main(): Unit @io = println("${'$'}{1 + 2}")
            """.trimIndent(),
            "3\n",
        )
    }

    @Test
    fun `supports extensions on primitive types`() {
        assertBackendsAgree(
            """
            namespace demo

            def Int.doubled(): Int = self * 2

            def main(): Unit @io = println("${'$'}{21.doubled()}")
            """.trimIndent(),
            "42\n",
        )
    }

    @Test
    fun `requires operator modifier for operator named functions`() {
        val parsed = TestPlatform.parse(
            """
            namespace demo

            class Vec(let x: Int)

            def +(a: Vec, b: Vec): Vec = a
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(parsed.diagnostics, "must be declared with 'operator'")
    }

    @Test
    fun `reports operator parameter count`() {
        val parsed = TestPlatform.parse(
            """
            namespace demo

            class Vec(let x: Int)

            operator def +(a: Vec): Vec = a
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(parsed.diagnostics, "must declare 2 parameter(s)")
    }
}
