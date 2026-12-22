package dev.natsu.type

import dev.natsu.diagnostic.WarningLevel
import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TypeCheckTest {
    @Test
    fun `infers arithmetic`() {
        val result = check(
            """
            def add(): Int = 1 + 2
            """.trimIndent(),
        )

        assertNoErrors(result)
        val type = result.inferred["add"]
        assertNotNull(type)
        val pruned = TypeOps.prune(type) as TFun
        assertTrue(pruned.result is TConst && pruned.result.name == "Int")
    }

    @Test
    fun `reports a result type mismatch`() {
        val result = check("def f(): Int = \"natsu\"")

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `checks function calls`() {
        val result = check(
            """
            def f(value: Int): Int = value
            def g(): Int = f("natsu")
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `rejects calling a non-function`() {
        val result = check(
            """
            def f(value: Int): Int = value(1)
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected a function, found Int")
    }

    @Test
    fun `generalizes syntactic values`() {
        val result = check(
            """
            let identity = (value) => value

            def first(): Int = identity(1)
            def second(): String = identity("natsu")
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `does not generalize the result of a computation`() {
        val result = check(
            """
            let identity = if (true) (value) => value else (value) => value

            def first(): Int = identity(1)
            def second(): String = identity("natsu")
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `checks tuples and projections`() {
        val valid = check(
            """
            def first(pair: (Int, String)): Int = pair.0
            """.trimIndent(),
        )
        assertNoErrors(valid)

        val invalid = check(
            """
            def first(pair: (Int, String)): Bool = pair.2
            """.trimIndent(),
        )
        assertDiagnostic(invalid, "Tuple index 2 is out of bounds")
    }

    @Test
    fun `checks destructuring lets`() {
        val result = check(
            """
            def swap(pair: (Int, String)): (String, Int) = {
              let (number, text) = pair
              (text, number)
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks enums and pattern matching`() {
        val result = check(
            """
            enum Option[A] {
              case None
              case Some(value: A)
            }

            def unwrap(value: Option[Int]): Int =
              match (value) {
                case Some(number) -> number
                case None -> 0
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks constructor applications`() {
        val result = check(
            """
            enum Option[A] {
              case None
              case Some(value: A)
            }

            def wrap(value: Int): Option[Int] = Some(value)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects mismatched constructors`() {
        val result = check(
            """
            enum Option[A] {
              case None
              case Some(value: A)
            }

            def wrap(): Option[Int] = Some("natsu")
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `checks handlers`() {
        val result = check(
            """
            effect ask {
              def ask(): Int
            }

            def answer(): Int = {
              handle {
                ask() + 1
              } with {
                ask() -> resume(41)
              }
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports missing handler clauses`() {
        val result = check(
            """
            effect two {
              def first(): Int
              def second(): Int
            }

            def answer(): Int = {
              handle {
                first()
              } with {
                first() -> resume(1)
              }
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Missing clause for operation 'second'")
    }

    @Test
    fun `defers effect checking until member bodies are checked`() {
        val result = check(
            """
            class Writer() {
              def write(): Unit = println("natsu")
            }

            def use(function: () -> Unit @io): Unit = function()
            def run(): Unit @io = use(Writer().write)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks effect annotations`() {
        val valid = check(
            """
            effect ask {
              def ask(): Int
            }

            def answer(): Int @ask = ask()
            def greeting(): Unit @io = {
              println("natsu")
            }
            """.trimIndent(),
        )
        assertNoErrors(valid)

        val invalid = check(
            """
            effect ask {
              def ask(): Int
            }

            def answer(): Int @io = ask()
            """.trimIndent(),
        )
        assertDiagnostic(invalid, "Unhandled effect 'ask'")
    }

    @Test
    fun `checks lazy lets and by-name parameters`() {
        val result = check(
            """
            def twice(value: => Int): Int = value + value
            lazy let cached: Int = twice(1)

            def value(): Int = cached
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks class fields and methods`() {
        val result = check(
            """
            class User(let name: String) {
              def label(): String = name
            }

            def describe(user: User): String = user.label() + user.name
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks companion objects`() {
        val result = check(
            """
            class User(let name: String)

            object User {
              def anonymous(): User = User("natsu")
            }

            def create(): User = User.anonymous()
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks object fields`() {
        val result = check(
            """
            object Config {
              let name: String = "natsu"
            }

            def name(): String = Config.name
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks inheritance and super calls`() {
        val result = check(
            """
            open class Base(let value: Int) {
              open def current(): Int = value
            }

            class Child(value: Int) :: Base(value) {
              override def current(): Int = super.current() + 1
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks parent constructor arguments`() {
        val result = check(
            """
            open class Box[A](let value: A)

            class IntBox(value: Int) :: Box[Int](value)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `substitutes parent type arguments in constructor checks`() {
        val result = check(
            """
            open class Box[A](let value: A)

            class Wrap[A](value: A) :: Box[A](value)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects parent constructor argument type mismatches`() {
        val result = check(
            """
            open class Box[A](let value: A)

            class StringBox(value: String) :: Box[Int](value)
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `rejects parent constructor arguments that violate substituted type parameters`() {
        val result = check(
            """
            open class Box[A](let value: A)

            class Wrap[A](value: Int) :: Box[A](value)
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected A, found Int")
    }

    @Test
    fun `rejects parent constructor arity mismatches`() {
        val result = check(
            """
            open class Pair(first: Int, second: String)

            class Half(first: Int) :: Pair(first)
            """.trimIndent(),
        )

        assertDiagnostic(result, "Class 'Pair' expects 2 argument(s), found 1")
    }

    @Test
    fun `rejects inheriting a final class`() {
        val result = check(
            """
            class Base

            class Child() :: Base
            """.trimIndent(),
        )

        assertDiagnostic(result, "Class 'Base' is not open and cannot be inherited")
    }

    @Test
    fun `requires override for inherited members`() {
        val result = check(
            """
            open class Base() {
              open def name(): String = "base"
            }

            class Child() :: Base() {
              def name(): String = "child"
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Member 'name' hides an inheritable member of 'Base'; add 'override'")
    }

    @Test
    fun `rejects overriding final members`() {
        val result = check(
            """
            open class Base() {
              def name(): String = "base"
            }

            class Child() :: Base() {
              override def name(): String = "child"
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Member 'name' cannot override final member of 'Base'")
    }

    @Test
    fun `rejects class overrides with mismatched signatures`() {
        val result = check(
            """
            open class Base() {
              open def name(value: Int): String = "base"
            }

            class Child() :: Base() {
              override def name(value: String): String = "child"
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `rejects overrides that narrow visibility`() {
        val result = check(
            """
            open class Base() {
              open def name(): String = "base"
            }

            class Child() :: Base() {
              protected override def name(): String = "child"
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Member 'name' cannot change visibility from 'public' to 'protected'")
    }

    @Test
    fun `rejects private overrides`() {
        val result = check(
            """
            open class Base() {
              open def name(): String = "base"
            }

            class Child() :: Base() {
              private override def name(): String = "child"
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Member 'name' cannot change visibility from 'public' to 'private'")
    }

    @Test
    fun `accepts overrides that widen visibility`() {
        val result = check(
            """
            open class Base() {
              protected open def name(): String = "base"
            }

            class Child() :: Base() {
              override def name(): String = "child"
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `accepts overrides that keep visibility`() {
        val result = check(
            """
            open class Base() {
              protected open def name(): String = "base"
            }

            class Child() :: Base() {
              protected override def name(): String = "child"
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `accepts internal overrides of package members`() {
        val result = check(
            """
            open class Base() {
              package open def name(): String = "base"
            }

            class Child() :: Base() {
              internal override def name(): String = "child"
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects package overrides of internal members`() {
        val result = check(
            """
            open class Base() {
              internal open def name(): String = "base"
            }

            class Child() :: Base() {
              package override def name(): String = "child"
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Member 'name' cannot change visibility from 'internal' to 'package'")
    }

    @Test
    fun `rejects trait overrides that narrow visibility`() {
        val result = check(
            """
            trait Named {
              def name(): String
            }

            class Thing() :: Named {
              protected override def name(): String = "thing"
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Member 'name' cannot change visibility from 'public' to 'protected'")
    }

    @Test
    fun `rejects overrides without a target`() {
        val result = check(
            """
            class Solo() {
              override def name(): String = "solo"
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Member 'name' overrides nothing")
    }

    @Test
    fun `rejects concrete classes missing abstract members`() {
        val result = check(
            """
            abstract class Base() {
              abstract def name(): String
            }

            class Child() :: Base()
            """.trimIndent(),
        )

        assertDiagnostic(result, "Class 'Child' must implement abstract member 'name' from 'Base'")
    }

    @Test
    fun `accepts generic upcasts with matching arguments`() {
        val result = check(
            """
            open class Box[A](let value: A)

            class IntBox(value: Int) :: Box[Int](value)

            def read(box: Box[Int]): Int = box.value

            def use(): Int = read(IntBox(1))
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects generic upcasts with mismatched arguments`() {
        val result = check(
            """
            open class Box[A](let value: A)

            class IntBox(value: Int) :: Box[Int](value)

            def read(box: Box[String]): String = box.value

            def use(): String = read(IntBox(1))
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Box[String], found IntBox")
    }

    @Test
    fun `accepts local objects inheriting a class`() {
        val result = check(
            """
            open class Base(let value: Int) {
              open def label(): String = "base"
            }

            def describe(): Int = {
              object Local :: Base(7) {
                override def label(): String = "local"
              }
              Local.value
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `accepts local object parent arguments from enclosing scope`() {
        val result = check(
            """
            open class Box(let value: Int)

            def make(n: Int): Int = {
              object Local :: Box(n)
              Local.value
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects local objects inheriting a final class`() {
        val result = check(
            """
            class Base()

            def build(): Unit = {
              object Local :: Base()
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Class 'Base' is not open and cannot be inherited")
    }

    @Test
    fun `rejects local object parent argument mismatches`() {
        val result = check(
            """
            open class Box(let value: Int)

            def build(): Unit = {
              object Local :: Box("natsu")
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `rejects local object overrides without override`() {
        val result = check(
            """
            open class Base() {
              open def name(): String = "base"
            }

            def build(): String = {
              object Local :: Base() {
                def name(): String = "local"
              }
              Local.name()
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Member 'name' hides an inheritable member of 'Base'; add 'override'")
    }

    @Test
    fun `rejects local objects missing abstract parent members`() {
        val result = check(
            """
            abstract class Base {
              abstract def name(): String
            }

            def build(): String = {
              object Local :: Base()
              Local.name()
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Object 'Local' must implement abstract member 'name' from 'Base'")
    }

    @Test
    fun `rejects state escaping into a lambda`() {
        val result = check(
            """
            def value(): Int = {
              let count by state(initial = 0)
              let read = () => count
              read()
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "State binding 'count' escapes its enclosing scope")
    }

    @Test
    fun `rejects local functions capturing state used as values`() {
        val result = check(
            """
            def value(): () -> Int = {
              let count by state(initial = 0)
              def read(): Int = count
              read
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Local function 'read' capturing state or resume escapes")
    }

    @Test
    fun `rejects state capture through a local function in a lambda`() {
        val result = check(
            """
            def value(): Int = {
              let count by state(initial = 0)
              def read(): Int = count
              let action = () => read()
              action()
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Local function 'read' captures state or resume into a lambda")
    }

    @Test
    fun `rejects resume used as a value`() {
        val result = check(
            """
            effect ask {
              def ask(): Int
            }

            def answer(): Int =
              handle {
                ask()
              } with {
                ask() -> {
                  let continuation = resume
                  continuation(1)
                }
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "resume can only be used as a direct call")
    }

    @Test
    fun `rejects resume escaping into a lambda`() {
        val result = check(
            """
            effect ask {
              def ask(): Int
            }

            def answer(): Int =
              handle {
                ask()
              } with {
                ask() -> {
                  let continuation = () => resume(1)
                  continuation()
                }
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "resume escapes its handler")
    }

    @Test
    fun `accepts objects inheriting parameterized classes`() {
        val result = check(
            """
            open class Base[A](let value: A)

            object IntValue :: Base[Int](42) {
              def doubled(): Int @pure = value * 2
            }

            def use(): Int = IntValue.doubled()
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects objects inheriting final classes`() {
        val result = check(
            """
            class Base

            object Child :: Base
            """.trimIndent(),
        )

        assertDiagnostic(result, "Class 'Base' is not open and cannot be inherited")
    }

    @Test
    fun `rejects objects missing abstract parent members`() {
        val result = check(
            """
            abstract class Base {
              abstract def name(): String
            }

            object Child :: Base()
            """.trimIndent(),
        )

        assertDiagnostic(result, "Object 'Child' must implement abstract member 'name' from 'Base'")
    }

    @Test
    fun `rejects object parent argument mismatches`() {
        val result = check(
            """
            open class Base(let value: Int)

            object Child :: Base("natsu")
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `accepts super calls from objects`() {
        val result = check(
            """
            open class Base {
              open def name(): String @pure = "base"
            }

            object Child :: Base() {
              override def name(): String @pure = super.name() + "!"
            }

            def use(): String = Child.name()
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks mutable state bindings`() {
        val result = check(
            """
            def counter(): Int = {
              let count: Int by state(initial = 0)
              count = count + 1
              count
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects assignments to immutable bindings`() {
        val result = check(
            """
            def f(): Int = {
              let value = 1
              value = 2
              value
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Cannot assign to immutable binding 'value'")
    }

    @Test
    fun `checks kind applications`() {
        val valid = check(
            """
            trait Functor[F[_]]

            enum Option[A] {
              case None
              case Some(value: A)
            }

            def good(value: Functor[List]): Int = 0
            def lambda(value: Functor[[X] =>> Option[X]]): Int = 0
            """.trimIndent(),
        )
        assertNoErrors(valid)

        val invalid = check(
            """
            trait Functor[F[_]]

            def bad(value: Functor[Int]): Int = 0
            """.trimIndent(),
        )
        assertDiagnostic(invalid, "Expected a type constructor of arity 1")
    }

    @Test
    fun `reports partial type applications`() {
        val result = check(
            """
            enum Either[A, B] {
              case Left(value: A)
              case Right(value: B)
            }

            def f(value: Either[String, _]): Int = 0
            """.trimIndent(),
        )

        assertDiagnostic(result, "Partial type application is not supported")
    }

    @Test
    fun `reports missing type arguments`() {
        val result = check(
            """
            def f(value: List): Int = 0
            """.trimIndent(),
        )

        assertDiagnostic(result, "Type 'List' expects 1 type argument(s)")
    }

    @Test
    fun `checks string concatenation`() {
        val result = check(
            """
            def greeting(name: String): String = "hello, " + name
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects implicit numeric conversions`() {
        val result = check(
            """
            def f(): Double = 1 + 2.0
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Double, found Int")
    }

    @Test
    fun `checks string interpolation`() {
        val result = check(
            """
            def f(value: Int): String = "value = ${'$'}value"
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `generalizes local values`() {
        val result = check(
            """
            def f(): Int = {
              let identity = (value) => value
              let first = identity(1)
              let second = identity("natsu")
              first
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `ignores by-name annotations in function types`() {
        val result = check(
            """
            def value(input: => Int): Int = input
            def use(function: (Int) -> Int): Int = function(1)

            def result(): Int = use(value)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `counts lazy initializer effects`() {
        val result = check(
            """
            effect ask {
              def ask(): Int
            }

            def f(): Int @ask = {
              lazy let value: Int = ask()
              value
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks class body fields`() {
        val result = check(
            """
            class Counter() {
              let start: Int = 1
              def current(): Int = start
            }

            def value(counter: Counter): Int = counter.current() + counter.start
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports unhandled effects in main`() {
        val result = check(
            """
            effect ask {
              def ask(): Int
            }

            def main(): Int = ask()
            """.trimIndent(),
        )

        assertDiagnostic(result, "unhandled effect 'ask' in main")
    }

    @Test
    fun `checks panic as a bottom typed builtin`() {
        val result = check(
            """
            def divide(value: Int): Int = {
              if (value == 0) {
                panic("division by zero")
              } else {
                10 / value
              }
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `accepts structured panic payloads`() {
        val result = check(
            """
            enum Fatal {
              case Config(name: String)
            }

            def fail(): Int = panic(Config("database"))
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects private field access`() {
        val result = check(
            """
            class Secret(private let value: Int)

            def leak(secret: Secret): Int = secret.value
            """.trimIndent(),
        )

        assertDiagnostic(result, "private member 'value' is not accessible here")
    }

    @Test
    fun `rejects protected field access outside subclasses`() {
        val result = check(
            """
            open class Base(protected let value: Int)

            def leak(base: Base): Int = base.value
            """.trimIndent(),
        )

        assertDiagnostic(result, "protected member 'value' is not accessible here")
    }

    @Test
    fun `checks effect polymorphism`() {
        val result = check(
            """
            def apply[A, B, E](function: (A) -> B @E, value: A): B @E = function(value)

            def increment(value: Int): Int = value + 1

            def result(): Int = apply(increment, 1)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks effect polymorphic methods sharing a row variable`() {
        val result = check(
            """
            trait Fold[F[_]] {
              def foldMap[A, B, E](fa: F[A], init: B, f: (A) -> B @E, combine: (B, B) -> B @E): B @E
            }

            enum Box[A] {
              case Wrap(value: A)
            }

            object BoxFold :: Fold[Box] {
              override def foldMap[A, B, E](fa: Box[A], init: B, f: (A) -> B @E, combine: (B, B) -> B @E): B @E =
                match (fa) {
                  case Wrap(value) -> combine(init, f(value))
                }
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks parameterized effects and handler type arguments`() {
        val result = check(
            """
            effect reader[R] {
              def ask(): R
            }

            effect emit[E] {
              def emit(value: E): Unit
            }

            def read(): Int @reader[Int] = ask()

            def say(): Unit @emit[String] = emit("hi")

            def runRead(): Int = handle { read() } with {
              ask() -> resume(42)
            }

            def runEmit(): Unit = handle { say() } with {
              emit(value) -> {
                let text: String = value
                resume(())
              }
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `binds handler parameters from the action effect arguments`() {
        val result = check(
            """
            effect emit[E] {
              def emit(value: E): Unit
            }

            def say(): Unit @emit[Int] = emit(1)

            def bad(): Unit = handle { say() } with {
              emit(value) -> {
                let text: String = value
                resume(())
              }
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected String, found Int")
    }

    @Test
    fun `checks parameterized effect argument arity`() {
        val result = check(
            """
            effect reader[R] {
              def ask(): R
            }

            def bad(): Int @reader = 1
            """.trimIndent(),
        )

        assertDiagnostic(result, "Effect 'reader' expects 1 type argument(s), found 0")
    }

    @Test
    fun `checks handlers with several effects`() {
        val result = check(
            """
            effect read {
              def read(): Int
            }

            effect write {
              def write(value: Int): Unit
            }

            def f(): Unit = {
              handle {
                write(read())
              } with {
                read() -> resume(1)
                write(value) -> resume(())
              }
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects abstract class instantiation`() {
        val result = check(
            """
            abstract class Shape()

            def make(): Shape = Shape()
            """.trimIndent(),
        )

        assertDiagnostic(result, "Cannot instantiate abstract class 'Shape'")
    }

    @Test
    fun `resolves type parameters in lambda annotations`() {
        val result = check(
            """
            def apply[A](value: A): A = {
              let identity = (input: A) => input
              identity(value)
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks destructuring with constructors`() {
        val result = check(
            """
            enum Shape {
              case Point(x: Int, y: Int)
            }

            def first(shape: Shape): Int = {
              let Point(x, y) = shape
              x
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks top-level destructuring`() {
        val result = check(
            """
            let pair: (Int, String) = (1, "natsu")
            let (number, text) = pair

            def first(): Int = number
            def second(): String = text
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `weakens pure functions at effectful parameters`() {
        val result = check(
            """
            def identity(value: Int): Int = value
            def use(function: (Int) -> Int @io): Int = function(1)
            def result(): Int @io = use(identity)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects effectful functions at pure parameters`() {
        val result = check(
            """
            def effectful(): Int @io = {
              println("natsu")
              1
            }

            def usePure(function: () -> Int): Int = function()
            def bad(): Int = usePure(effectful)
            """.trimIndent(),
        )

        assertDiagnostic(result, "Unhandled effect 'io'")
    }

    @Test
    fun `infers effect polymorphism from function parameters`() {
        val result = check(
            """
            def call[E](action: () -> Int @E): Int = action()
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports ambiguous effect rows`() {
        val result = check(
            """
            def choose[E](): Unit @E = ()

            def f(): Unit = choose()
            """.trimIndent(),
        )

        assertDiagnostic(result, "ambiguous effect row")
    }

    @Test
    fun `warns about unused handler clauses`() {
        val result = check(
            """
            effect ask {
              def ask(): Int
            }

            effect tell {
              def tell(value: Int): Unit
            }

            def f(): Int = {
              handle {
                ask()
              } with {
                ask() -> resume(1)
                tell(value) -> resume(())
              }
            }
            """.trimIndent(),
        )

        assertWarning(result, "unused handler clause for operation 'tell'")
    }

    @Test
    fun `checks multi-shot resumes`() {
        val result = check(
            """
            effect ask {
              def ask(): Int
            }

            def f(): Int = {
              handle {
                ask() + 1
              } with {
                ask() -> resume(1) + resume(1)
              }
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks expose dictionaries`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            expose IntShow: Show[Int] {
              def show(value: Int): String = "${'$'}value"
            }

            def render(value: Int, show: Show[Int]): String = show.show(value)
            def result(): String = render(1, IntShow)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks generic expose dictionaries`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            expose IntShow: Show[Int] {
              def show(value: Int): String = "${'$'}value"
            }

            expose listShow[A](show: Show[A]): Show[List[A]] {
              def show(value: List[A]): String = "list"
            }

            def use(): Show[List[Int]] = listShow(IntShow)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects incomplete expose dictionaries`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            expose MissingShow: Show[Int] {
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Missing member 'show' for trait 'Show'")
    }

    @Test
    fun `rejects mismatched expose members`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            expose BadShow: Show[Int] {
              def show(value: String): String = value
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `rejects extra expose members`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            expose BadShow: Show[Int] {
              def show(value: Int): String = "${'$'}value"
              def extra(): Int = 1
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Member 'extra' is not part of trait 'Show'")
    }

    @Test
    fun `checks local expose dictionaries`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            def render(): String = {
              expose LocalShow: Show[Int] {
                def show(value: Int): String = "${'$'}value"
              }
              LocalShow.show(1)
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks generic local expose dictionaries`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            def render[A](value: A): String = {
              expose LocalShow: Show[A] {
                def show(input: A): String = "value"
              }
              LocalShow.show(value)
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `captures locals in local expose dictionaries`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            def render(prefix: String): String = {
              expose LocalShow: Show[Int] {
                def show(value: Int): String = prefix + "${'$'}value"
              }
              LocalShow.show(1)
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `weakens function types in annotations`() {
        val result = check(
            """
            def function(): (Int) -> Int @io = (value: Int) => value

            def local(): Int @io = {
              let annotated: (Int) -> Int @io = (value: Int) => value
              annotated(1)
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `treats state bindings as pure`() {
        val result = check(
            """
            def counter(): Int @pure = {
              let count: Int by state(initial = 0)
              count = count + 1
              count
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects concrete effects added to rigid row variables`() {
        val result = check(
            """
            effect ask {
              def ask(): Int
            }

            def f[E](): Unit @(io | E) = ask()
            """.trimIndent(),
        )

        assertDiagnostic(result, "Unhandled effect 'ask'")
    }

    @Test
    fun `rejects open effect rows under closed annotations`() {
        val result = check(
            """
            def f[E](action: () -> Unit @E): Unit @io = action()
            """.trimIndent(),
        )

        assertDiagnostic(result, "Effect row is too open for the annotation")
    }

    @Test
    fun `checks class trait implementations`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            class IntShow() :: Show[Int] {
              override def show(value: Int): String = "${'$'}value"
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects mismatched class trait implementations`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            class BadShow() :: Show[Int] {
              override def show(value: String): String = value
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `checks HKT dictionary targets`() {
        val result = check(
            """
            trait Tag[F[_]] {
              def tag(): Int
            }

            expose ListTag: Tag[List] {
              def tag(): Int = 1
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects incomplete class trait implementations`() {
        val result = check(
            """
            trait Show[A] {
              def show(value: A): String
            }

            class IntShow() :: Show[Int] {
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Missing member 'show' for trait 'Show'")
    }

    @Test
    fun `accepts class and trait upcasts`() {
        val result = check(
            """
            open class Base {
              open def name(): String @pure = "base"
            }

            class Child() :: Base()

            trait Show {
              def show(): String @pure = "show"
            }

            class Shown() :: Show { }

            def takesBase(value: Base): String = value.name()
            def takesShow(value: Show): String = value.show()
            def use(): String = takesBase(Child()) + takesShow(Shown())
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `infers a type constructor from a value argument`() {
        val result = check(
            """
            trait Functor[F[_]] {
              def map[A, B](fa: F[A], f: (A) -> B): F[B] @pure
            }

            enum Box[A] {
              case Empty
              case Full(value: A)
            }

            object BoxFunctor :: Functor[Box] {
              override def map[A, B](fa: Box[A], f: (A) -> B): Box[B] @pure =
                match (fa) {
                  case Empty -> Empty
                  case Full(value) -> Full(f(value))
                }
            }

            def widen[F[_]](value: F[Int], dict: Functor[F]): F[Int] @pure = dict.map(value, (x) => x + 1)

            def use(value: Box[Int]): Box[Int] @pure = widen(value, BoxFunctor)

            def etaToDict(dict: Functor[[X] =>> Box[X]]): Functor[Box] @pure = dict

            def etaFromDict(dict: Functor[Box]): Functor[[X] =>> Box[X]] @pure = dict
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects value arguments that disagree with the inferred constructor`() {
        val result = check(
            """
            trait Functor[F[_]] {
              def map[A, B](fa: F[A], f: (A) -> B): F[B] @pure
            }

            enum Box[A] {
              case Empty
              case Full(value: A)
            }

            object BoxFunctor :: Functor[Box] {
              override def map[A, B](fa: Box[A], f: (A) -> B): Box[B] @pure =
                match (fa) {
                  case Empty -> Empty
                  case Full(value) -> Full(f(value))
                }
            }

            def widen[F[_]](value: F[Int], dict: Functor[F]): F[Int] @pure = dict.map(value, (x) => x + 1)

            def wrong(text: String): Box[Int] @pure = widen(text, BoxFunctor)
            """.trimIndent(),
        )

        assertTrue(result.diagnostics.any { it.warningLevel == WarningLevel.ERROR })
    }

    @Test
    fun `infers type constructor arguments from a supertrait dictionary`() {
        val result = check(
            """
            trait Functor[F[_]] {
              def map[A, B](fa: F[A], f: (A) -> B): F[B] @pure
            }

            trait Monad[F[_]] :: Functor[F] {
              override def map[A, B](fa: F[A], f: (A) -> B): F[B] @pure
              def point[A](value: A): F[A] @pure
            }

            enum Box[A] {
              case Empty
              case Full(value: A)
            }

            object BoxMonad :: Monad[Box] {
              override def map[A, B](fa: Box[A], f: (A) -> B): Box[B] @pure =
                match (fa) {
                  case Empty -> Empty
                  case Full(value) -> Full(f(value))
                }

              override def point[A](value: A): Box[A] @pure = Full(value)
            }

            def widen[F[_]](dict: Functor[F], value: F[Int]): F[Int] @pure = dict.map(value, (x) => x + 1)

            def viaMonad(value: Box[Int]): Box[Int] @pure = widen(BoxMonad, value)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `accepts trait default methods`() {
        val result = check(
            """
            trait Named {
              def name(): String @pure = "named"
            }

            class Thing() :: Named { }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `resolves outer type parameters in local declarations`() {
        val result = check(
            """
            def f[A](value: A): A = {
              let copy: A = value
              def identity(input: A): A = input
              identity(copy)
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks exhaustive enum matches`() {
        val result = check(
            """
            enum Option[A] {
              case None
              case Some(value: A)
            }

            def unwrap(value: Option[Int]): Int =
              match (value) {
                case Some(number) -> number
                case None -> 0
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports missing enum cases`() {
        val result = check(
            """
            enum Option[A] {
              case None
              case Some(value: A)
            }

            def unwrap(value: Option[Int]): Int =
              match (value) {
                case Some(number) -> number
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "missing case None")
    }

    @Test
    fun `reports missing boolean cases`() {
        val result = check(
            """
            def f(value: Bool): Int =
              match (value) {
                case true -> 1
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "missing case false")
    }

    @Test
    fun `requires a default for infinite types`() {
        val result = check(
            """
            def f(value: Int): Int =
              match (value) {
                case 0 -> 0
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "add a default branch")
    }

    @Test
    fun `accepts a default for infinite types`() {
        val result = check(
            """
            def f(value: Int): Int =
              match (value) {
                case 0 -> 0
                default -> 1
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `warns about unreachable branches`() {
        val result = check(
            """
            def f(value: Int): Int =
              match (value) {
                default -> 0
                case 1 -> 1
              }
            """.trimIndent(),
        )

        assertWarning(result, "this branch is unreachable")
    }

    @Test
    fun `does not let guarded branches cover the match`() {
        val result = check(
            """
            def f(value: Bool): Int =
              match (value) {
                case true if value -> 1
                case false -> 0
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "missing case true")
    }

    @Test
    fun `checks or-pattern coverage`() {
        val result = check(
            """
            enum Color {
              case Red
              case Blue
            }

            def f(value: Color): Int =
              match (value) {
                case Red | Blue -> 1
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `accepts empty matches on empty enums`() {
        val result = check(
            """
            enum Void {
            }

            def f(value: Void): Int =
              match (value) {
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports a default branch that is not last`() {
        val result = check(
            """
            def f(value: Bool): Int =
              match (value) {
                default -> 0
                case true -> 1
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Default branch must be the last branch")
    }

    @Test
    fun `reports duplicate default branches`() {
        val result = check(
            """
            def f(value: Bool): Int =
              match (value) {
                default -> 0
                default -> 1
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Only one default branch is allowed")
    }

    @Test
    fun `rejects refutable let patterns`() {
        val result = check(
            """
            enum Option[A] {
              case None
              case Some(value: A)
            }

            def unwrap(value: Option[Int]): Int = {
              let Some(number) = value
              number
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "refutable pattern in let")
    }

    @Test
    fun `accepts single-constructor let patterns`() {
        val result = check(
            """
            enum Box[A] {
              case Only(value: A)
            }

            def unwrap(value: Box[Int]): Int = {
              let Only(number) = value
              number
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks self tail recursion`() {
        val result = check(
            """
            tailrec def loop(value: Int): Int =
              if (value == 0) 0 else loop(value - 1)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects non-tail recursive calls`() {
        val result = check(
            """
            tailrec def sum(value: Int): Int =
              if (value == 0) 0 else value + sum(value - 1)
            """.trimIndent(),
        )

        assertDiagnostic(result, "is not in tail position")
    }

    @Test
    fun `accepts tail recursion through match`() {
        val result = check(
            """
            tailrec def loop(value: Int): Int =
              match (value) {
                case 0 -> 0
                default -> loop(value - 1)
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects tail recursion inside handler actions`() {
        val result = check(
            """
            effect ask {
              def ask(): Unit
            }

            tailrec def loop(value: Int): Int =
              handle {
                ask()
                if (value == 0) 0 else loop(value - 1)
              } with {
                ask() -> resume(())
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "is not in tail position")
    }

    @Test
    fun `rejects tail recursion inside handler clauses`() {
        val result = check(
            """
            effect ask {
              def ask(): Int
            }

            tailrec def loop(value: Int): Int =
              handle {
                if (value == 0) 0 else ask()
              } with {
                ask() -> loop(value - 1)
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "is not in tail position")
    }

    @Test
    fun `rejects tail recursion inside catch actions`() {
        val result = check(
            """
            tailrec def loop(value: Int): Int @exn =
              catch {
                if (value == 0) 0 else loop(value - 1)
              } with {
                message -> 0
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "is not in tail position")
    }

    @Test
    fun `rejects tail recursion inside catch handlers`() {
        val result = check(
            """
            tailrec def loop(value: Int): Int @exn =
              catch {
                throw "boom"
              } with {
                message -> loop(value - 1)
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "is not in tail position")
    }

    @Test
    fun `accepts effects before a tail recursive call`() {
        val result = check(
            """
            tailrec def loop(value: Int): Int @io =
              if (value == 0) 0 else {
                println("step")
                loop(value - 1)
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects tail recursion inside lambdas`() {
        val result = check(
            """
            tailrec def loop(value: Int): Int = {
              let next = () => loop(value - 1)
              next()
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "is not in tail position")
    }

    @Test
    fun `checks throw and catch`() {
        val result = check(
            """
            def mayFail(flag: Bool): Int @exn =
              if (flag) throw "boom" else 1

            def recover(flag: Bool): Int =
              catch { mayFail(flag) } with { message -> 42 }

            def main(): Unit @io = println("${'$'}{recover(true)}")
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports uncaught exn in main`() {
        val result = check(
            """
            def boom(): Int @exn = throw "boom"

            def main(): Unit @io = println("${'$'}{boom()}")
            """.trimIndent(),
        )

        assertDiagnostic(result, "Unhandled effect 'exn[String]'")
    }

    @Test
    fun `accepts structured exception payloads`() {
        val result = check(
            """
            enum AppError {
              case Missing(name: String)
              case Denied(code: Int)
            }

            def code(error: AppError): Int = match (error) {
              case Missing(name) -> 0
              case Denied(value) -> value
            }

            def load(): Int =
              catch {
                throw Missing("config")
              } with {
                error -> code(error)
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects mixed exception payloads in one catch`() {
        val result = check(
            """
            def fail(flag: Bool): Int =
              catch {
                if (flag) throw 1 else throw "boom"
              } with {
                error -> 0
              }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected Int, found String")
    }

    @Test
    fun `accepts multiple exception payload types`() {
        val result = check(
            """
            enum AppError {
              case Missing(name: String)
            }

            def missing(): Nothing @exn[AppError] = throw Missing("config")

            def badCode(): Nothing @exn[Int] = throw 42

            def describe(): String = {
              let first = catch {
                missing()
              } with {
                error -> match (error) {
                  case Missing(name) -> name
                }
              }
              let second = catch {
                badCode()
              } with {
                error -> "code"
              }
              first + second
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `accepts inferred exception payloads`() {
        val result = check(
            """
            def fail(): Nothing = throw true

            def recover(): String =
              catch {
                fail()
              } with {
                error -> if (error) "yes" else "no"
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `accepts generic exception payload annotations`() {
        val result = check(
            """
            def fail[A](error: A): Nothing @exn[A] = throw error

            def recover[A](value: A): A =
              catch {
                fail(value)
              } with {
                error -> error
              }

            def useInt(): Int = recover(42)

            def useString(): String = recover("boom")
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `unifies exception payloads through call sites`() {
        val result = check(
            """
            def fail[A](x: A): Nothing @exn[A] = throw x

            def onInt(x: Int): Nothing @exn[Int] = fail(x)

            def onString(x: String): Nothing @exn[String] = fail(x)

            def run(f: () -> Int @exn[Int]): Int @exn[Int] = f()
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects mismatched exception payloads in function types`() {
        val result = check(
            """
            def run(f: () -> Int @exn[Int]): Int @exn[Int] = f()

            def bad(): Int @exn[String] = throw "boom"

            def use(): Int = run(bad)
            """.trimIndent(),
        )

        assertDiagnostic(result, "Unhandled effect 'exn[String]'")
    }

    @Test
    fun `accepts bare exn annotations with inferred payloads`() {
        val result = check(
            """
            def fail[A](error: A): Nothing @exn = throw error

            def onInt(x: Int): Nothing @exn[Int] = fail(x)

            def onString(x: String): Nothing @exn[String] = fail(x)
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `keeps unthrown exception payloads polymorphic`() {
        val result = check(
            """
            def quiet(): Unit @exn = ()

            def asInt(): Unit =
              catch {
                quiet()
              } with {
                error -> {
                  let value: Int = error
                  ()
                }
              }

            def asString(): Unit =
              catch {
                quiet()
              } with {
                error -> {
                  let text: String = error
                  ()
                }
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks Nothing in branch positions`() {
        val result = check(
            """
            def fail(flag: Bool): Int @exn =
              if (flag) throw "boom" else 42
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks catch handler effects`() {
        val result = check(
            """
            def boom(): Int @exn = throw "boom"

            def main(): Unit @io = {
              let value = catch {
                boom()
              } with {
                message -> {
                  println(message)
                  7
                }
              }
              println("${'$'}{value}")
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `checks catch result types`() {
        val result = check(
            """
            def boom(): Int @exn = throw "boom"

            def recover(): String =
              catch { boom() } with { message -> 42 }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Expected String, found Int")
    }

    @Test
    fun `checks imported external types`() {
        val result = check(
            """
            using natsu.collection.{Option, Seq}

            def f(value: Option[Int]): Int = 0
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    private fun check(text: String): TypeCheckResult = TestPlatform.check(text)

    private fun assertNoErrors(result: TypeCheckResult) = TestPlatform.assertNoDiagnostics(result.diagnostics)

    private fun assertWarning(result: TypeCheckResult, message: String) =
        TestPlatform.assertWarning(result.diagnostics, message)

    private fun assertDiagnostic(result: TypeCheckResult, message: String) =
        TestPlatform.assertDiagnostic(result.diagnostics, message)
}
