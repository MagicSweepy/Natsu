package dev.natsu.type

import dev.natsu.core.CoreDumper
import dev.natsu.core.CoreProgram
import dev.natsu.test.TestPlatform
import dev.natsu.type.TConst
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InlineClassTest {
    private fun assertBackendsAgree(text: String, expected: String) {
        val interpreted = TestPlatform.run(text)
        val compiled = TestPlatform.runJvm(text)
        assertTrue(interpreted.error == null, interpreted.error?.message)
        assertTrue(compiled.error == null, compiled.error?.message)
        assertEquals(expected, interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `inline class is erased to its field and accessed through the field`() {
        val text = """
            namespace app

            inline class UserId(let id: Int)

            def main(): Unit @io = {
              let user = UserId(41)
              println("${'$'}{user.id + 1}")
            }
        """.trimIndent()
        assertBackendsAgree(text, "42\n")

        val program = TestPlatform.lower(text)
        assertTrue(program.classes.none { it.name.endsWith("#UserId") }, "inline class must not be emitted as a CClass")
    }

    @Test
    fun `inline class methods operators fields and sibling calls work unboxed`() {
        val text = """
            namespace app

            inline class UserId(let id: Int) {
              self =>

              def doubled(): Int = id * 2

              def quadrupled(): Int = doubled() * 2

              def plusOne(): UserId = UserId(id + 1)

              operator def +(other: UserId): UserId = UserId(id + other.id)

              def raw(): Int = self.id

              inline def inlineDoubled(): Int = id * 2

              infix def combine(other: Int): Int = id + other
            }

            def identity(value: UserId): UserId = value

            def consume(value: UserId): Int = value.id + 1

            def use(f: (UserId) -> Int, value: UserId): Int = f(value)

            def main(): Unit @io = {
              let a = UserId(10)
              let b = UserId(5)
              let c = a + b
              let f = (x: UserId) => x.id + 1
              println("${'$'}{c.id} ${'$'}{c.doubled()} ${'$'}{c.quadrupled()} ${'$'}{a.plusOne().id} ${'$'}{a.raw()} ${'$'}{consume(UserId(7))} ${'$'}{identity(a).id} ${'$'}{use(f, a)} ${'$'}{a.inlineDoubled()} ${'$'}{a combine 5}")
            }
        """.trimIndent()
        assertBackendsAgree(text, "15 30 60 11 10 8 10 11 20 15\n")

        val program = TestPlatform.lower(text)
        assertTrue(program.classes.none { it.name.endsWith("#UserId") })
        assertTrue(program.functions.any { it.name.startsWith("app#__inline_") })
    }

    @Test
    fun `inline class is imported across modules`() {
        val sources = mapOf(
            "lib" to """
                namespace lib

                inline class UserId(let id: Int) {
                  def next(): UserId = UserId(id + 1)
                }
            """.trimIndent(),
            "app" to """
                namespace app

                using lib.{UserId}

                def main(): Unit @io = {
                  let u = UserId(4)
                  println("${'$'}{u.id} ${'$'}{u.next().id}")
                }
            """.trimIndent(),
        )
        val interpreted = TestPlatform.runModule(sources, "app")
        val compiled = TestPlatform.runJvmModule(sources, "app")
        assertEquals("4 5\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)

        val loaded = TestPlatform.load(sources, "app")
        assertTrue(loaded.program.classes.none { it.name.endsWith("#UserId") })
        assertTrue(loaded.program.functions.any { it.name.startsWith("lib#__inline_") })
    }

    @Test
    fun `inline class works in class fields methods and generic functions`() {
        val text = """
            namespace app

            inline class UserId(let id: Int)

            class Holder(let user: UserId) {
              def value(): Int = user.id
              def getUser(): UserId = user
            }

            def identity[T](x: T): T = x

            def main(): Unit @io = {
              let u = UserId(9)
              let h = Holder(u)
              let g = identity(u)
              println("${'$'}{h.value()} ${'$'}{h.getUser().id} ${'$'}{g.id}")
            }
        """.trimIndent()
        assertBackendsAgree(text, "9 9 9\n")
    }

    @Test
    fun `inline class works with a local generic enum`() {
        val text = """
            namespace app

            inline class UserId(let id: Int)

            enum Box[A] {
              self =>
              case Wrap(value: A)
              def get(): A = match (self) {
                case Wrap(value) -> value
              }
            }

            def make[A](x: A): Box[A] = Wrap(x)

            def main(): Unit @io = {
              let b = make(UserId(7))
              println("${'$'}{b.get().id}")
            }
        """.trimIndent()
        assertBackendsAgree(text, "7\n")
    }

    @Test
    fun `inline object and expose modifiers are accepted`() {
        val text = """
            namespace app

            trait Show[A] {
              def show(value: A): String
            }

            inline object Config {
              self =>
              def answer(): Int = 42
              def doubled(): Int = answer() * 2
              def viaSelf(): Int = self.answer() + 1
            }

            inline expose IntShow: Show[Int] {
              def show(value: Int): String = "${'$'}value"
            }

            def use(show: Show[Int]): String = show.show(7)

            def read(config: Config): Int = config.answer() + 1

            def main(): Unit @io = println("${'$'}{Config.answer()} ${'$'}{Config.doubled()} ${'$'}{Config.viaSelf()} ${'$'}{read(Config)} ${'$'}{use(IntShow)}")
        """.trimIndent()
        assertBackendsAgree(text, "42 84 43 43 7\n")

        val program = TestPlatform.lower(text)
        assertTrue(program.objects.none { it.name.endsWith("#Config") }, "inline object must not be emitted as a CObject")
        assertTrue(program.functions.any { it.name.startsWith("app#__inline_object_") })
        assertEquals(TConst("Unit"), program.functions.first { it.name == "app#read" }.params.single().type)
    }

    private fun functionDump(program: CoreProgram, name: String): String {
        val dump = CoreDumper().dump(program)
        val marker = "  def $name"
        val start = dump.indexOf(marker)
        assertTrue(start >= 0, dump)
        val next = Regex("(?m)^  (?:def|class|trait|enum|effect|object|expose|value) ")
            .find(dump, start + marker.length)?.range?.first ?: dump.length
        return dump.substring(start, next)
    }

    @Test
    fun `inline expose dispatches direct calls statically and boxes at trait boundaries`() {
        val text = """
            namespace app

            trait Show[A] {
              def show(value: A): String
            }

            inline expose IntShow: Show[Int] {
              def show(value: Int): String = "${'$'}value"
            }

            def render(show: Show[Int], value: Int): String = show.show(value)

            def main(): Unit @io = {
              println(IntShow.show(1))
              let boxed: Show[Int] = IntShow
              println(boxed.show(2))
              println(render(IntShow, 3))
            }
        """.trimIndent()
        assertBackendsAgree(text, "1\n2\n3\n")

        val program = TestPlatform.lower(text)
        assertTrue(program.exposes.any { it.name == "app#IntShow" }, "boxed expose dictionary should be emitted")
        assertTrue(program.functions.any { it.name.startsWith("app#__inline_expose_") })
        val mainDump = functionDump(program, "app#main")
        assertTrue(mainDump.contains("app#__inline_expose_"), mainDump)
    }

    @Test
    fun `inline expose is imported across modules with static direct calls`() {
        val sources = mapOf(
            "lib" to """
                namespace lib

                trait Show[A] {
                  def show(value: A): String
                }

                inline expose IntShow: Show[Int] {
                  def show(value: Int): String = "${'$'}value"
                }
            """.trimIndent(),
            "app" to """
                namespace app

                using lib.{Show, IntShow}

                def render(show: Show[Int], value: Int): String = show.show(value)

                def main(): Unit @io = println("${'$'}{IntShow.show(1)} ${'$'}{render(IntShow, 2)}")
            """.trimIndent(),
        )
        val interpreted = TestPlatform.runModule(sources, "app")
        val compiled = TestPlatform.runJvmModule(sources, "app")
        assertEquals("1 2\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)

        val loaded = TestPlatform.load(sources, "app")
        assertTrue(loaded.program.functions.any { it.name.startsWith("lib#__inline_expose_") })
    }

    @Test
    fun `inline object is imported across modules`() {
        val sources = mapOf(
            "lib" to """
                namespace lib

                inline object Config {
                  def answer(): Int = 42
                }
            """.trimIndent(),
            "app" to """
                namespace app

                using lib.{Config}

                def read(config: Config): Int = config.answer()

                def main(): Unit @io = println("${'$'}{Config.answer()} ${'$'}{read(Config)}")
            """.trimIndent(),
        )
        val interpreted = TestPlatform.runModule(sources, "app")
        val compiled = TestPlatform.runJvmModule(sources, "app")
        assertEquals("42 42\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `inline expose rejects parameters and fields`() {
        val withParameters = TestPlatform.check(
            """
            namespace app

            trait Show[A] {
              def show(value: A): String
            }

            inline expose IntShow(prefix: String): Show[Int] {
              def show(value: Int): String = prefix + value
            }
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(withParameters.diagnostics, "Inline exposes cannot have parameter lists or parameters")

        val withField = TestPlatform.check(
            """
            namespace app

            trait Show[A] {
              def show(value: A): String
            }

            inline expose IntShow: Show[Int] {
              let prefix: String = ""
              def show(value: Int): String = "${'$'}value"
            }
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(withField.diagnostics, "Inline exposes cannot have fields")
    }

    @Test
    fun `inline expose target comparison is rejected`() {
        val checked = TestPlatform.check(
            """
            namespace app

            trait Show[A] {
              def show(value: A): String
            }

            inline expose IntShow: Show[Int] {
              def show(value: Int): String = "${'$'}value"
            }

            def same(): Bool = IntShow == IntShow

            def ordered(): Bool = IntShow < IntShow
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(checked.diagnostics, "Inline expose targets cannot be compared for equality")
        TestPlatform.assertDiagnostic(checked.diagnostics, "Inline expose targets cannot be compared")
    }

    @Test
    fun `inline object comparison is rejected`() {
        val checked = TestPlatform.check(
            """
            namespace app

            inline object Config {}

            def same(): Bool = Config == Config

            def ordered(): Bool = Config < Config
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(checked.diagnostics, "Inline object values cannot be compared for equality")
        TestPlatform.assertDiagnostic(checked.diagnostics, "Inline object values cannot be compared")
    }

    @Test
    fun `inline object cannot have backing fields`() {
        val checked = TestPlatform.check(
            """
            namespace app

            inline object Config {
              let value: Int = 1
            }
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(checked.diagnostics, "Inline objects cannot have fields")
    }

    @Test
    fun `inline class shape is validated`() {
        val checked = TestPlatform.check(
            """
            namespace app

            inline class Bad(let a: Int, let b: Int)
            """.trimIndent(),
        )
        TestPlatform.assertDiagnostic(checked.diagnostics, "exactly one field constructor parameter")
    }
}
