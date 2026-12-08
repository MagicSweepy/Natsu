package dev.natsu.syntax

import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ParserEdgeTest {
    @Test
    fun `requires statement separators`() {
        assertDiagnostic("def f(): Int = 1 2", "Statements must be separated by a newline or semicolon")
        assertDiagnostic(
            """
            def f(): Unit = {
              let x = 1 let y = 2
            }
            """.trimIndent(),
            "Statements must be separated by a newline or semicolon",
        )
    }

    @Test
    fun `rejects top level state bindings`() {
        assertDiagnostic("let count by state(initial = 0)", "by state(...) is only allowed for local bindings (D22)")
    }

    @Test
    fun `parses tuple types in parameters and results`() {
        val result = parse(
            """
            def swap(pair: (Int, String)): (String, Int) = (pair.1, pair.0)
            """.trimIndent(),
        )

        assertNoErrors(result)
        val function = result.module.declarations.single() as FunctionDecl
        assertTrue(function.params.single().type is TupleTypeAST)
        assertTrue(function.returnType is TupleTypeAST)
    }

    @Test
    fun `keeps declaration boundaries after a bodyless class`() {
        val result = parse(
            """
            class User
            object User {
              let name = "Natsu"
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
        assertEquals(2, result.module.declarations.size)
        val dump = ASTDumper().dump(result.module)
        assertTrue(dump.contains("class User\n"), dump)
        assertTrue(!dump.contains("class User()"), dump)
    }

    @Test
    fun `parses local object and local expose`() {
        val result = parse(
            """
            def f(): Unit = {
              object Local {
                let x = 1
              }
              expose localShow: Show[Int] {
                def show(value: Int): String = "${'$'}value"
              }
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
        val body = result.module.declarations
            .filterIsInstance<FunctionDecl>()
            .single()
            .body as BlockExpr
        assertTrue(body.statements.any { it is DeclStatement && it.declaration is ObjectDecl })
        assertTrue(body.statements.any { it is DeclStatement && it.declaration is ExposeDecl })
    }

    @Test
    fun `parses nested interpolation with a block`() {
        val result = parse(
            """
            def f(): String = "${'$'}{ { let x = 1; x } }"
            """.trimIndent(),
        )

        assertNoErrors(result)
        val string = (result.module.declarations.single() as FunctionDecl).body as StringLiteralExpr
        val interpolation = string.parts.single() as StringInterpolationPart
        assertTrue(interpolation.expression is BlockExpr)
    }

    @Test
    fun `recovers after an unsupported declaration`() {
        val result = parse(
            """
            var count = 0

            def g(): Int = 1
            """.trimIndent(),
        )

        assertTrue(result.diagnostics.any { it.message.contains("(TODO)") })
        assertTrue(result.module.declarations.any { it is FunctionDecl && it.name == "g" })
    }

    @Test
    fun `recovers after a broken destructuring let`() {
        val result = parse(
            """
            let (a, b) =
            def g(): Int = 1
            """.trimIndent(),
        )

        assertTrue(result.diagnostics.isNotEmpty())
        assertTrue(result.module.declarations.any { it is FunctionDecl && it.name == "g" })
    }

    @Test
    fun `reports block comment line breaks as separators`() {
        val result = parse(
            """
            let x = 1 /* comment
            */ let y = 2
            """.trimIndent(),
        )

        assertNoErrors(result)
        assertEquals(2, result.module.declarations.size)
    }

    private fun assertNoErrors(result: ParseResult) = TestPlatform.assertNoErrors(result.diagnostics)

    private fun assertDiagnostic(
        text: String,
        message: String,
    ) = TestPlatform.assertDiagnostic(TestPlatform.parse(text).diagnostics, message)

    private fun parse(text: String): ParseResult = TestPlatform.parse(text)
}
