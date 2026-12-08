package dev.natsu.runtime

import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RuntimeTest {
    @Test
    fun `runs arithmetic and functions`() {
        val result = run(
            """
            def add(a: Int, b: Int): Int = a + b

            def main(): Unit @io = println("${'$'}{add(1, 2)}")
            """.trimIndent(),
        )

        assertEquals("3\n", result.output)
    }

    @Test
    fun `runs non-tail recursion without growing the stack`() {
        val result = run(
            """
            def sum(value: Int): Int =
              if (value == 0) 0 else value + sum(value - 1)

            def main(): Unit @io = println("${'$'}{sum(100000)}")
            """.trimIndent(),
        )

        assertEquals("5000050000\n", result.output)
    }

    @Test
    fun `runs enum pattern matching`() {
        val result = run(
            """
            enum Option {
              case None
              case Some(value: Int)
            }

            def unwrap(value: Option): Int =
              match (value) {
                case Some(number) -> number
                case None -> 0
              }

            def main(): Unit @io = println("${'$'}{unwrap(Some(7))}")
            """.trimIndent(),
        )

        assertEquals("7\n", result.output)
    }

    @Test
    fun `runs single-shot handlers`() {
        val result = run(
            """
            effect ask {
              def ask(): Int
            }

            def answer(): Int =
              handle {
                ask() + 1
              } with {
                ask() -> resume(41)
              }

            def main(): Unit @io = println("${'$'}{answer()}")
            """.trimIndent(),
        )

        assertEquals("42\n", result.output)
    }

    @Test
    fun `runs multi-shot handlers`() {
        val result = run(
            """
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
        )

        assertEquals("5\n", result.output)
    }

    @Test
    fun `runs aborting handlers`() {
        val result = run(
            """
            effect ask {
              def ask(): Int
            }

            def answer(): Int =
              handle {
                ask() + 1
              } with {
                ask() -> 99
              }

            def main(): Unit @io = println("${'$'}{answer()}")
            """.trimIndent(),
        )

        assertEquals("99\n", result.output)
    }

    @Test
    fun `runs nested handlers`() {
        val result = run(
            """
            effect ask {
              def ask(): Int
            }

            def answer(): Int =
              handle {
                handle {
                  ask()
                } with {
                  ask() -> resume(1)
                }
              } with {
                ask() -> resume(2)
              }

            def main(): Unit @io = println("${'$'}{answer()}")
            """.trimIndent(),
        )

        assertEquals("1\n", result.output)
    }

    @Test
    fun `re-enters deep handlers after resume`() {
        val result = run(
            """
            effect ask {
              def ask(): Int
            }

            def answer(): Int =
              handle {
                ask() + ask()
              } with {
                ask() -> resume(1)
              }

            def main(): Unit @io = println("${'$'}{answer()}")
            """.trimIndent(),
        )

        assertEquals("2\n", result.output)
    }

    @Test
    fun `runs classes and companion objects`() {
        val result = run(
            """
            class Counter(let start: Int) {
              def value(): Int = start
            }

            class User(let name: String)

            object User {
              def anonymous(): User = User("natsu")
            }

            def main(): Unit @io = {
              let counter = Counter(5)
              println("${'$'}{counter.value()}")
              println(User.anonymous().name)
            }
            """.trimIndent(),
        )

        assertEquals("5\nnatsu\n", result.output)
    }

    @Test
    fun `binds handler clause parameters`() {
        val result = run(
            """
            effect tell {
              def tell(value: Int): Unit
            }

            def answer(): Int =
              handle {
                tell(7)
                2
              } with {
                tell(value) -> {
                  println("${'$'}value")
                  resume(())
                }
              }

            def main(): Unit @io = println("${'$'}{answer()}")
            """.trimIndent(),
        )

        assertEquals("7\n2\n", result.output)
    }

    @Test
    fun `runs state bindings`() {
        val result = run(
            """
            def counter(): Int = {
              let count: Int by state(initial = 0)
              count = count + 1
              count = count + 1
              count
            }

            def main(): Unit @io = {
              println("${'$'}{counter()}")
              println("${'$'}{counter()}")
            }
            """.trimIndent(),
        )

        assertEquals("2\n2\n", result.output)
    }

    @Test
    fun `isolates state across multi-shot resumes`() {
        val result = run(
            """
            effect ask {
              def ask(): Int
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

            def main(): Unit @io = println("${'$'}{run()}")
            """.trimIndent(),
        )

        assertEquals("4\n", result.output)
    }

    @Test
    fun `threads state through local function calls`() {
        val result = run(
            """
            def counter(): Int = {
              let count by state(initial = 0)
              def bump(): Unit = count = count + 1
              bump()
              bump()
              count
            }

            def main(): Unit @io = println("${'$'}{counter()}")
            """.trimIndent(),
        )

        assertEquals("2\n", result.output)
    }

    @Test
    fun `keeps multiple state bindings independent`() {
        val result = run(
            """
            def total(): Int = {
              let left by state(initial = 1)
              let right by state(initial = 10)
              left = left + 1
              right = right + 1
              left + right
            }

            def main(): Unit @io = println("${'$'}{total()}")
            """.trimIndent(),
        )

        assertEquals("13\n", result.output)
    }

    @Test
    fun `scopes state bindings to their block`() {
        val result = run(
            """
            def value(): Int = {
              let count = 1
              let inner = {
                let count by state(initial = 5)
                count = count + 1
                count
              }
              inner + count
            }

            def main(): Unit @io = println("${'$'}{value()}")
            """.trimIndent(),
        )

        assertEquals("7\n", result.output)
    }

    @Test
    fun `threads state through handler actions`() {
        val result = run(
            """
            effect ask {
              def ask(): Unit
            }

            def value(): Int = {
              let count by state(initial = 0)
              handle {
                count = count + 1
                ask()
              } with {
                ask() -> resume(())
              }
              count
            }

            def main(): Unit @io = println("${'$'}{value()}")
            """.trimIndent(),
        )

        assertEquals("1\n", result.output)
    }

    @Test
    fun `threads state from handler clauses into resume`() {
        val result = run(
            """
            effect ask {
              def ask(): Unit
            }

            def value(): Int = {
              let count by state(initial = 0)
              handle {
                ask()
                count
              } with {
                ask() -> {
                  count = count + 1
                  resume(())
                }
              }
            }

            def main(): Unit @io = println("${'$'}{value()}")
            """.trimIndent(),
        )

        assertEquals("1\n", result.output)
    }

    @Test
    fun `keeps clause-local state across resume`() {
        val result = run(
            """
            effect ask {
              def ask(): Unit
            }

            def value(): Int = {
              let count by state(initial = 0)
              handle {
                ask()
                0
              } with {
                ask() -> {
                  let local by state(initial = 10)
                  local = local + 1
                  let resumed = resume(())
                  local
                }
              }
            }

            def main(): Unit @io = println("${'$'}{value()}")
            """.trimIndent(),
        )

        assertEquals("11\n", result.output)
    }

    @Test
    fun `threads state through handler clauses`() {
        val result = run(
            """
            effect ask {
              def ask(): Unit
            }

            def value(): Int = {
              let count by state(initial = 0)
              handle {
                ask()
              } with {
                ask() -> {
                  count = count + 1
                  ()
                }
              }
              count
            }

            def main(): Unit @io = println("${'$'}{value()}")
            """.trimIndent(),
        )

        assertEquals("1\n", result.output)
    }

    @Test
    fun `evaluates lazy bindings once`() {
        val result = run(
            """
            def value(): Int = {
              lazy let cached = {
                println("evaluated")
                1
              }
              cached + cached
            }

            def main(): Unit @io = println("${'$'}{value()}")
            """.trimIndent(),
        )

        assertEquals("evaluated\n2\n", result.output)
    }

    @Test
    fun `evaluates by-name parameters on every use`() {
        val result = run(
            """
            def noisy(): Int = {
              println("evaluated")
              1
            }

            def twice(input: => Int): Int = input + input

            def main(): Unit @io = {
              let value = twice(noisy())
              println("${'$'}value")
            }
            """.trimIndent(),
        )

        assertEquals("evaluated\nevaluated\n2\n", result.output)
    }

    @Test
    fun `evaluates top-level lazy bindings once`() {
        val result = run(
            """
            lazy let cached: Int = {
              println("evaluated")
              40
            }

            def main(): Unit @io = println("${'$'}{cached + 2}")
            """.trimIndent(),
        )

        assertEquals("evaluated\n42\n", result.output)
    }

    @Test
    fun `runs expose dictionaries`() {
        val result = run(
            """
            trait Show[A] {
              def show(value: A): String
            }

            expose IntShow: Show[Int] {
              def show(value: Int): String = "${'$'}value"
            }

            def render(show: Show[Int]): String = show.show(1)

            def main(): Unit @io = println(render(IntShow))
            """.trimIndent(),
        )

        assertEquals("1\n", result.output)
    }

    @Test
    fun `runs class inheritance and super calls`() {
        val result = run(
            """
            open class Base(let value: Int) {
              open def describe(): String = "base:${'$'}value"
            }

            class Child(value: Int) :: Base(value) {
              override def describe(): String = super.describe() + " child"
            }

            def main(): Unit @io = println(Child(3).describe())
            """.trimIndent(),
        )

        assertEquals("base:3 child\n", result.output)
    }

    @Test
    fun `inherits fields and initializes the parent constructor`() {
        val result = run(
            """
            open class Base(let value: Int) {
              let doubled: Int = value * 2
              open def total(): Int = doubled
            }

            class Child(value: Int) :: Base(value + 1)

            def main(): Unit @io = println("${'$'}{Child(3).total()}")
            """.trimIndent(),
        )

        assertEquals("8\n", result.output)
    }

    @Test
    fun `dispatches trait default methods`() {
        val result = run(
            """
            trait Named {
              def name(): String @pure = prefix() + "!"
              def prefix(): String @pure = "trait"
            }

            class Thing() :: Named { }

            class Shout() :: Named {
              override def name(): String @pure = super[Named].name() + "?"
            }

            def render(value: Named): String = value.name()

            def main(): Unit @io = {
              println(render(Thing()))
              println(render(Shout()))
            }
            """.trimIndent(),
        )

        assertEquals("trait!\ntrait!?\n", result.output)
    }

    @Test
    fun `dispatches overridden class methods`() {
        val result = run(
            """
            open class Base {
              open def name(): String @pure = "base"
            }

            class Child() :: Base() {
              override def name(): String @pure = "child"
            }

            def render(value: Base): String = value.name()

            def main(): Unit @io = println(render(Child()))
            """.trimIndent(),
        )

        assertEquals("child\n", result.output)
    }

    @Test
    fun `dispatches sibling methods virtually`() {
        val result = run(
            """
            open class Base {
              open def name(): String @pure = "base"
              def greet(): String @pure = name() + "!"
            }

            class Child() :: Base() {
              override def name(): String @pure = "child"
            }

            def main(): Unit @io = println(Child().greet())
            """.trimIndent(),
        )

        assertEquals("child!\n", result.output)
    }

    @Test
    fun `walks super calls through multiple classes`() {
        val result = run(
            """
            open class First {
              open def value(): Int @pure = 1
            }

            open class Second() :: First() {
              override def value(): Int @pure = super.value() + 1
            }

            class Third() :: Second() {
              override def value(): Int @pure = super.value() + 1
            }

            def main(): Unit @io = println("${'$'}{Third().value()}")
            """.trimIndent(),
        )

        assertEquals("3\n", result.output)
    }

    @Test
    fun `runs effectful tail recursive loops`() {
        val result = run(
            """
            tailrec def loop(value: Int): Int @io =
              if (value == 0) 0 else {
                println("step")
                loop(value - 1)
              }

            def main(): Unit @io = println("${'$'}{loop(3)}")
            """.trimIndent(),
        )

        assertEquals("step\nstep\nstep\n0\n", result.output)
    }

    @Test
    fun `re-enters deep handlers from resumed operations`() {
        val result = run(
            """
            effect ask {
              def ask(): Int
            }

            def answer(): Int =
              handle {
                ask() + ask()
              } with {
                ask() -> resume(1) + resume(2)
              }

            def main(): Unit @io = println("${'$'}{answer()}")
            """.trimIndent(),
        )

        assertEquals("12\n", result.output)
    }

    @Test
    fun `resumes tail recursive loops under multi-shot handlers`() {
        val result = run(
            """
            effect tick {
              def tick(): Unit
            }

            tailrec def loop(value: Int): Int @tick =
              if (value == 0) 1 else {
                tick()
                loop(value - 1)
              }

            def run(): Int =
              handle {
                loop(2)
              } with {
                tick() -> resume(()) + resume(())
              }

            def main(): Unit @io = println("${'$'}{run()}")
            """.trimIndent(),
        )

        assertEquals("4\n", result.output)
    }

    @Test
    fun `catches thrown messages`() {
        val result = run(
            """
            def mayFail(flag: Bool): Int @exn =
              if (flag) throw "boom" else 7

            def recover(flag: Bool): Int =
              catch { mayFail(flag) } with { message -> 42 }

            def main(): Unit @io = {
              println("${'$'}{recover(true)}")
              println("${'$'}{recover(false)}")
            }
            """.trimIndent(),
        )

        assertEquals("42\n7\n", result.output)
    }

    @Test
    fun `binds the caught message`() {
        val result = run(
            """
            def main(): Unit @io = {
              let value = catch {
                throw "boom"
              } with {
                message -> {
                  println(message)
                  1
                }
              }
              println("${'$'}{value}")
            }
            """.trimIndent(),
        )

        assertEquals("boom\n1\n", result.output)
    }

    @Test
    fun `does not let a catch handle its own handler`() {
        val result = run(
            """
            def recover(): Int =
              catch {
                catch {
                  throw "inner"
                } with {
                  message -> throw "handler"
                }
              } with {
                outer -> 9
              }

            def main(): Unit @io = println("${'$'}{recover()}")
            """.trimIndent(),
        )

        assertEquals("9\n", result.output)
    }

    @Test
    fun `propagates throws through calls`() {
        val result = run(
            """
            def fail(depth: Int): Int @exn =
              if (depth == 0) throw "deep" else fail(depth - 1)

            def recover(): Int =
              catch { fail(100) } with { _ -> 5 }

            def main(): Unit @io = println("${'$'}{recover()}")
            """.trimIndent(),
        )

        assertEquals("5\n", result.output)
    }

    @Test
    fun `keeps catch inside effect handlers`() {
        val result = run(
            """
            effect ask {
              def ask(): Int
            }

            def recover(): Int =
              handle {
                catch {
                  ask()
                } with {
                  message -> 1
                }
              } with {
                ask() -> resume(2)
              }

            def main(): Unit @io = println("${'$'}{recover()}")
            """.trimIndent(),
        )

        assertEquals("2\n", result.output)
    }

    @Test
    fun `catches throws after multi-shot resume`() {
        val result = run(
            """
            effect choose {
              def choose(): Int
            }

            def recover(): Int =
              handle {
                catch {
                  if (choose() == 0) throw "zero" else 5
                } with {
                  message -> 9
                }
              } with {
                choose() -> resume(0) + resume(1)
              }

            def main(): Unit @io = println("${'$'}{recover()}")
            """.trimIndent(),
        )

        assertEquals("14\n", result.output)
    }

    @Test
    fun `destructures top-level bindings`() {
        val result = run(
            """
            let (first, second) = (1, 2)

            def main(): Unit @io = println("${'$'}{first + second}")
            """.trimIndent(),
        )

        assertEquals("3\n", result.output)
    }

    @Test
    fun `runs local objects`() {
        val result = run(
            """
            def main(): Unit @io = {
              object Local {
                let value: Int = 5
                def get(): Int = value
              }
              println("${'$'}{Local.get()}")
            }
            """.trimIndent(),
        )

        assertEquals("5\n", result.output)
    }

    @Test
    fun `runs local expose dictionaries`() {
        val result = run(
            """
            trait Show {
              def show(): String
            }

            def render(show: Show): String = show.show()

            def main(): Unit @io = {
              expose LocalShow: Show {
                def show(): String = "local"
              }
              println(render(LocalShow))
            }
            """.trimIndent(),
        )

        assertEquals("local\n", result.output)
    }

    @Test
    fun `passes by-name parameters through calls`() {
        val result = run(
            """
            def inner(value: => Int): Int = value + value

            def outer(value: => Int): Int = inner(value)

            def noisy(): Int = {
              println("evaluated")
              1
            }

            def main(): Unit @io = println("${'$'}{outer(noisy())}")
            """.trimIndent(),
        )

        assertEquals("evaluated\nevaluated\n2\n", result.output)
    }

    @Test
    fun `evaluates lazy class fields once`() {
        val result = run(
            """
            open class Holder() {
              lazy let value: Int = {
                println("evaluated")
                7
              }
            }

            def main(): Unit @io = println("${'$'}{Holder().value}")
            """.trimIndent(),
        )

        assertEquals("evaluated\n7\n", result.output)
    }

    @Test
    fun `allows effects in parent arguments`() {
        val result = run(
            """
            def compute(): Int @io = {
              println("parent")
              1
            }

            open class Base(let value: Int)

            class Child() :: Base(compute())

            def main(): Unit @io = println("${'$'}{Child().value}")
            """.trimIndent(),
        )

        assertEquals("parent\n1\n", result.output)
    }

    @Test
    fun `dispatches trait defaults on objects`() {
        val result = run(
            """
            trait Named {
              def name(): String @pure = "named"
            }

            object Thing :: Named { }

            def render(value: Named): String @pure = value.name()

            def main(): Unit @io = println(render(Thing))
            """.trimIndent(),
        )

        assertEquals("named\n", result.output)
    }

    @Test
    fun `dispatches object overrides`() {
        val result = run(
            """
            trait Named {
              def name(): String @pure = "named"
            }

            object Shout :: Named {
              override def name(): String @pure = super.name() + "!"
            }

            def render(value: Named): String @pure = value.name()

            def main(): Unit @io = println(render(Shout))
            """.trimIndent(),
        )

        assertEquals("named!\n", result.output)
    }

    @Test
    fun `dispatches object sibling methods`() {
        val result = run(
            """
            object Chain {
              def first(): String @pure = second()
              def second(): String @pure = "second"
            }

            def main(): Unit @io = println(Chain.first())
            """.trimIndent(),
        )

        assertEquals("second\n", result.output)
    }

    @Test
    fun `dispatches trait defaults on enums`() {
        val result = run(
            """
            trait Show {
              def show(): String @pure = "show"
            }

            enum Kind :: Show {
              case First
              case Second
            }

            def render(value: Show): String @pure = value.show()

            def main(): Unit @io = println(render(First))
            """.trimIndent(),
        )

        assertEquals("show\n", result.output)
    }

    @Test
    fun `dispatches enum methods and overrides`() {
        val result = run(
            """
            trait Show {
              def show(): String @pure = "show"
            }

            enum Kind :: Show {
              case First

              override def show(): String @pure = label()

              def label(): String @pure = "kind"
            }

            def render(value: Show): String @pure = value.show()

            def main(): Unit @io = println(render(First))
            """.trimIndent(),
        )

        assertEquals("kind\n", result.output)
    }

    @Test
    fun `calls enum super with a trait name`() {
        val result = run(
            """
            trait Show {
              def show(): String @pure = "show"
            }

            enum Kind :: Show {
              case First

              override def show(): String @pure = super[Show].show() + "!"
            }

            def render(value: Show): String @pure = value.show()

            def main(): Unit @io = println(render(First))
            """.trimIndent(),
        )

        assertEquals("show!\n", result.output)
    }

    @Test
    fun `calls enum super through the first trait`() {
        val result = run(
            """
            trait Show {
              def show(): String @pure = "show"
            }

            enum Kind :: Show {
              case First

              override def show(): String @pure = super.show() + "?"
            }

            def render(value: Show): String @pure = value.show()

            def main(): Unit @io = println(render(First))
            """.trimIndent(),
        )

        assertEquals("show?\n", result.output)
    }

    @Test
    fun `runs objects inheriting parameterized classes`() {
        val result = run(
            """
            open class Base[A](let value: A)

            object IntValue :: Base[Int](42) {
              def doubled(): Int @pure = value * 2
            }

            def main(): Unit @io = println("${'$'}{IntValue.doubled()}")
            """.trimIndent(),
        )

        assertEquals("84\n", result.output)
    }

    @Test
    fun `calls super from an object subclass`() {
        val result = run(
            """
            open class Base(let value: Int) {
              open def describe(): String @pure = "base:${'$'}value"
            }

            object Child :: Base(3) {
              override def describe(): String @pure = super.describe() + "!"
            }

            def render(value: Base): String @pure = value.describe()

            def main(): Unit @io = println(render(Child))
            """.trimIndent(),
        )

        assertEquals("base:3!\n", result.output)
    }

    @Test
    fun `runs local objects with class parents`() {
        val result = run(
            """
            open class Base(let value: Int) {
              open def label(): String @pure = "base=${'$'}{value}"
            }

            def make(n: Int): String = {
              object Local :: Base(n) {
                override def label(): String @pure = "local:" + super.label()
              }
              Local.label()
            }

            def main(): Unit @io = println(make(3))
            """.trimIndent(),
        )

        assertEquals("local:base=3\n", result.output)
    }

    @Test
    fun `local objects capture enclosing values`() {
        val result = run(
            """
            open class Base(let value: Int)

            def make(n: Int): String = {
              object Local :: Base(n) {
                let doubled: Int = n * 2

                def describe(): String @pure = "n=${'$'}{n}, doubled=${'$'}{doubled}"
              }

              Local.describe()
            }

            def main(): Unit @io = println(make(4))
            """.trimIndent(),
        )

        assertEquals("n=4, doubled=8\n", result.output)
    }

    @Test
    fun `local objects upcast to parent classes`() {
        val result = run(
            """
            open class Base() {
              open def name(): String @pure = "base"
            }

            def render(value: Base): String @pure = value.name()

            def main(): Unit @io = {
              object Local :: Base() {
                override def name(): String @pure = "local"
              }
              println(render(Local))
            }
            """.trimIndent(),
        )

        assertEquals("local\n", result.output)
    }

    @Test
    fun `catches structured exception payloads`() {
        val result = run(
            """
            enum AppError {
              case Missing(name: String)
              case Denied(code: Int)
            }

            def describe(error: AppError): String @pure = match (error) {
              case Missing(name) -> "missing " + name
              case Denied(code) -> "denied"
            }

            def main(): Unit @io = {
              let message = catch {
                throw Missing("config")
              } with {
                error -> describe(error)
              }
              println(message)
            }
            """.trimIndent(),
        )

        assertEquals("missing config\n", result.output)
    }

    @Test
    fun `catches generic exception payloads at each instantiation`() {
        val result = run(
            """
            def fail[A](error: A): Nothing @exn[A] = throw error

            def recover[A](value: A): A =
              catch {
                fail(value)
              } with {
                error -> error
              }

            def main(): Unit @io = {
              println("int=${'$'}{recover(42)}")
              println("string=${'$'}{recover("boom")}")
            }
            """.trimIndent(),
        )

        assertEquals("int=42\nstring=boom\n", result.output)
    }

    @Test
    fun `catches multiple exception payload types`() {
        val result = run(
            """
            enum AppError {
              case Missing(name: String)
            }

            def failMissing(): Nothing @exn[AppError] = throw Missing("config")

            def failCode(): Nothing @exn[Int] = throw 42

            def main(): Unit @io = {
              println(catch {
                failMissing()
              } with {
                error -> match (error) {
                  case Missing(name) -> "missing " + name
                }
              })

              println(catch {
                failCode()
              } with {
                error -> "code ${'$'}{error}"
              })
            }
            """.trimIndent(),
        )

        assertEquals("missing config\ncode 42\n", result.output)
    }

    @Test
    fun `panics with a structured payload`() {
        val error = runExpectingError(
            """
            enum Fatal {
              case Config(name: String)
            }

            def main(): Unit = panic(Config("database"))
            """.trimIndent(),
        )

        assertEquals("panic: Config(database)", error.message)
        assertTrue(error.span != null)
    }

    @Test
    fun `reports panic call positions`() {
        val error = runExpectingError(
            """
            def main(): Unit = panic("boom")
            """.trimIndent(),
        )

        assertEquals("panic: boom", error.message)
        assertTrue(error.span != null)
    }

    @Test
    fun `panics with a message`() {
        val error = runExpectingError(
            """
            def main(): Unit = panic("boom")
            """.trimIndent(),
        )

        assertEquals("panic: boom", error.message)
    }

    @Test
    fun `panic is not caught by catch`() {
        val error = runExpectingError(
            """
            def main(): Unit = {
              catch {
                panic("boom")
              } with {
                message -> println("caught ${'$'}message")
              }
            }
            """.trimIndent(),
        )

        assertEquals("panic: boom", error.message)
    }

    private fun run(text: String): TestPlatform.Run = TestPlatform.run(text)

    private fun runExpectingError(text: String): RuntimeError = TestPlatform.runExpectingError(text)
}
