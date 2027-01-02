package dev.natsu.backend

import dev.natsu.backend.runtime.NatsuRuntimeException
import dev.natsu.test.TestPlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class JvmBackendTest {
    private fun assertBackendsAgree(text: String, input: String = "") {
        val interpreted = TestPlatform.run(text, input)
        val compiled = TestPlatform.runJvm(text, input)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `runs the hello world example`() {
        TestPlatform.assertOutput(TestPlatform.runJvmExample("helloworld"), "Hello, World\n")
    }

    @Test
    fun `runs functions arithmetic and matches`() {
        assertBackendsAgree(
            """
            namespace demo

            def factorial(n: Int): Int = if (n <= 1) 1 else n * factorial(n - 1)

            def classify(value: Int): String =
              match (value) {
                case 0 -> "zero"
                case n if n < 0 -> "negative"
                default -> "positive"
              }

            def main(): Unit @io = {
              println("${'$'}{factorial(5)}")
              println("${'$'}{classify(-2)} ${'$'}{classify(0)} ${'$'}{classify(7)}")
              let pair = (1, "a")
              let (left, right) = pair
              println("${'$'}left-${'$'}right")
              println("${'$'}{3.5 * 2.0}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs classes inheritance and traits`() {
        assertBackendsAgree(
            """
            namespace demo

            trait Greeter {
              def greet(name: String): String = "hello ${'$'}name"
            }

            open class Base(let x: Int) {
              open def describe(): String = "base ${'$'}x"
            }

            class Child(x: Int, let y: Int) :: Base(x), Greeter {
              override def describe(): String = super.describe() + " child ${'$'}y"
            }

            def main(): Unit @io = {
              let child = Child(1, 2)
              println(child.describe())
              let greeter: Greeter = child
              println(greeter.greet("natsu"))
              println("${'$'}{child.x}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs enums and constructor patterns`() {
        assertBackendsAgree(
            """
            namespace demo

            enum Shape {
              case Circle(radius: Int)
              case Square(side: Int)
              case Empty
            }

            def area(shape: Shape): Int =
              match (shape) {
                case Circle(radius) -> radius * radius
                case Square(side) -> side * side
                case Empty -> 0
              }

            def main(): Unit @io = {
              println("${'$'}{area(Circle(2))} ${'$'}{area(Square(3))} ${'$'}{area(Empty)}")
              println("${'$'}{Circle(2)} ${'$'}{Empty}")
              println("${'$'}{Circle(2) == Circle(2)} ${'$'}{Circle(2) == Empty}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs multi-module programs`() {
        val sources = TestPlatform.sources(
            "app.util" to """
                namespace app.util

                enum Color {
                  case Red
                  case Blue
                }

                open class Box(let value: Int) {
                  open def doubled(): Int = value * 2
                }

                class FancyBox(value: Int) :: Box(value) {
                  override def doubled(): Int = super.doubled() + 1
                }

                def add(a: Int, b: Int): Int = a + b
            """.trimIndent(),
            "app.main" to """
                namespace app.main

                using app.util.*

                def main(): Unit @io = {
                  println("${'$'}{add(1, 2)}")
                  println("${'$'}{Red}")
                  let box = FancyBox(5)
                  println("${'$'}{box.doubled()}")
                }
            """.trimIndent(),
        )
        val interpreted = TestPlatform.runModule(sources, "app.main")
        val compiled = TestPlatform.runJvmModule(sources, "app.main")
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `calls methods on computed receivers`() {
        assertBackendsAgree(
            """
            namespace demo

            class Point(let x: Int, let y: Int) {
              def sum(): Int = x + y
            }

            def make(): Point = Point(10, 20)

            def main(): Unit @io = {
              println("${'$'}{Point(1, 2).sum()}")
              println("${'$'}{make().sum()}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs programs without a namespace`() {
        assertBackendsAgree(
            """
            def main(): Unit @io = {
              println("plain")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs top-level values`() {
        assertBackendsAgree(
            """
            namespace demo

            let greeting: String = "hello"
            let (first, second) = (1, 2)

            def message(): String = "${'$'}greeting world"

            def main(): Unit @io = {
              println(message())
              println("${'$'}{first + second}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `reads standard input`() {
        TestPlatform.assertOutput(
            TestPlatform.runJvm(
                """
                namespace demo

                def main(): Unit @io = {
                  let name = readln()
                  println("hi ${'$'}name")
                }
                """.trimIndent(),
                input = "Natsu\n",
            ),
            "hi Natsu\n",
        )
    }

    @Test
    fun `runs the effect example`() {
        TestPlatform.assertOutput(TestPlatform.runJvmExample("effect"), "Hello, Natsu\n")
    }

    @Test
    fun `runs effectful functions and nested handlers`() {
        assertBackendsAgree(
            """
            namespace demo

            effect ask {
              def ask(): Int
            }

            effect tell {
              def tell(): Unit
            }

            def answer(): Int @ask = ask() + 1

            def nested(): Int =
              handle {
                handle {
                  answer()
                } with {
                  ask() -> {
                    tell()
                    resume(41)
                  }
                }
              } with {
                tell() -> resume(())
              }

            def main(): Unit @io = {
              let direct = handle {
                answer()
              } with {
                ask() -> resume(41)
              }
              println("${'$'}direct")
              println("${'$'}{nested()}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs multi-shot handlers`() {
        assertBackendsAgree(
            """
            namespace demo

            effect ask {
              def ask(): Int
            }

            def answer(): Int =
              handle {
                ask() + 1
              } with {
                ask() -> resume(1) + resume(2)
              }

            def main(): Unit @io = println("${'$'}{answer()}")
            """.trimIndent(),
            input = "",
        )
    }

    @Test
    fun `runs state handlers and isolates multi-shot state`() {
        assertBackendsAgree(
            """
            namespace demo

            effect ask {
              def ask(): Int
            }

            def countTo(): Int = {
              let count by state(initial = 0)
              count = count + 1
              count
            }

            def counter(): Int = {
              let count by state(initial = 0)
              count = count + 1
              let answer = ask()
              count = count + 1
              count
            }

            def run(): Int =
              handle {
                counter()
              } with {
                ask() -> resume(1) + resume(2)
              }

            def main(): Unit @io = {
              println("${'$'}{countTo()}")
              println("${'$'}{run()}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `threads state writes from handler clauses`() {
        val source = """
            namespace demo

            effect ping {
              def ping(): Unit
            }

            def run(): String = {
              let log by state(initial = "")
              handle { ping() } with {
                ping() -> {
                  log = log + "hi"
                  resume(())
                }
              }
              log
            }

            def main(): Unit @io = println(run())
            """.trimIndent()
        val interpreted = TestPlatform.run(source)
        val compiled = TestPlatform.runJvm(source)
        assertEquals("hi\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `catches throws and resumes effectful actions`() {
        assertBackendsAgree(
            """
            namespace demo

            effect choose {
              def choose(): Int
            }

            def risky(): Int = throw "boom"

            def recovered(): Int =
              handle {
                catch {
                  if (choose() == 0) throw "zero" else 5
                } with {
                  message -> 9
                }
              } with {
                choose() -> resume(0) + resume(1)
              }

            def main(): Unit @io = {
              let value = catch {
                risky()
              } with {
                message -> {
                  println("caught ${'$'}message")
                  7
                }
              }
              println("${'$'}value")
              println("${'$'}{recovered()}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs effects in class methods`() {
        assertBackendsAgree(
            """
            namespace demo

            effect ask {
              def ask(): Int
            }

            class Box(let value: Int) {
              def doubled(): Int =
                handle {
                  ask()
                } with {
                  ask() -> resume(value * 2)
                }

              def get(): Int @ask = ask() + value
            }

            def main(): Unit @io = {
              let box = Box(21)
              println("${'$'}{box.doubled()}")
              let value = handle {
                box.get()
              } with {
                ask() -> resume(20)
              }
              println("${'$'}value")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs lambdas and function values`() {
        assertBackendsAgree(
            """
            namespace demo

            def add(a: Int, b: Int): Int = a + b

            def apply2(f: (Int, Int) -> Int): Int = f(1, 2)

            class Box(let value: Int) {
              def make(): (Int) -> Int = (x: Int) => x + value
            }

            def main(): Unit @io = {
              let doubled = (x: Int) => x * 2
              println("${'$'}{doubled(21)}")
              let base = 10
              let addBase = (x: Int) => x + base
              println("${'$'}{addBase(5)}")
              println("${'$'}{apply2(add)}")
              let box = Box(10)
              println("${'$'}{box.make()(5)}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs effectful lambdas`() {
        assertBackendsAgree(
            """
            namespace demo

            effect ask {
              def ask(): Int
            }

            def use(f: () -> Int @ask): Int @ask = f()

            def main(): Unit @io = {
              let value = handle {
                use(() => ask() + 1)
              } with {
                ask() -> resume(41)
              }
              println("${'$'}value")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs method and top-level function values`() {
        assertBackendsAgree(
            """
            namespace demo

            let inc: (Int) -> Int = (x) => x + 1

            class C {
              def add(a: Int, b: Int): Int = a + b
            }

            class User(let name: String)

            def main(): Unit @io = {
              let f = C().add
              println("${'$'}{f(1, 2)}")
              println("${'$'}{inc(1)}")
              let make = User
              println("${'$'}{make("natsu").name}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `adapts returned function values across effect abi`() {
        val source = """
            namespace demo

            effect tick {
              def tick(): Unit
            }

            def inc(value: Int): Int @pure = value + 1

            def twice(value: Int): Int @pure = value * 2

            def ticked(value: Int): Int @tick = {
              tick()
              value + 1
            }

            def compose[A, B, C, E](f: (B) -> C @E, g: (A) -> B @E): (A) -> C @E =
              (value) => f(g(value))

            def applyGeneric[A, E](f: (A) -> A @E, value: A): A @E = f(value)

            def main(): Unit @io = {
              let composed = compose(inc, twice)
              println("${'$'}{composed(3)}")
              let mapped = handle {
                let step = compose(ticked, ticked)
                step(1)
              } with {
                tick() -> resume(())
              }
              println("${'$'}{mapped}")
              let applyPure: ((Int) -> Int, Int) -> Int = applyGeneric
              println("${'$'}{applyPure(inc, 3)}")
              let applied = handle {
                let applyTicked: ((Int) -> Int @tick, Int) -> Int @tick = applyGeneric
                applyTicked(ticked, 4)
              } with {
                tick() -> resume(())
              }
              println("${'$'}{applied}")
            }
            """.trimIndent()
        assertBackendsAgree(source)
        TestPlatform.assertOutput(TestPlatform.run(source), "7\n3\n4\n5\n")
    }

    @Test
    fun `runs by-name parameters`() {
        assertBackendsAgree(
            """
            namespace demo

            def twice(input: => Int): Int = input + input

            class Bumper {
              def twice(input: => Int): Int = input + input
            }

            class Holder(let value: => Int) {
              def get(): Int = value
            }

            def first(value: => Int, other: => Int): Int = value

            def main(): Unit @io = {
              println("${'$'}{twice(3)}")
              println("${'$'}{first(1, panic("boom"))}")
              println("${'$'}{Bumper().twice(3)}")
              println("${'$'}{Holder(4).get()}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs tailrec loops`() {
        assertBackendsAgree(
            """
            namespace demo

            effect tick {
              def tick(): Unit
            }

            tailrec def sum(n: Int, acc: Int): Int =
              if (n <= 0) acc else sum(n - 1, acc + n)

            tailrec def loop(n: Int, acc: Int): Int @tick =
              if (n <= 0) {
                tick()
                acc
              } else {
                loop(n - 1, acc + 1)
              }

            def main(): Unit @io = {
              println("${'$'}{sum(1000000, 0)}")
              let value = handle {
                loop(100000, 0)
              } with {
                tick() -> resume(())
              }
              println("${'$'}value")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs local functions`() {
        assertBackendsAgree(
            """
            namespace demo

            def main(): Unit @io = {
              let base = 10
              def fact(n: Int): Int = if (n <= 1) 1 else n * fact(n - 1)
              def loop(n: Int, acc: Int): Int = if (n <= 0) acc else loop(n - 1, acc + n)
              def shift(n: Int): Int = n + base
              println("${'$'}{fact(5)}")
              println("${'$'}{loop(1000, 0)}")
              println("${'$'}{shift(1)}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs deep effect recursion`() {
        assertBackendsAgree(
            """
            namespace demo

            effect ask {
              def ask(): Int
            }

            def loop(n: Int): Int @ask =
              if (n <= 0) ask() else loop(n - 1) + 1

            def main(): Unit @io = {
              let value = handle {
                loop(100000)
              } with {
                ask() -> resume(0)
              }
              println("${'$'}value")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `dispatches abstract class and trait methods`() {
        assertBackendsAgree(
            """
            namespace demo

            trait Named {
              def name(): String = "shape"
            }

            abstract class Shape {
              abstract def area(): Double
            }

            class Square(let side: Double) :: Shape, Named {
              override def area(): Double = side * side
            }

            def main(): Unit @io = {
              let shape: Shape = Square(2.0)
              println("${'$'}{shape.area()}")
              let named: Named = Square(3.0)
              println("${'$'}{named.name()}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs mutually recursive functions`() {
        assertBackendsAgree(
            """
            namespace demo

            def even(n: Int): Bool @pure = if (n == 0) true else odd(n - 1)

            def odd(n: Int): Bool @pure = if (n == 0) false else even(n - 1)

            def main(): Unit @io = println("${'$'}{even(100000)}")
            """.trimIndent(),
        )
    }

    @Test
    fun `runs deep recursive methods`() {
        assertBackendsAgree(
            """
            namespace demo

            class Counter {
              def count(n: Int): Int = if (n == 0) 0 else 1 + count(n - 1)
            }

            def main(): Unit @io = println("${'$'}{Counter().count(100000)}")
            """.trimIndent(),
        )
    }

    @Test
    fun `runs tailrec methods and local functions`() {
        assertBackendsAgree(
            """
            namespace demo

            class Counter {
              tailrec def count(n: Int): Int = if (n == 0) 0 else count(n - 1)
            }

            def main(): Unit @io = {
              tailrec def loop(n: Int): Int = if (n == 0) 0 else loop(n - 1)
              println("${'$'}{Counter().count(1000000)}")
              println("${'$'}{loop(1000000)}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs deep non-tail recursion`() {
        assertBackendsAgree(
            """
            namespace demo

            def count(n: Int): Int = if (n == 0) 0 else 1 + count(n - 1)

            def main(): Unit @io = println("${'$'}{count(100000)}")
            """.trimIndent(),
        )
    }

    @Test
    fun `keeps branch scopes and nested local tailrec captures sound`() {
        val source = """
            namespace demo

            enum Box {
              case BoxFull(value: Int)
              case BoxEmpty
            }

            def parse(value: Int): Box = {
              let sign = if (value < 0) -1 else 1
              tailrec def loop(n: Int, acc: Int): Box =
                if (n == 0) BoxFull(acc * sign)
                else loop(n - 1, acc + n)
              loop(3, 0)
            }

            def choose(pair: (Int, Int), flag: Bool): Int =
              match (pair) {
                case (left, right) ->
                  if (flag) {
                    let x = left + right
                    let g = () => x
                    g()
                  } else {
                    let y = left - right
                    let h = () => y
                    h()
                  }
              }

            def branchNonTail(pair: (Int, Int), flag: Bool): Int =
              match (pair) {
                case (n, acc) ->
                  if (n <= 0) acc
                  else if (flag) {
                    let x = n + acc
                    let next = branchNonTail((n - 1, acc + 1), flag)
                    next + x
                  } else {
                    let y = n - acc
                    let next = branchNonTail((n - 1, acc + 1), flag)
                    next + y
                  }
              }

            def main(): Unit @io = {
              println("${'$'}{parse(2)}")
              println("${'$'}{choose((5, 2), true)} ${'$'}{choose((5, 2), false)}")
              println("${'$'}{branchNonTail((3, 0), true)} ${'$'}{branchNonTail((3, 0), false)}")
            }
        """.trimIndent()
        assertBackendsAgree(source)
        TestPlatform.assertOutput(TestPlatform.run(source), "BoxFull(6)\n7 3\n12 6\n")
    }

    @Test
    fun `runs primitive arithmetic fast paths`() {
        assertBackendsAgree(
            """
            namespace demo

            def main(): Unit @io = {
              println("${'$'}{1 + 2}")
              println("${'$'}{7 - 10}")
              println("${'$'}{6 * 7}")
              println("${'$'}{7 / 2}")
              println("${'$'}{7 % 2}")
              println("${'$'}{2.5 * 4.0}")
              println("${'$'}{1.5 < 2.5}")
              println("${'$'}{6 <= 6}")
              println("${'$'}{6 == 6}")
              println("${'$'}{6 != 6}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `reports runtime spans in the owning module`() {
        val loaded = TestPlatform.load(
            mapOf(
                "lib" to """
                    namespace lib

                    def boom(): Int @io = panic("boom")
                """.trimIndent(),
                "app" to """
                    namespace app

                    using lib.boom

                    def main(): Unit @io = println("${'$'}{boom()}")
                """.trimIndent(),
            ),
            "app",
        )
        val error = assertFailsWith<NatsuRuntimeException> {
            JvmBackend(loaded.program).run(loaded.rootMain)
        }
        assertEquals("lib", error.module)
        assertEquals("lib.nat", loaded.modules.firstOrNull { it.namespace == error.module }?.source?.path)
    }

    @Test
    fun `reports panic source spans`() {
        val program = TestPlatform.lower(
            """
            namespace demo

            def main(): Unit @io = {
              panic("boom")
            }
            """.trimIndent(),
        )
        val error = assertFailsWith<NatsuRuntimeException> { JvmBackend(program).run(null) }
        assertTrue(error.start > 0)
        assertTrue(error.end > error.start)
    }

    @Test
    fun `resolves a companion declared after its class`() {
        assertBackendsAgree(
            """
            namespace demo

            class User(let name: String) {
              def describe(): String = User.prefix() + name
            }

            object User {
              def prefix(): String = "user:"
              def describe2(user: User): String = user.describe()
            }

            def main(): Unit @io = println(User("x").describe() + User.describe2(User("y")))
            """.trimIndent(),
        )
    }

    @Test
    fun `cross accesses companion object and class`() {
        assertBackendsAgree(
            """
            namespace demo

            object User {
              def prefix(): String = "user:"
              def make(name: String): User = User(name)
            }

            class User(let name: String) {
              let label: String = User.prefix() + name
              def describe(): String = User.prefix() + name
            }

            def main(): Unit @io = {
              let user = User.make("natsu")
              println(user.describe())
              println(user.label)
              println(User.make("x").name)
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs local expose dictionaries`() {
        assertBackendsAgree(
            """
            namespace demo

            trait Show {
              def show(): String
            }

            def render(show: Show): String = show.show()

            def main(): Unit @io = {
              let prefix = "local"
              expose LocalShow: Show {
                def show(): String = prefix
              }
              println(render(LocalShow))
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs expose dictionaries and factories`() {
        assertBackendsAgree(
            """
            namespace demo

            trait Show[A] {
              def show(value: A): String
            }

            expose IntShow: Show[Int] {
              def show(value: Int): String = "int:${'$'}{value}"
            }

            expose wrap[A](inner: Show[A]): Show[A] {
              def show(value: A): String = inner.show(value)
            }

            def main(): Unit @io = {
              println(IntShow.show(2))
              let wrapped: Show[Int] = wrap(IntShow)
              println(wrapped.show(3))
              let factory = wrap
              println(factory(IntShow).show(4))
              let suffix = "!"
              expose LocalWrap[A](inner: Show[A]): Show[A] {
                def show(value: A): String = inner.show(value) + suffix
              }
              println(LocalWrap(IntShow).show(5))
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs local objects`() {
        assertBackendsAgree(
            """
            namespace demo

            open class Base(let value: Int) {
              open def label(): String @pure = "base:${'$'}{value}"
            }

            def make(n: Int): String @pure = {
              object Local :: Base(n) {
                let doubled: Int = n * 2
                override def label(): String @pure = "local:${'$'}{doubled}:" + super.label()
              }
              Local.label()
            }

            def main(): Unit @io = println(make(4))
            """.trimIndent(),
        )
    }

    @Test
    fun `runs objects and companion members`() {
        assertBackendsAgree(
            """
            namespace demo

            trait Named {
              def name(): String = "natsu"
            }

            class User(let name: String)

            object User {
              let count: Int = 1
              def anonymous(): User = User("anonymous")
              def total(): Int = count + 1
            }

            object Config :: Named {
              let value: Int = 1
            }

            open class Base(let x: Int)

            object Parented :: Base(3)

            def main(): Unit @io = {
              println("${'$'}{User.anonymous()}")
              println("${'$'}{User.total()}")
              println("${'$'}{Config.name()}")
              println("${'$'}{Config.value}")
              println("${'$'}{Parented.x}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `evaluates lazy bindings and fields once`() {
        assertBackendsAgree(
            """
            namespace demo

            lazy let top: Int = {
              println("top")
              40
            }

            open class Holder() {
              lazy let value: Int = {
                println("field")
                7
              }
            }

            def local(): Int = {
              lazy let cached = {
                println("local")
                1
              }
              cached + cached
            }

            def main(): Unit @io = {
              println("${'$'}{local()}")
              println("${'$'}{top + 2}")
              println("${'$'}{Holder().value}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs primitive direct signatures across functions and methods`() {
        assertBackendsAgree(
            """
            namespace demo

            def add(a: Int, b: Int): Int = a + b
            def mix(x: Double, y: Double): Double = x * y + 1.0
            def both(a: Bool, b: Bool): Bool = a && !b

            class Box(let value: Int) {
              def add(amount: Int): Int = value + amount
              def doubled(): Double = 2.0
            }

            trait Twice {
              def twice(x: Int): Int = x + x
            }

            class Doubler :: Twice

            def main(): Unit @io = {
              println("${'$'}{add(2, 3)} ${'$'}{mix(1.5, 2.0)} ${'$'}{both(true, false)}")
              let box = Box(5)
              println("${'$'}{box.add(4)} ${'$'}{box.doubled()}")
              let twice: Twice = Doubler()
              println("${'$'}{twice.twice(7)}")
              let f = (x: Int) => add(x, 1)
              println("${'$'}{f(9)}")
              let pair = (1, 2)
              let (left, right) = pair
              println("${'$'}{left + right}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `keeps primitive slots across branches and loops`() {
        assertBackendsAgree(
            """
            namespace demo

            def branch(n: Int): Int =
              if (n > 0) {
                let doubled = n * 2
                doubled + 1
              } else {
                let doubled = 0 - n
                doubled + 2
              }

            def sumTo(n: Int, acc: Int): Int = if (n <= 0) acc else sumTo(n - 1, acc + n)

            def main(): Unit @io = {
              println("${'$'}{branch(3)} ${'$'}{branch(-3)}")
              println("${'$'}{sumTo(100000, 0)}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `resumes single shot handlers repeatedly`() {
        assertBackendsAgree(
            """
            namespace demo

            effect tick {
              def tick(): Int
            }

            def loop(n: Int): Int @tick =
              if (n <= 0) 0 else tick() + loop(n - 1)

            def main(): Unit @io = {
              let total = handle {
                loop(5)
              } with {
                tick() -> resume(1)
              }
              println("${'$'}total")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `builds an executable jar`() {
        val directory = Files.createTempDirectory("natsu-jar").toFile()
        val jar = File(directory, "effect.jar")
        try {
            val program = TestPlatform.lower(TestPlatform.example("effect"))
            val backend = JvmBackend(program)
            val classes = backend.compile()
            backend.buildJar(classes, null, jar)
            val home = System.getProperty("java.home")
            val executable = File(home, if (System.getProperty("os.name").startsWith("Windows")) "bin/java.exe" else "bin/java")
            val process = ProcessBuilder(executable.path, "-jar", jar.path).redirectErrorStream(true).start()
            val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
            val status = process.waitFor()
            assertEquals(0, status, output)
            assertEquals("Hello, Natsu\n", output.replace("\r\n", "\n"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `emits class file version 52`() {
        val classes = TestPlatform.compileJvm(
            """
            namespace demo

            def main(): Unit @io = {
              println("hello")
            }
            """.trimIndent(),
        )
        val bytes = classes.entries.single { it.key.endsWith("/demo/Module") }.value
        val major = ((bytes[6].toInt() and 0xff) shl 8) or (bytes[7].toInt() and 0xff)
        assertEquals(52, major)
    }

    @Test
    fun `passes chars through direct calls and raw slots`() {
        assertBackendsAgree(
            """
            namespace demo

            def echo(value: Char): Char = value

            def same(left: Char, right: Char): Bool = left == right

            def main(): Unit @io = {
              let letter = echo('n')
              println("${'$'}{letter}")
              println("${'$'}{same(letter, 'n')}")
              println("${'$'}{same('a', 'b')}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `recovers the direct recursion depth after a deep call`() {
        assertBackendsAgree(
            """
            namespace demo

            def count(n: Int): Int = if (n == 0) 0 else 1 + count(n - 1)

            def main(): Unit @io = {
              println("${'$'}{count(5000)}")
              println("${'$'}{count(3)}")
              println("${'$'}{count(2000)}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `throws from a self recursive direct function and keeps recursing`() {
        assertBackendsAgree(
            """
            namespace demo

            def boom(n: Int): Int = if (n == 0) throw "boom" else boom(n - 1) + 1

            def count(n: Int): Int = if (n == 0) 0 else 1 + count(n - 1)

            def main(): Unit @io = {
              let recovered = catch {
                boom(1000)
              } with {
                message -> 42
              }
              println("${'$'}recovered")
              println("${'$'}{count(1000)}")
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `boxes primitive locals read from sibling branches`() {
        assertBackendsAgree(
            """
            namespace demo

            def clamp(value: Int, limit: Int): Int @pure =
              if (value < 0) 0 else if (value > limit) limit else value

            def sliceText(value: String, begin: Int, end: Int): String @pure = {
              let size = stringLength(value)
              let from = if (begin < 0) 0 else if (begin > size) size else begin
              let to = if (end < from) from else if (end > size) size else end
              stringSubstring(value, from, to)
            }

            def main(): Unit @io = {
              println(show(clamp(-5, 10)))
              println(show(clamp(50, 10)))
              println(show(clamp(5, 10)))
              println(sliceText("natsu", 1, 3))
              println(sliceText("natsu", -2, 3))
              println(sliceText("natsu", 2, 99))
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `runs string and char builtins`() {
        assertBackendsAgree(
            """
            namespace demo

            def main(): Unit @io = {
              println(show(stringLength("natsu")))
              println(show(stringCharAt("natsu", 0)))
              println(stringSubstring("natsu", 1, 4))
              println(show(stringIndexOf("natsu", "tsu")))
              println(show(stringIndexOf("natsu", "xyz")))
              println(show(stringStartsWith("natsu", "na")))
              println(show(stringEndsWith("natsu", "su")))
              println(stringUpperCase("Natsu") + stringLowerCase("NATSU"))
              println("[" + stringTrim("  natsu  ") + "]")
              println(show(stringCompare("a", "b")))
              println(show(charCode('A')))
              println(show(charFromCode(97)))
              println("count " + show(3))
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `calls sibling methods without a receiver`() {
        assertBackendsAgree(
            """
            namespace demo

            class Counter(let start: Int) {
              def base(): Int = start
              def doubled(): Int = base() + base()
            }

            enum Level { self =>
              case Low
              case High

              def weight(): Int =
                match (self) {
                  case Low -> 1
                  case High -> 10
                }

              def twice(): Int = weight() + weight()
            }

            trait Sized[F[_]] {
              def size(fa: F[Int]): Int @pure
              def isEmpty(fa: F[Int]): Bool @pure = size(fa) == 0
              def describe(fa: F[Int]): String @pure = if (isEmpty(fa)) "empty" else "size ${'$'}{size(fa)}"
            }

            enum Counted[A] {
              case Value(inner: A)
              case Zero
            }

            object CountedSized :: Sized[Counted] {
              override def size(fa: Counted[Int]): Int @pure =
                match (fa) {
                  case Value(inner) -> inner
                  case Zero -> 0
                }
            }

            def main(): Unit @io = {
              println("${'$'}{Counter(4).doubled()}")
              let low: Level = Low
              let high: Level = High
              println("${'$'}{low.twice()} ${'$'}{high.twice()}")
              println("${'$'}{CountedSized.describe(Value(3))} ${'$'}{CountedSized.describe(Zero)}")
            }
            """.trimIndent(),
        )
    }
}
