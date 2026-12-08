package dev.natsu.type

import dev.natsu.scope.ResolveResult
import dev.natsu.test.TestPlatform
import kotlin.test.Test

class TypeCheckModuleTest {
    @Test
    fun `imports exception payload annotations`() {
        val library = resolveModule(
            "a.nat",
            """
            namespace a

            def fail[A](error: A): Nothing @exn[A] = throw error

            def failInt(): Nothing @exn[Int] = throw 1
            """.trimIndent(),
        )
        val result = check(
            "b.nat",
            """
            namespace b

            using a.{fail, failInt}

            def onInt(): Int =
              catch { fail(1) } with { error -> error }

            def onString(): String =
              catch { fail("x") } with { error -> error }

            def onConcrete(): Int =
              catch { failInt() } with { error -> error }
            """.trimIndent(),
            library,
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects cross-module exception payload mismatches`() {
        val library = resolveModule(
            "a.nat",
            """
            namespace a

            def failInt(): Nothing @exn[Int] = throw 1
            """.trimIndent(),
        )
        val result = check(
            "b.nat",
            """
            namespace b

            using a.failInt

            def bad(): Unit =
              catch {
                failInt()
              } with {
                error -> {
                  let text: String = error
                  ()
                }
              }
            """.trimIndent(),
            library,
        )

        assertDiagnostic(result, "Expected String, found Int")
    }

    @Test
    fun `imports parameterized enum constructors and functions`() {
        val library = resolveModule(
            "a.nat",
            """
            namespace a

            enum Box[A] {
              case Wrap(value: A)
            }

            def unwrap[A](box: Box[A]): A =
              match (box) {
                case Wrap(value) -> value
              }
            """.trimIndent(),
        )
        val result = check(
            "b.nat",
            """
            namespace b

            using a.{Box, Wrap, unwrap}

            def use(): Int = unwrap(Wrap(42))
            """.trimIndent(),
            library,
        )

        assertNoErrors(result)
    }

    @Test
    fun `imports class signatures`() {
        val library = resolveModule(
            "a.nat",
            """
            namespace a

            open class Base(let value: Int) {
              open def get(): Int = value
            }

            class Box[A](let value: A) {
              def unwrap(): A = value
            }
            """.trimIndent(),
        )
        val result = check(
            "b.nat",
            """
            namespace b

            using a.{Base, Box}

            class Child(value: Int) :: Base(value) {
              override def get(): Int = super.get() + 1
            }

            def read(box: Box[Int]): Int = box.unwrap()

            def make(): Int = read(Box(7))

            def run(): Int = Child(1).get()
            """.trimIndent(),
            library,
        )

        assertNoErrors(result)
    }

    @Test
    fun `imports effect signatures`() {
        val library = resolveModule(
            "a.nat",
            """
            namespace a

            effect ask {
              def ask(): Int
            }
            """.trimIndent(),
        )
        val result = check(
            "b.nat",
            """
            namespace b

            using a.ask

            def answer(): Int =
              handle {
                ask() + 1
              } with {
                ask() -> resume(41)
              }
            """.trimIndent(),
            library,
        )

        assertNoErrors(result)
    }

    private fun resolveModule(path: String, text: String, vararg libraries: ResolveResult): ResolveResult =
        TestPlatform.resolve(text, path, libraries.toList())

    private fun check(path: String, text: String, vararg libraries: ResolveResult): TypeCheckResult =
        TestPlatform.check(text, path, libraries.toList())

    private fun assertNoErrors(result: TypeCheckResult) = TestPlatform.assertNoErrors(result.diagnostics)

    private fun assertDiagnostic(result: TypeCheckResult, message: String) =
        TestPlatform.assertDiagnostic(result.diagnostics, message)
}
