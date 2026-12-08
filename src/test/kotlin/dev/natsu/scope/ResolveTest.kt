package dev.natsu.scope

import dev.natsu.test.TestPlatform
import kotlin.test.Test

class ResolveTest {
    @Test
    fun `reports duplicate declarations`() {
        val result = resolve(
            """
            let x = 1
            let x = 2
            """.trimIndent(),
        )

        assertDiagnostic(result, "Duplicate declaration of 'x'")
    }

    @Test
    fun `rejects a constructor that shares the enum name`() {
        val result = resolve(
            """
            enum Color {
              case Color
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "cannot share the enum name")
    }

    @Test
    fun `resolves parameters locals and pattern bindings`() {
        val result = resolve(
            """
            enum Option[A] {
              case None
              case Some(value: A)
            }

            def unwrap(value: Option[Int]): Int =
              match (value) {
                case Some(n) -> n
                case None -> 0
              }

            def sum(value: Int): Int = {
              let doubled = value * 2
              doubled + value
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports unknown names`() {
        val result = resolve("def f(): Int = missing")

        assertDiagnostic(result, "Unknown name 'missing'")
    }

    @Test
    fun `binds resume inside handler clauses only`() {
        val handled = resolve(
            """
            effect ask {
              def ask(): Int
            }

            def f(): Int =
              handle {
                ask()
              } with {
                ask() -> resume(1)
              }
            """.trimIndent(),
        )
        assertNoErrors(handled)

        val outside = resolve("def f(): Int = resume(1)")
        assertDiagnostic(outside, "Unknown name 'resume'")
    }

    @Test
    fun `allows companion objects and class fields`() {
        val result = resolve(
            """
            class User(let name: String) {
              def label(): String = name
            }

            object User {
              def anonymous(): User = User("anonymous")
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `allows shadowing in nested scopes`() {
        val result = resolve(
            """
            def f(): Int = {
              let x = 1
              {
                let x = 2
                x
              }
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    private fun assertNoErrors(result: ResolveResult) = TestPlatform.assertNoErrors(result.diagnostics)

    private fun assertDiagnostic(result: ResolveResult, message: String) =
        TestPlatform.assertDiagnostic(result.diagnostics, message)

    private fun resolve(text: String): ResolveResult = TestPlatform.resolve(text)
}
