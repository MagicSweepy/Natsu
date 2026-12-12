package dev.natsu.syntax

import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParserTest {
    @Test
    fun `parses the decided declaration skeleton`() {
        val result = parse(
            """
            namespace examples.hello
            using natsu.collection.{Seq, Option}

            effect ask {
              def ask(): Int
            }

            trait Show[A] {
              def show(value: A): String
            }

            expose IntShow: Show[Int] {
              def show(value: Int): String = "${'$'}value"
            }

            let defaultName: String = "Natsu"

            def add(a: Int, b: Int): Int = a + b

            def main(): Unit @io = {
              let answer = handle {
                ask() + 1
              } with {
                ask() -> resume(41)
              }
              println("Hello, ${'$'}defaultName")
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
        assertEquals("examples.hello", result.module.namespace?.name?.text)
        assertEquals(1, result.module.usings.size)
        assertEquals(6, result.module.declarations.size)

        val add = assertIs<FunctionDecl>(result.module.declarations[4])
        assertEquals("add", add.name)
        assertEquals(2, add.params.size)
        assertEquals(BinaryOperator.ADD, assertIs<BinaryExpr>(add.body).operator)

        val main = assertIs<FunctionDecl>(result.module.declarations[5])
        val body = assertIs<BlockExpr>(main.body)
        assertEquals(2, body.statements.size)
        assertIs<LetDecl>(assertIs<DeclStatement>(body.statements[0]).declaration)
        val firstStatement = assertIs<ExprStatement>(body.statements[1])
        assertIs<CallExpr>(firstStatement.expression)
    }

    @Test
    fun `parses classes traits objects and super`() {
        val result = parse(
            """
            abstract class Shape {
              abstract def area(): Double
            }

            open class Base(let x: Int) {
              open def describe(): String = "base"
            }

            class Square(let side: Double) :: Shape {
              override def area(): Double = side * side
            }

            class Child(x: Int) :: Base(x) {
              override def describe(): String = super.describe() + " child"
            }

            class User(let name: String)

            object User {
              def anonymous(): User = User("anonymous")
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
        assertEquals(6, result.module.declarations.size)

        val shape = assertIs<ClassDecl>(result.module.declarations[0])
        assertTrue(shape.modifiers.isAbstract)
        assertEquals(1, shape.members.size)

        val base = assertIs<ClassDecl>(result.module.declarations[1])
        assertTrue(base.params[0].isField)
        assertTrue(base.modifiers.isOpen)
        assertTrue(assertIs<FunctionDecl>(base.members[0]).modifiers.isOpen)

        val square = assertIs<ClassDecl>(result.module.declarations[2])
        assertEquals(1, square.parents.size)
        assertEquals("Shape", square.parents[0].name.text)
        assertTrue(assertIs<FunctionDecl>(square.members[0]).modifiers.isOverride)

        val child = assertIs<ClassDecl>(result.module.declarations[3])
        assertEquals(1, child.parents[0].arguments.size)
        val describe = assertIs<FunctionDecl>(child.members[0])
        val describeBody = assertIs<BinaryExpr>(describe.body)
        val superCall = assertIs<CallExpr>(describeBody.left)
        assertIs<SuperExpr>(assertIs<FieldAccessExpr>(superCall.callee).receiver)

        val userClass = assertIs<ClassDecl>(result.module.declarations[4])
        assertTrue(userClass.params[0].isField)
        val companion = assertIs<ObjectDecl>(result.module.declarations[5])
        assertEquals("User", companion.name)
    }

    @Test
    fun `parses HKT declarations and type lambdas`() {
        val result = parse(
            """
            trait Functor[F[_]] {
              def map[A, B](fa: F[A], f: (A) -> B): F[B]
            }

            expose listFunctor: Functor[List] {
              def map[A, B](fa: List[A], f: (A) -> B): List[B] = fa
            }

            def use(f: Functor[[X] =>> Either[String, X]]): Unit = ()
            """.trimIndent(),
        )

        assertNoErrors(result)
        val functor = assertIs<TraitDecl>(result.module.declarations[0])
        assertEquals(1, functor.typeParams[0].kindParams.size)

        val expose = assertIs<ExposeDecl>(result.module.declarations[1])
        val exposeType = assertIs<NamedTypeAST>(expose.type)
        assertEquals("Functor", exposeType.name.text)
        assertEquals("List", assertIs<NamedTypeAST>(exposeType.arguments[0]).name.text)

        val use = assertIs<FunctionDecl>(result.module.declarations[2])
        val functorType = assertIs<NamedTypeAST>(use.params[0].type)
        val lambda = assertIs<TypeLambdaAST>(functorType.arguments[0])
        assertEquals("X", lambda.params[0].name)
        val either = assertIs<NamedTypeAST>(lambda.body)
        assertEquals("Either", either.name.text)
        assertEquals(2, either.arguments.size)
    }

    @Test
    fun `parses local state binding and assignment`() {
        val result = parse(
            """
            def counter(): Int = {
              let count: Int by state(initial = 0)
              count = count + 1
              count
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
        val counter = assertIs<FunctionDecl>(result.module.declarations[0])
        val body = assertIs<BlockExpr>(counter.body)
        val count = assertIs<LetDecl>(assertIs<DeclStatement>(body.statements[0]).declaration)
        assertNotNull(count.byHandler)
        assertIs<AssignExpr>(assertIs<ExprStatement>(body.statements[1]).expression)
    }

    @Test
    fun `parses if lambda and effect rows`() {
        val result = parse(
            """
            def choose(x: Int): Int = if (x > 0) x else -x
            def combine(map: (Int) -> Int @(io | E)): Int @(io | E) = map(1)
            let inc = (x: Int) => x + 1
            """.trimIndent(),
        )

        assertNoErrors(result)
        val choose = assertIs<FunctionDecl>(result.module.declarations[0])
        assertIs<IfExpr>(choose.body)
        assertIs<LambdaExpr>(assertIs<LetDecl>(result.module.declarations[2]).initializer)
        val effect = assertNotNull(assertIs<FunctionDecl>(result.module.declarations[1]).effect)
        assertEquals(listOf("io"), effect.labels.map { it.name })
        assertEquals("E", effect.rowVariable)
    }

    @Test
    fun `parses exception payload annotations`() {
        val result = parse(
            """
            def fail(): Int @(exn[Int], io) = throw 1
            """.trimIndent(),
        )

        assertNoErrors(result)
        val effect = assertNotNull(assertIs<FunctionDecl>(result.module.declarations[0]).effect)
        assertEquals(listOf("exn", "io"), effect.labels.map { it.name })
        val payload = assertIs<NamedTypeAST>(effect.labels[0].arguments.single())
        assertEquals("Int", payload.name.text)
    }

    @Test
    fun `parses visibility variance and constructor modifiers`() {
        val result = parse(
            """
            class Secret private(private let value: Int)

            object Secret {
              private let name = "Natsu"
            }

            trait Producer[+A]
            trait Consumer[-A]
            trait Bi[F[+_, -_]]
            """.trimIndent(),
        )

        assertNoErrors(result)
        val secret = assertIs<ClassDecl>(result.module.declarations[0])
        assertEquals(Visibility.PRIVATE, secret.constructorVisibility)
        assertEquals(Visibility.PRIVATE, secret.params[0].visibility)
        assertTrue(secret.params[0].isField)

        val objectDecl = assertIs<ObjectDecl>(result.module.declarations[1])
        val name = assertIs<LetDecl>(objectDecl.members[0])
        assertEquals(Visibility.PRIVATE, name.modifiers.visibility)

        assertEquals(
            Variance.COVARIANT,
            assertIs<TraitDecl>(result.module.declarations[2]).typeParams[0].variance,
        )
        assertEquals(
            Variance.CONTRAVARIANT,
            assertIs<TraitDecl>(result.module.declarations[3]).typeParams[0].variance,
        )
        val bi = assertIs<TraitDecl>(result.module.declarations[4])
        assertEquals(2, bi.typeParams[0].kindParams.size)
    }

    @Test
    fun `parses package and internal visibility`() {
        val result = parse(
            """
            package class Scoped(package let value: Int)
            internal class Module(internal let value: Int)
            package object Scoped
            internal def helper(): Unit = ()
            """.trimIndent(),
        )

        assertNoErrors(result)
        val scoped = assertIs<ClassDecl>(result.module.declarations[0])
        assertEquals(Visibility.PACKAGE, scoped.modifiers.visibility)
        assertEquals(Visibility.PACKAGE, scoped.params[0].visibility)
        assertTrue(scoped.params[0].isField)

        val moduleClass = assertIs<ClassDecl>(result.module.declarations[1])
        assertEquals(Visibility.INTERNAL, moduleClass.modifiers.visibility)
        assertEquals(Visibility.INTERNAL, moduleClass.params[0].visibility)

        val objectDecl = assertIs<ObjectDecl>(result.module.declarations[2])
        assertEquals(Visibility.PACKAGE, objectDecl.modifiers.visibility)

        val helper = assertIs<FunctionDecl>(result.module.declarations[3])
        assertEquals(Visibility.INTERNAL, helper.modifiers.visibility)
    }

    @Test
    fun `parses enums with cases fields and parents`() {
        val result = parse(
            """
            enum Option[+A] :: Show[Option[A]] {
              case None
              case Some(value: A)
              def show(value: Option[A]): String = "?"
            }

            enum Token {
              case IntLit(value: Int)
              case Ident(String)
              case Eof
            }
            """.trimIndent(),
        )

        assertNoErrors(result)
        val option = assertIs<EnumDecl>(result.module.declarations[0])
        assertEquals(1, option.parents.size)
        assertEquals(listOf("None", "Some"), option.cases.map { it.name })
        assertEquals("value", option.cases[1].fields.single().name)
        assertEquals(1, option.members.size)

        val token = assertIs<EnumDecl>(result.module.declarations[1])
        assertNull(token.cases[1].fields.single().name)
        assertTrue(token.cases[2].fields.isEmpty())
    }

    @Test
    fun `parses tuples projections and destructuring`() {
        val result = parse(
            """
            let pair: (Int, String) = (1, "a")
            def first(): Int = pair.0
            let (a, b) = pair
            """.trimIndent(),
        )

        assertNoErrors(result)
        val pair = assertIs<LetDecl>(result.module.declarations[0])
        assertIs<TupleTypeAST>(pair.type)
        assertIs<TupleExpr>(pair.initializer)

        val first = assertIs<FunctionDecl>(result.module.declarations[1])
        assertIs<TupleIndexExpr>(first.body)

        val destructured = assertIs<LetDecl>(result.module.declarations[2])
        assertIs<TuplePattern>(destructured.pattern)
    }

    @Test
    fun `parses match branches with case guard and default`() {
        val result = parse(
            """
            def describe(value: Option[Int]): String =
              match (value) {
                case None -> "nothing"
                case Some(n) if n > 0 -> "positive"
                default -> "other"
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
        val match = assertIs<MatchExpr>(assertIs<FunctionDecl>(result.module.declarations[0]).body)
        assertEquals(3, match.branches.size)
        assertIs<ConstructorPattern>(match.branches[0].pattern)
        assertNotNull(match.branches[1].guard)
        assertNull(match.branches[2].pattern)
    }

    @Test
    fun `parses lazy lets tailrec functions and by-name parameters`() {
        val result = parse(
            """
            lazy let config: Int = 1

            tailrec def loop(n: Int): Int = loop(n - 1)

            def twice(value: => Int): Int = value + value
            """.trimIndent(),
        )

        assertNoErrors(result)
        assertTrue(assertIs<LetDecl>(result.module.declarations[0]).modifiers.isLazy)
        assertTrue(assertIs<FunctionDecl>(result.module.declarations[1]).modifiers.isTailrec)
        val twice = assertIs<FunctionDecl>(result.module.declarations[2])
        assertIs<ByNeedTypeAST>(twice.params.single().type)
    }

    @Test
    fun `parses throw and catch`() {
        val result = parse(
            """
            def fail(flag: Bool): Int @exn =
              if (flag) throw "boom" else 1

            def recover(): Int =
              catch {
                fail(true)
              } with {
                message -> 42
              }
            """.trimIndent(),
        )

        assertNoErrors(result)
        val fail = assertIs<FunctionDecl>(result.module.declarations[0])
        val condition = assertIs<IfExpr>(fail.body)
        val thrown = assertIs<ThrowExpr>(condition.thenBranch)
        assertEquals("boom", assertIs<StringLiteralExpr>(thrown.value).parts.joinToString("") {
            assertIs<StringTextPart>(it).text
        })

        val recover = assertIs<FunctionDecl>(result.module.declarations[1])
        val caught = assertIs<CatchExpr>(recover.body)
        assertEquals("message", caught.binding)
        val action = assertIs<BlockExpr>(caught.action)
        assertIs<CallExpr>(assertIs<ExprStatement>(action.statements.single()).expression)
    }

    @Test
    fun `reports malformed catch`() {
        assertDiagnostic(
            "def f(): Int = catch { 1 } { message -> 2 }",
            "Expected keyword 'with'",
        )
    }

    @Test
    fun `rejects var bindings`() {
        assertDiagnostic("var x = 1", "(TODO)")
    }

    @Test
    fun `reports missing else and malformed let`() {
        assertDiagnostic(
            "def f(x: Int): Int = if (x > 0) x",
            "An if expression must have an else branch",
        )
        assertDiagnostic(
            "let x =",
            "Expected an expression",
        )
    }

    @Test
    fun `keeps match branches line separated inside call arguments`() {
        val result = parse(
            """
            namespace demo
            def pick(x: Int): Int = choose(1, match (x) {
              case 0 -> 2
              default -> 3
            })
            def body(x: Int): Int = pick({
              let step = x + 1
              step
            })
            """.trimIndent(),
        )
        assertNoErrors(result)

        val pick = assertIs<FunctionDecl>(result.module.declarations[0])
        val call = assertIs<CallExpr>(pick.body)
        assertEquals(2, call.arguments.size)
        val branch = assertIs<MatchExpr>(call.arguments[1].value)
        assertEquals(2, branch.branches.size)

        val body = assertIs<FunctionDecl>(result.module.declarations[1])
        val block = assertIs<BlockExpr>(assertIs<CallExpr>(body.body).arguments.single().value)
        assertEquals(2, block.statements.size)
    }

    private fun assertNoErrors(result: ParseResult) = TestPlatform.assertNoErrors(result.diagnostics)

    private fun assertDiagnostic(
        text: String,
        message: String,
    ) = TestPlatform.assertDiagnostic(TestPlatform.parse(text).diagnostics, message)

    private fun parse(text: String): ParseResult = TestPlatform.parse(text)
}
