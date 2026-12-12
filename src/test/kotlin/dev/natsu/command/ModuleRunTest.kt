package dev.natsu.command

import dev.natsu.compiler.Frontend
import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModuleRunTest {
    @Test
    fun `runs imported functions classes and effects`() {
        val result = run(
            mapOf(
                "a" to """
                    namespace a

                    effect ask {
                      def ask(): Int
                    }

                    class Box[A](let value: A) {
                      def unwrap(): A = value
                    }

                    enum Color {
                      case Red
                      case Blue
                    }

                    def twice(value: Int): Int = value * 2

                    def fail[A](error: A): Nothing @exn[A] = throw error
                """.trimIndent(),
                "app" to """
                    namespace app

                    using a.{ask, Box, Color, twice, fail}

                    def main(): Unit @io = {
                      println("twice=${'$'}{twice(21)}")
                      println("box=${'$'}{Box(7).unwrap()}")
                      let color = match (Red) {
                        case Red -> "red"
                        case Blue -> "blue"
                      }
                      println("color=${'$'}{color}")
                      let answer = handle {
                        ask() + 1
                      } with {
                        ask() -> resume(41)
                      }
                      println("answer=${'$'}{answer}")
                      println(catch { fail(1) } with { error -> "code=${'$'}{error}" })
                    }
                """.trimIndent(),
            ),
            "app",
        )

        assertEquals("twice=42\nbox=7\ncolor=red\nanswer=42\ncode=1\n", result.output)
    }

    @Test
    fun `links same-named declarations across modules`() {
        val result = run(
            mapOf(
                "a" to """
                    namespace a

                    def helper(): Int = 1

                    def onlyA(): Int = helper()

                    def main(): Unit @io = println("library a")
                """.trimIndent(),
                "b" to """
                    namespace b

                    def helper(): Int = 2

                    def onlyB(): Int = helper()

                    def main(): Unit @io = println("library b")
                """.trimIndent(),
                "app" to """
                    namespace app

                    using a.onlyA
                    using b.onlyB

                    def main(): Unit @io = println("${'$'}{onlyA()},${'$'}{onlyB()}")
                """.trimIndent(),
            ),
            "app",
        )

        assertEquals("1,2\n", result.output)
    }

    @Test
    fun `reports namespace mismatches`() {
        val loaded = load(
            mapOf(
                "a" to """
                    namespace other

                    def helper(): Int = 1
                """.trimIndent(),
                "app" to """
                    namespace app

                    using a.helper

                    def main(): Unit @io = println("${'$'}{helper()}")
                """.trimIndent(),
            ),
            "app",
        )

        assertTrue(
            loaded.diagnostics.flatMap { it.diagnostics }.any { it.message.contains("declares namespace 'other'") },
            loaded.diagnostics.flatMap { it.diagnostics }.joinToString("\n") { it.message },
        )
    }

    @Test
    fun `accesses modules by qualified name`() {
        val result = run(
            mapOf(
                "a" to """
                    namespace a

                    def helper(): Int = 1
                """.trimIndent(),
                "b" to """
                    namespace b

                    def helper(): Int = 2
                """.trimIndent(),
                "app" to """
                    namespace app

                    using a.*
                    using b.*

                    def main(): Unit @io = println("${'$'}{a.helper()},${'$'}{b.helper()}")
                """.trimIndent(),
            ),
            "app",
        )

        assertEquals("1,2\n", result.output)
    }

    @Test
    fun `rejects qualified access to private names`() {
        val loaded = load(
            mapOf(
                "a" to """
                    namespace a

                    private let secret: Int = 1
                """.trimIndent(),
                "app" to """
                    namespace app

                    using a.*

                    def main(): Unit @io = println("${'$'}{a.secret}")
                """.trimIndent(),
            ),
            "app",
        )

        assertTrue(
            loaded.diagnostics.flatMap { it.diagnostics }.any { it.message.contains("private name 'secret' is not accessible here") },
            loaded.diagnostics.flatMap { it.diagnostics }.joinToString("\n") { it.message },
        )
    }

    @Test
    fun `reports runtime errors in dependency modules`() {
        val loaded = load(
            mapOf(
                "a" to """
                    namespace a

                    def boom(): Int = 1 / 0
                """.trimIndent(),
                "app" to """
                    namespace app

                    using a.boom

                    def main(): Unit @io = println("${'$'}{boom()}")
                """.trimIndent(),
            ),
            "app",
        )
        assertTrue(
            !loaded.hasErrors,
            loaded.diagnostics.flatMap { it.diagnostics }.joinToString("\n") { it.message },
        )
        val error = TestPlatform.runExpectingError(loaded)
        assertEquals("Division by zero", error.message)
        val source = loaded.sourceOf(error.span)
        assertEquals("a.nat", source?.path)
        assertEquals(3, error.span?.let { source?.position(it.start)?.line })
    }

    @Test
    fun `matches qualified constructors`() {
        val result = run(
            mapOf(
                "a" to """
                    namespace a

                    enum Color {
                      case Red
                      case Blue
                    }

                    enum Box[A] {
                      case Wrap(value: A)
                    }
                """.trimIndent(),
                "app" to """
                    namespace app

                    using a.*

                    def main(): Unit @io = {
                      let color = match (a.Red) {
                        case a.Red -> "red"
                        case a.Blue -> "blue"
                      }
                      println(color)
                      let value = match (a.Wrap(7)) {
                        case a.Wrap(inner) -> inner
                      }
                      println("${'$'}{value}")
                    }
                """.trimIndent(),
            ),
            "app",
        )

        assertEquals("red\n7\n", result.output)
    }

    @Test
    fun `inherits imported classes traits objects and exposes`() {
        val result = run(
            mapOf(
                "lib" to """
                    namespace lib

                    open class Base(let value: Int) {
                      open def label(): String = "base:${'$'}{value}"
                    }

                    trait Greeter {
                      def greet(): String = "hello"
                    }

                    object Config {
                      let name: String = "lib"
                    }

                    trait Show[A] {
                      def show(value: A): String
                    }

                    expose Prefixed(prefix: String): Show[Int] {
                      def show(value: Int): String = prefix + "${'$'}{value}"
                    }

                    def twice(x: => Int): Int = x + x
                """.trimIndent(),
                "app" to """
                    namespace app

                    using lib.{Base, Greeter, Config, Show, Prefixed, twice}

                    class Child(value: Int) :: Base(value) {
                      override def label(): String = "child:" + super.label()

                      def doubled(): Int = value * 2
                    }

                    class Silent() :: Greeter { }

                    def render(value: Int, show: Show[Int]): String = show.show(value)

                    def noisy(): Int = {
                      println("noisy")
                      1
                    }

                    def main(): Unit @io = {
                      println(Child(3).label())
                      println("${'$'}{Child(4).doubled()}")
                      println(Silent().greet())
                      println(Config.name)
                      println(render(7, Prefixed("#")))
                      println("${'$'}{twice(noisy())}")
                    }
                """.trimIndent(),
            ),
            "app",
        )

        assertEquals("child:base:3\n8\nhello\nlib\n#7\nnoisy\nnoisy\n2\n", result.output)
    }

    @Test
    fun `reports dependency initialization errors at their module`() {
        val loaded = load(
            mapOf(
                "lib" to """
                    namespace lib

                    let crash: Int = 1 / 0
                """.trimIndent(),
                "app" to """
                    namespace app

                    using lib.crash

                    def main(): Unit @io = println("${'$'}{crash}")
                """.trimIndent(),
            ),
            "app",
        )
        assertTrue(
            !loaded.hasErrors,
            loaded.diagnostics.flatMap { it.diagnostics }.joinToString("\n") { it.message },
        )
        val error = TestPlatform.runExpectingError(loaded)
        assertEquals("Division by zero", error.message)
        val source = loaded.sourceOf(error.span)
        assertEquals("lib.nat", source?.path)
        assertEquals(3, error.span?.let { source?.position(it.start)?.line })
    }

    @Test
    fun `propagates inferred effects from imported declarations`() {
        val loaded = load(
            mapOf(
                "lib" to """
                    namespace lib

                    effect Ask {
                      def ask(): Int
                    }

                    def fetch(): Int = ask()

                    class Loader() {
                      def load(): Int = ask()
                    }
                """.trimIndent(),
                "app" to """
                    namespace app

                    using lib.{fetch, Loader}

                    def main(): Unit @io = {
                      let first = fetch()
                      let loader = Loader()
                      let second = loader.load()
                      println("done")
                    }
                """.trimIndent(),
            ),
            "app",
        )

        val messages = loaded.diagnostics.flatMap { it.diagnostics }.map { it.message }
        assertTrue(messages.any { it.contains("Unhandled effect 'Ask'") }, messages.joinToString("\n"))
    }

    @Test
    fun `reports imported inferred exception payloads`() {
        val loaded = load(
            mapOf(
                "lib" to """
                    namespace lib

                    def parse(text: String): Int @exn = throw "bad input: " + text
                """.trimIndent(),
                "app" to """
                    namespace app

                    using lib.parse

                    def code(): Int = catch { parse("1") } with { error -> error + 1 }

                    def main(): Unit @io = println("done")
                """.trimIndent(),
            ),
            "app",
        )

        val messages = loaded.diagnostics.flatMap { it.diagnostics }.map { it.message }
        assertTrue(messages.any { it.contains("Expected String, found Int") }, messages.joinToString("\n"))
    }

    @Test
    fun `runs with imported inferred exception payloads`() {
        val result = run(
            mapOf(
                "lib" to """
                    namespace lib

                    def parse(text: String): Nothing @exn = throw "bad input: " + text
                """.trimIndent(),
                "app" to """
                    namespace app

                    using lib.parse

                    def recover(): String = catch { parse("1") } with { error -> error }

                    def main(): Unit @io = println(recover())
                """.trimIndent(),
            ),
            "app",
        )

        assertEquals("bad input: 1\n", result.output)
    }

    @Test
    fun `reports missing modules`() {
        val loaded = load(
            mapOf(
                "app" to """
                    namespace app

                    using missing.helper

                    def main(): Unit @io = println("done")
                """.trimIndent(),
            ),
            "app",
        )

        assertTrue(loaded.hasErrors)
        val messages = loaded.diagnostics.flatMap { it.diagnostics }.map { it.message }
        assertTrue(messages.any { it.contains("Module 'missing' not found") }, messages.joinToString("\n"))
    }

    @Test
    fun `reports missing transitive modules at the importing module`() {
        val loaded = load(
            mapOf(
                "lib" to """
                    namespace lib

                    using missing.helper

                    def helper(): Int = 1
                """.trimIndent(),
                "app" to """
                    namespace app

                    using lib.helper

                    def main(): Unit @io = println("${'$'}{helper()}")
                """.trimIndent(),
            ),
            "app",
        )

        assertTrue(loaded.hasErrors)
        val group = loaded.diagnostics.firstOrNull { it.source.path == "lib.nat" }
        assertTrue(group != null && group.diagnostics.any { it.message.contains("Module 'missing' not found") },
                   loaded.diagnostics.joinToString("\n") { it.source.path + ": " + it.diagnostics.joinToString("; ") { d -> d.message } })
    }

    private fun load(sources: Map<String, String>, rootNamespace: String): Frontend.LoadResult =
        TestPlatform.load(sources, rootNamespace)

    private fun run(sources: Map<String, String>, rootNamespace: String): TestPlatform.Run =
        TestPlatform.runModule(sources, rootNamespace)
}
