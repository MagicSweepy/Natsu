package dev.natsu.type

import dev.natsu.compiler.NatsuCompiler
import dev.natsu.compiler.Stdlib
import dev.natsu.source.SourceFile
import dev.natsu.test.TestPlatform
import dev.natsu.syntax.ASTDumper
import dev.natsu.syntax.FunctionDecl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ExtensionTest {
    private fun assertBackendsAgree(text: String, expected: String) {
        val interpreted = TestPlatform.run(text)
        val compiled = TestPlatform.runJvm(text)
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals(expected, interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `parses and dumps extension declarations`() {
        val parsed = TestPlatform.parse(
            """
            namespace demo

            def [A] Box[A].unwrap(): A = self
            """.trimIndent(),
        )
        TestPlatform.assertNoErrors(parsed.diagnostics)
        val declaration = parsed.module.declarations.filterIsInstance<FunctionDecl>().single()
        assertEquals("unwrap", declaration.name)
        assertNotNull(declaration.receiverType)
        assertEquals(listOf("A"), declaration.typeParams.map { it.name })
        assertTrue(ASTDumper().dump(parsed.module).contains("def [A] Box[A].unwrap(): A"))
    }

    @Test
    fun `runs string extensions on both backends`() {
        assertBackendsAgree(
            """
            namespace demo

            def String.exclaim(): String = self + "!"

            def String.twice() = self + self

            def main(): Unit @io = {
              println("hi".exclaim())
              println("ab".twice())
            }
            """.trimIndent(),
            "hi!\nabab\n",
        )
    }

    @Test
    fun `infers generic receivers and parameters`() {
        assertBackendsAgree(
            """
            namespace demo

            enum Box[A] {
              case Wrap(value: A)
            }

            def [A] Box[A].unwrap(): A =
              match (self) {
                case Wrap(value) -> value
              }

            def [A, B] Box[A].map(f: (A) -> B): Box[B] =
              match (self) {
                case Wrap(value) -> Wrap(f(value))
              }

            def main(): Unit @io = {
              let box = Wrap(41)
              println("${'$'}{box.unwrap()}")
              println("${'$'}{box.map((x) => x + 1).unwrap()}")
            }
            """.trimIndent(),
            "41\n42\n",
        )
    }

    @Test
    fun `member methods take priority over extensions`() {
        assertBackendsAgree(
            """
            namespace demo

            class Tag {
              def value(): Int = 1
            }

            def Tag.value(): Int = 2

            def main(): Unit @io = println("${'$'}{Tag().value()}")
            """.trimIndent(),
            "1\n",
        )
    }

    @Test
    fun `tailrec extensions run without stack overflow`() {
        assertBackendsAgree(
            """
            namespace demo

            tailrec def Int.countDown(acc: Int): Int @pure =
              if (self <= 0) acc else (self - 1).countDown(acc + 1)

            def main(): Unit @io = println("${'$'}{(100000).countDown(0)}")
            """.trimIndent(),
            "100000\n",
        )
    }

    @Test
    fun `supports effects and by-name parameters`() {
        assertBackendsAgree(
            """
            namespace demo

            enum Maybe[A] {
              case Just(value: A)
              case Nothing
            }

            def [A] Maybe[A].getOrElse(fallback: => A): A =
              match (self) {
                case Just(value) -> value
                case Nothing -> fallback
              }

            effect ask {
              def ask(): Int
            }

            def Int.plusAsk(): Int @ask = self + ask()

            def main(): Unit @io = {
              println("${'$'}{Just(1).getOrElse(panic("boom"))}")
              let result = handle {
                (10).plusAsk()
              } with {
                ask() -> resume(5)
              }
              println("${'$'}result")
            }
            """.trimIndent(),
            "1\n15\n",
        )
    }

    @Test
    fun `extends standard library types`() {
        val text = """
            namespace app

            using natsu.*
            using natsu.collection.*

            def [A] List[A].firstOrEmpty(): Option[A] = self.head()

            def main(): Unit @io = println("${'$'}{listOf(41).firstOrEmpty()}")
        """.trimIndent()
        val source = SourceFile("app.nat", text)
        val loaded = NatsuCompiler { namespace -> Stdlib.read(namespace) }.load(source)
        TestPlatform.assertNoErrors(loaded)
        val interpreted = TestPlatform.runLoaded(loaded)
        val compiled = TestPlatform.runJvmProgram(loaded.program, loaded.rootMain)

        assertEquals("Some(41)\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `imports extensions from another module`() {
        for (using in listOf("using lib.*", "using lib.exclaim")) {
            val loaded = TestPlatform.load(
                TestPlatform.sources(
                    "lib" to """
                        namespace lib

                        def String.exclaim(): String = self + "!"
                    """.trimIndent(),
                    "app" to """
                        namespace app

                        $using

                        def main(): Unit @io = println("hi".exclaim())
                    """.trimIndent(),
                ),
                "app",
            )
            TestPlatform.assertNoErrors(loaded)
            val interpreted = TestPlatform.runLoaded(loaded)
            val compiled = TestPlatform.runJvmProgram(loaded.program, loaded.rootMain)
            assertEquals("hi!\n", interpreted.output, using)
            assertEquals(interpreted.output, compiled.output, using)
        }
    }

    @Test
    fun `requires importing extensions`() {
        val loaded = TestPlatform.load(
            TestPlatform.sources(
                "lib" to """
                    namespace lib

                    def String.exclaim(): String = self + "!"
                """.trimIndent(),
                "app" to """
                    namespace app

                    def main(): Unit @io = println("hi".exclaim())
                """.trimIndent(),
            ),
            "app",
        )
        assertTrue(loaded.hasErrors)
        TestPlatform.assertDiagnostic(loaded.diagnostics.flatMap { it.diagnostics }, "has no member 'exclaim'")
    }

    @Test
    fun `rejects free extension calls`() {
        val resolved = TestPlatform.resolve(
            """
            namespace demo

            def String.exclaim(): String = self + "!"

            def main(): Unit @io = println(exclaim("hi"))
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(resolved.diagnostics,
                                      "Extension function 'exclaim' must be called with a receiver")
    }

    @Test
    fun `rejects module-qualified free extension calls`() {
        val loaded = TestPlatform.load(
            TestPlatform.sources(
                "lib" to """
                    namespace lib

                    def String.exclaim(): String = self + "!"
                """.trimIndent(),
                "app" to """
                    namespace app

                    using lib.*

                    def main(): Unit @io = println(lib.exclaim("hi"))
                """.trimIndent(),
            ),
            "app",
        )
        assertTrue(loaded.hasErrors)
        TestPlatform.assertDiagnostic(loaded.diagnostics.flatMap { it.diagnostics },
                                      "Extension function 'exclaim' must be called with a receiver")
    }

    @Test
    fun `reports receiver type mismatches`() {
        val checked = TestPlatform.check(
            """
            namespace demo

            def String.exclaim(): String = self + "!"

            def main(): Unit @io = println("${'$'}{1.exclaim()}")
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(checked.diagnostics, "Expected String, found Int")
    }
}
