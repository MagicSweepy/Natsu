package dev.natsu.scope

import dev.natsu.test.TestPlatform
import kotlin.test.Test

class ResolveModuleTest {
    @Test
    fun `imports an enum together with its cases`() {
        val library = module(
            "a.nat",
            """
            namespace a

            enum Option[A] {
              case None
              case Some(value: A)
            }
            """.trimIndent(),
        )
        val result = module(
            "b.nat",
            """
            namespace b

            using a.Option

            def unwrap(value: Option[Int]): Int =
              match (value) {
                case Some(n) -> n
                case None -> 0
              }
            """.trimIndent(),
            library,
        )

        assertNoErrors(result)
    }

    @Test
    fun `imports an effect together with its operations`() {
        val library = module(
            "a.nat",
            """
            namespace a

            effect ask {
              def ask(): Int
            }
            """.trimIndent(),
        )
        val result = module(
            "b.nat",
            """
            namespace b

            using a.ask

            def f(): Int = ask()
            """.trimIndent(),
            library,
        )

        assertNoErrors(result)
    }

    @Test
    fun `imports a wildcard`() {
        val library = module(
            "a.nat",
            """
            namespace a

            enum Option[A] {
              case None
              case Some(value: A)
            }

            let value: Int = 1
            """.trimIndent(),
        )
        val result = module(
            "b.nat",
            """
            namespace b

            using a.*

            def f(value: Option[Int]): Int = value
            """.trimIndent(),
            library,
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports ambiguous imports`() {
        val first = module("a.nat", "namespace a\n\nlet value: Int = 1")
        val second = module("c.nat", "namespace c\n\nlet value: Int = 2")
        val result = module(
            "b.nat",
            """
            namespace b

            using a.value
            using c.value

            def f(): Int = value
            """.trimIndent(),
            first,
            second,
        )

        assertDiagnostic(result, "Ambiguous import 'value'")
    }

    @Test
    fun `reports unknown imported names`() {
        val library = module("a.nat", "namespace a\n\nlet value: Int = 1")
        val result = module(
            "b.nat",
            """
            namespace b

            using a.missing
            """.trimIndent(),
            library,
        )

        assertDiagnostic(result, "Unknown import 'missing' in module 'a'")
    }

    @Test
    fun `accepts imports from modules outside the table`() {
        val result = module(
            "b.nat",
            """
            namespace b

            using natsu.collection.{Option, Seq}

            def f(value: Option[Int]): Int = 0
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects private top-level names across files`() {
        val library = module(
            "a.nat",
            """
            namespace a

            private let secret: Int = 1
            """.trimIndent(),
        )
        val result = module(
            "b.nat",
            """
            namespace b

            using a.secret

            def f(): Int = secret
            """.trimIndent(),
            library,
        )

        assertDiagnostic(result, "private name 'secret' is not accessible here")
    }

    @Test
    fun `does not export private names through wildcard imports`() {
        val library = module(
            "a.nat",
            """
            namespace a

            private let secret: Int = 1

            let visible: Int = 2
            """.trimIndent(),
        )
        val result = module(
            "b.nat",
            """
            namespace b

            using a.*

            def f(): Int = secret
            """.trimIndent(),
            library,
        )

        assertDiagnostic(result, "Unknown name 'secret'")
    }

    @Test
    fun `imports internal names across modules`() {
        val library = module(
            "a.nat",
            """
            namespace a

            internal def helper(): Int = 1
            """.trimIndent(),
        )
        val result = module(
            "b.nat",
            """
            namespace b

            using a.helper

            def f(): Int = helper()
            """.trimIndent(),
            library,
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects package names outside the namespace`() {
        val library = module(
            "a.nat",
            """
            namespace a

            package let shared: Int = 1

            def own(): Int = shared
            """.trimIndent(),
        )
        val result = module(
            "b.nat",
            """
            namespace b

            using a.shared

            def f(): Int = shared
            """.trimIndent(),
            library,
        )

        assertDiagnostic(result, "package-visible name 'shared' is outside namespace b")
    }

    @Test
    fun `accepts internal names across files`() {
        val library = module(
            "a.nat",
            """
            namespace a

            internal let inside: Int = 1
            """.trimIndent(),
        )
        val result = module(
            "b.nat",
            """
            namespace b

            using a.inside

            def f(): Int = inside
            """.trimIndent(),
            library,
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects protected top-level declarations`() {
        val result = module(
            "a.nat",
            """
            namespace a

            protected let value: Int = 1
            """.trimIndent(),
        )

        assertDiagnostic(result, "Top-level declarations cannot be protected")
    }

    @Test
    fun `reports cyclic inheritance`() {
        val result = module(
            "a.nat",
            """
            namespace a

            class First() :: Second
            class Second() :: First
            """.trimIndent(),
        )

        assertDiagnostic(result, "Cyclic inheritance involving")
    }

    @Test
    fun `rejects private object members`() {
        val result = module(
            "a.nat",
            """
            namespace a

            object Config {
              private let name: String = "natsu"
            }

            def name(): String = Config.name
            """.trimIndent(),
        )

        assertDiagnostic(result, "private member 'name' is not accessible here")
    }

    @Test
    fun `allows protected members in subclasses`() {
        val result = module(
            "a.nat",
            """
            namespace a

            open class Base(protected let x: Int) {
              protected def secret(): Int = x
            }

            class Child(y: Int) :: Base(y) {
              def test(): Int = secret() + x + super.secret()
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `rejects private constructors across files`() {
        val library = module(
            "a.nat",
            """
            namespace a

            class User private(let name: String)
            """.trimIndent(),
        )
        val result = module(
            "b.nat",
            """
            namespace b

            using a.User

            def f(): User = User("natsu")
            """.trimIndent(),
            library,
        )

        assertDiagnostic(result, "private name 'User' is not accessible here")
    }

    @Test
    fun `resolves qualified type references`() {
        val library = module(
            "a.nat",
            """
            namespace a

            enum Option[A] {
              case None
              case Some(value: A)
            }
            """.trimIndent(),
        )
        val result = module(
            "b.nat",
            """
            namespace b

            def f(value: a.Option[Int]): Int = 0
            """.trimIndent(),
            library,
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports unknown types`() {
        val result = module("a.nat", "namespace a\n\ndef f(value: Missing): Int = 0")

        assertDiagnostic(result, "Unknown type 'Missing'")
    }

    @Test
    fun `binds type parameters and type lambdas`() {
        val result = module(
            "a.nat",
            """
            namespace a

            trait Functor[F[_]]

            enum Option[A] {
              case None
              case Some(value: A)
            }

            def id[A](value: A): A = value

            def use(functor: Functor[[X] =>> Option[X]]): Int = 0
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports top-level values referenced before their declaration`() {
        val result = module(
            "a.nat",
            """
            namespace a

            let first: Int = second
            let second: Int = 1
            """.trimIndent(),
        )

        assertDiagnostic(result, "Top-level value 'second' cannot be referenced before its declaration")
    }

    @Test
    fun `reports lazy top-level values referenced before their declaration`() {
        val result = module(
            "a.nat",
            """
            namespace a

            lazy let first: Int = second
            let second: Int = 1
            """.trimIndent(),
        )

        assertDiagnostic(result, "Top-level value 'second' cannot be referenced before its declaration")
    }

    @Test
    fun `allows functions to reference later top-level values`() {
        val result = module(
            "a.nat",
            """
            namespace a

            def f(): Int = later
            let later: Int = 1
            """.trimIndent(),
        )

        assertNoErrors(result)
    }

    @Test
    fun `reports visibility modifiers on local declarations`() {
        val result = module(
            "a.nat",
            """
            namespace a

            def f(): Int = {
              private let x = 1
              x
            }
            """.trimIndent(),
        )

        assertDiagnostic(result, "Local declarations cannot have a visibility modifier")
    }

    private fun module(path: String,
                       text: String,
                       vararg libraries: ResolveResult): ResolveResult =
        TestPlatform.resolve(text, path, libraries.toList())

    private fun assertNoErrors(result: ResolveResult) = TestPlatform.assertNoErrors(result.diagnostics)

    private fun assertDiagnostic(result: ResolveResult, message: String) =
        TestPlatform.assertDiagnostic(result.diagnostics, message)
}
