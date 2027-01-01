package dev.natsu.type

import dev.natsu.compiler.Frontend
import dev.natsu.compiler.ModuleLoader
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ASTDumper
import dev.natsu.syntax.FunctionDecl
import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VarargTest {
    private fun load(text: String): Frontend.LoadResult =
        Frontend(ModuleLoader()::read).load(SourceFile("test.nat", text))

    private fun assertBackendsAgree(text: String, expected: String) {
        val loaded = load(text)
        TestPlatform.assertNoErrors(loaded)
        val interpreted = TestPlatform.runLoaded(loaded)
        val compiled = TestPlatform.runJvmProgram(loaded.program, loaded.rootMain)
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals(expected, interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    private fun assertMessage(text: String, expected: String) {
        val messages = load(text).diagnostics.flatMap { group -> group.diagnostics }.map { it.message }
        assertTrue(messages.any { it.contains(expected) }, messages.joinToString("\n"))
    }

    @Test
    fun `parses and dumps vararg parameters`() {
        val parsed = TestPlatform.parse(
            """
            namespace app

            def collect[A](vararg values: List[A]): List[A] = values
            """.trimIndent(),
        )
        TestPlatform.assertNoErrors(parsed.diagnostics)
        val declaration = parsed.module.declarations.filterIsInstance<FunctionDecl>().single()
        assertTrue(declaration.params.single().isVararg)
        assertTrue(ASTDumper().dump(parsed.module).contains("def collect[A](vararg values: List[A]): List[A]"))
    }

    @Test
    fun `packs vararg calls and supports function values`() {
        assertBackendsAgree(
            """
            namespace app

            using natsu.collection.{Cons, List, Nil}

            def collect(vararg values: List[Int]): Int = values.length()

            def tag(prefix: String, vararg values: List[Int]): String =
              prefix + show(values.length())

            class Box {
              def count(vararg values: List[Int]): Int = values.length()

              def run(): Int = count(1, 2, 3)
            }

            object Tools {
              def count(vararg values: List[Int]): Int = values.length()
            }

            trait Holder {
              def count(vararg values: List[Int]): Int
            }

            object HolderImpl :: Holder {
              override def count(vararg values: List[Int]): Int = values.length()
            }

            def main(): Unit @io = {
              println("${'$'}{collect(1, 2, 3)} ${'$'}{collect()}")
              println("${'$'}{tag("x", 1, 2)} ${'$'}{tag("y")}")
              let f = collect
              println("${'$'}{f(Cons(1, Cons(2, Nil)))}")
              let box = Box()
              println("${'$'}{box.count(1, 2)} ${'$'}{box.count()} ${'$'}{box.run()}")
              println("${'$'}{Tools.count(1, 2, 3)}")
              let holder: Holder = HolderImpl
              println("${'$'}{holder.count(1, 2)}")
            }
            """.trimIndent(),
            "3 0\nx2 y0\n2\n2 0 3\n3\n2\n",
        )
    }

    @Test
    fun `evaluates vararg arguments left to right`() {
        assertBackendsAgree(
            """
            namespace app

            using natsu.collection.{List, listOf}
            using natsu.effects.{runWriter, tell}

            def run(): (List[Int], List[String]) = runWriter(() => {
              listOf({ tell("a"); 1 }, { tell("b"); 2 }, { tell("c"); 3 })
            })

            def main(): Unit @io = {
              let (values, logs) = run()
              println("${'$'}{values} ${'$'}{logs}")
            }
            """.trimIndent(),
            "Cons(1, Cons(2, Cons(3, Nil))) Cons(a, Cons(b, Cons(c, Nil)))\n",
        )
    }

    @Test
    fun `rejects malformed vararg declarations`() {
        val import = "using natsu.collection.List\n"
        assertMessage(
            """
            namespace app

            $import
            def collect(vararg values: List[Int], tail: Int): Int = 0
            """.trimIndent(),
            "The vararg parameter must be the last parameter",
        )
        assertMessage(
            """
            namespace app

            $import
            def collect(vararg first: List[Int], vararg second: List[Int]): Int = 0
            """.trimIndent(),
            "Only one vararg parameter is allowed",
        )
        assertMessage(
            """
            namespace app

            def collect(vararg values: Int): Int = 0
            """.trimIndent(),
            "Vararg parameter must have type List[T]",
        )
        assertMessage(
            """
            namespace app

            $import
            def collect(vararg values: => List[Int]): Int = values.length()
            """.trimIndent(),
            "By-name parameters cannot be combined with a vararg parameter",
        )
    }

    @Test
    fun `rejects vararg outside supported function positions`() {
        val import = "using natsu.collection.List\n"
        val message = "Vararg parameters are only supported on top-level functions and non-inline type members"
        assertMessage(
            """
            namespace app

            $import
            def main(): Unit @io = {
              def collect(vararg values: List[Int]): Int = 0
              ()
            }
            """.trimIndent(),
            message,
        )
        assertMessage(
            """
            namespace app

            $import
            inline class InlineBox(let value: Int) {
              def collect(vararg values: List[Int]): Int = 0
            }
            """.trimIndent(),
            message,
        )
        assertMessage(
            """
            namespace app

            $import
            def Int.extend(vararg values: List[Int]): Int = 0
            """.trimIndent(),
            message,
        )
        assertMessage(
            """
            namespace app

            $import
            class Box(vararg values: List[Int])
            """.trimIndent(),
            "Vararg parameters are not supported on constructors",
        )
    }

    @Test
    fun `rejects named and too-few vararg arguments`() {
        assertMessage(
            """
            namespace app

            using natsu.collection.List

            def collect(vararg values: List[Int]): Int = values.length()

            def main(): Unit @io = {
              println("${'$'}{collect(values = 1)}")
            }
            """.trimIndent(),
            "Named arguments are not supported for vararg calls",
        )
        assertMessage(
            """
            namespace app

            using natsu.collection.List

            def tag(prefix: String, vararg values: List[Int]): String = prefix

            def main(): Unit @io = {
              println(tag())
            }
            """.trimIndent(),
            "Expected at least 1 argument(s), found 0",
        )
    }
}
