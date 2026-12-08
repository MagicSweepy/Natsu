package dev.natsu.core

import dev.natsu.test.TestPlatform
import dev.natsu.type.TypePrinter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CoreLoweringTest {
    @Test
    fun `lowers functions and calls to ANF`() {
        val program = lower(
            """
            def add(a: Int, b: Int): Int = a + b
            def twice(value: Int): Int = add(value, value)
            """.trimIndent(),
        )

        val add = function(program, "add")
        assertEquals(2, add.params.size)
        assertIs<CBinary>(add.body)

        val twice = function(program, "twice")
        val body = assertIs<CApply>(twice.body)
        assertEquals(2, body.arguments.size)
        assertIs<CVarAtom>(body.callee)
        assertEquals("Int", TypePrinter.print(twice.resultType))
    }

    @Test
    fun `let-binds nested calls`() {
        val program = lower(
            """
            def add(a: Int, b: Int): Int = a + b
            def calc(): Int = add(add(1, 2), 3)
            """.trimIndent(),
        )

        val body = function(program, "calc").body
        val let = assertIs<CLet>(body)
        assertIs<CApply>(let.value)
        val apply = assertIs<CApply>(let.body)
        assertEquals(2, apply.arguments.size)
        val first = assertIs<CStrictArgument>(apply.arguments[0])
        assertIs<CVarAtom>(first.atom)
        val second = assertIs<CStrictArgument>(apply.arguments[1])
        assertIs<CIntAtom>(second.atom)
    }

    @Test
    fun `lowers handlers and resume`() {
        val program = lower(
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
            """.trimIndent(),
        )

        val handle = assertIs<CHandle>(function(program, "answer").body)
        assertEquals(1, handle.clauses.size)
        assertEquals("ask", handle.clauses[0].operation)
        assertIs<CApply>(handle.clauses[0].body)
        assertIs<CLet>(handle.action)
    }

    @Test
    fun `lowers state bindings and assignments`() {
        val program = lower(
            """
            def counter(): Int = {
              let count by state(initial = 0)
              count = count + 1
              count
            }
            """.trimIndent(),
        )

        val state = assertIs<CStateLet>(function(program, "counter").body)
        assertTrue(contains(state.body, CStateSet::class.java))
        assertTrue(contains(state.body, CStateGet::class.java))
    }

    @Test
    fun `lowers throw and catch`() {
        val program = lower(
            """
            def boom(): Int @exn = throw "boom"

            def recover(): Int =
              catch {
                boom()
              } with {
                message -> 42
              }
            """.trimIndent(),
        )

        assertIs<CThrow>(function(program, "boom").body)
        val caught = assertIs<CCatch>(function(program, "recover").body)
        assertEquals("message", caught.binding)
        assertIs<CApply>(caught.action)
    }

    @Test
    fun `lowers local functions`() {
        val program = lower(
            """
            def outer(): Int = {
              def inner(): Int = 1
              inner()
            }
            """.trimIndent(),
        )

        val body = function(program, "outer").body
        assertIs<CLetFun>(body)
        assertIs<CApply>(body.rest)
    }

    @Test
    fun `lowers declarations`() {
        val program = lower(
            """
            enum Option {
              case None
              case Some(value: Int)
            }

            effect ask {
              def ask(): Int
            }

            trait Show {
              def show(): String = "trait"
            }

            expose IntShow: Show {
              def show(): String = "1"
            }

            object Util {
              let base: Int = 1
            }

            open class Base(let value: Int) {
              let doubled: Int = value * 2
            }

            class Child(value: Int) :: Base(value + 1)
            """.trimIndent(),
        )

        assertEquals(2, program.classes.size)
        val child = program.classes.first { it.name == "Child" }
        assertEquals("Base", child.parent?.name)
        assertEquals(1, child.parent?.arguments?.size)
        assertEquals(2, program.enums.single().cases.size)
        assertEquals("Some", program.enums.single().cases[1].name)
        assertEquals("ask", program.effects.single().operations.single().name)
        assertEquals("show", program.traits.single().methods.single().name)
        assertEquals("IntShow", program.exposes.single().name)
        assertEquals("base", program.objects.single().fields.single().name)
    }

    @Test
    fun `lowers by-name arguments and forces`() {
        val program = lower(
            """
            def twice(value: => Int): Int = value + value
            def main(): Int = twice(1 + 2)
            """.trimIndent(),
        )

        val body = function(program, "twice").body
        val first = assertIs<CLet>(body)
        assertIs<CForce>(first.value)
        val second = assertIs<CLet>(first.body)
        assertIs<CForce>(second.value)

        val apply = assertIs<CApply>(function(program, "main").body)
        assertIs<CDeferredArgument>(apply.arguments.single())
    }

    @Test
    fun `lowers lazy and destructuring lets`() {
        val program = lower(
            """
            def main(): Int = {
              lazy let cached: Int = 1
              let (first, second) = (1, 2)
              cached + first + second
            }
            """.trimIndent(),
        )

        val lazyLet = assertIs<CLazyLet>(function(program, "main").body)
        val patternLet = assertIs<CLetPattern>(lazyLet.body)
        assertIs<CTuplePattern>(patternLet.pattern)
    }

    @Test
    fun `lowers local objects and exposes`() {
        val program = lower(
            """
            trait Show {
              def show(): String
            }

            def main(): String = {
              object Local {
                let value: String = "local"
              }
              expose LocalShow: Show {
                def show(): String = Local.value
              }
              Local.value
            }
            """.trimIndent(),
        )

        val objectLet = assertIs<CLet>(function(program, "main").body)
        assertIs<CObjectLiteral>(objectLet.value)
        val exposeLet = assertIs<CLet>(objectLet.body)
        assertIs<CExposeLiteral>(exposeLet.value)
    }

    @Test
    fun `lowers local object class parents`() {
        val program = lower(
            """
            open class Base(let value: Int)

            def main(): Int = {
              object Local :: Base(7)
              Local.value
            }
            """.trimIndent(),
        )

        val objectLet = assertIs<CLet>(function(program, "main").body)
        val literal = assertIs<CObjectLiteral>(objectLet.value)
        assertEquals("Base", literal.parent?.name)
        assertEquals(1, literal.parent?.arguments?.size)
    }

    @Test
    fun `lowers object and enum trait members`() {
        val program = lower(
            """
            trait Show {
              def show(): String @pure = "show"
            }

            object Display :: Show {
              override def show(): String @pure = "display"
            }

            enum Kind :: Show {
              case First

              override def show(): String @pure = "kind"
            }
            """.trimIndent(),
        )

        val display = program.objects.single()
        assertEquals(listOf("Show"), display.traits)
        assertEquals("show", display.methods.single().name)

        val kind = program.enums.single()
        assertEquals(listOf("Show"), kind.traits)
        assertEquals("First", kind.cases.single().name)
        assertEquals("show", kind.methods.single().name)
    }

    private fun function(program: CoreProgram, name: String): CFunction
        = program.functions.firstOrNull { it.name == name }
            ?: error("missing core function $name")

    private fun contains(expression: CExpr, type: Class<out CExpr>): Boolean = when (expression) {
        is CLet      -> type.isInstance(expression.value) || type.isInstance(expression.body) ||
            contains(expression.value, type) || contains(expression.body, type)
        is CSeq      -> type.isInstance(expression.head) || type.isInstance(expression.tail) ||
            contains(expression.head, type) || contains(expression.tail, type)
        is CIf       -> type.isInstance(expression.thenBranch) || type.isInstance(expression.elseBranch) ||
            contains(expression.thenBranch, type) || contains(expression.elseBranch, type)
        is CHandle   -> type.isInstance(expression.action) || contains(expression.action, type) ||
            expression.clauses.any { type.isInstance(it.body) || contains(it.body, type) }
        is CCatch    -> type.isInstance(expression.action) || type.isInstance(expression.handler) ||
            contains(expression.action, type) || contains(expression.handler, type)
        is CStateLet -> type.isInstance(expression.initial) || type.isInstance(expression.body) ||
            contains(expression.initial, type) || contains(expression.body, type)
        else         -> false
    }

    private fun lower(text: String): CoreProgram = TestPlatform.lower(text)
}
