package dev.natsu.type

import dev.natsu.compiler.Stdlib
import dev.natsu.scope.SymbolKind
import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrimitiveStdlibTest {
    @Test
    fun `numeric types resolve from the stdlib prelude`() {
        val resolved = TestPlatform.resolve(
            """
            namespace app

            def identity(value: Int): Int = value
            """.trimIndent(),
        )

        assertTrue(resolved.diagnostics.isEmpty(), resolved.diagnostics.joinToString { it.message })
        val targets = resolved.moduleScope.references.map { it.target }.filter { it.name == "Int" }
        assertTrue(targets.isNotEmpty())
        assertTrue(targets.all { it.namespace == "natsu.core" && it.kind == SymbolKind.CLASS })
        assertTrue(resolved.moduleScope.values.lookupLocal("Int") == null)
        assertTrue(resolved.moduleScope.imports.values("Int").none { it.kind == SymbolKind.CONSTRUCTOR })
    }

    @Test
    fun `numeric types are stdlib classes with a Number base`() {
        val checked = TestPlatform.check(
            """
            namespace app

            def identity(value: Int): Int = value
            """.trimIndent(),
        )

        assertTrue(checked.diagnostics.isEmpty(), checked.diagnostics.joinToString { it.message })
        val intInfo = assertNotNull(checked.universe.classes["Int"])
        assertNull(intInfo.constructor)
        assertTrue(intInfo.parents.any { TypeOps.prune(it) == TConst("Number") })
        assertTrue(intInfo.methods.keys.containsAll(setOf("+", "-", "toByte", "toInt", "toLong")))
        assertTrue(checked.universe.classes["Number"] != null)
    }

    @Test
    fun `numeric operators resolve to member declarations`() {
        val checked = TestPlatform.check(
            """
            namespace app

            def add(a: Int, b: Int): Int = a + b
            """.trimIndent(),
        )

        assertTrue(checked.diagnostics.isEmpty(), checked.diagnostics.joinToString { it.message })
        val selection = checked.operatorSelections.values.single()
        assertEquals(OperatorCallKind.MEMBER, selection.kind)
        assertNull(selection.symbol)
        assertEquals("+", selection.name)
        assertEquals(TConst("Int"), TypeOps.prune(selection.type.result))
    }

    @Test
    fun `numeric member conversions work on both backends`() {
        val text = """
            namespace app

            def main(): Unit @io = {
              let i: Int = 300
              println("${'$'}{i.toByte()} ${'$'}{i.toShort()} ${'$'}{i.toLong()}")
              let d: Double = 42.9
              println("${'$'}{d.toInt()} ${'$'}{d.toByte()}")
              let b: Byte = 127
              println("${'$'}{b.toInt()} ${'$'}{b.toShort()}")
            }
        """.trimIndent()
        val interpreted = TestPlatform.run(text)
        val compiled = TestPlatform.runJvm(text)
        assertEquals("44 300 300\n42 42\n127 127\n", interpreted.output)
        assertEquals(interpreted.output, compiled.output)
    }

    @Test
    fun `numeric intrinsic helpers stay internal`() {
        val resolved = TestPlatform.resolve(
            """
            namespace app

            def add(a: Int, b: Int): Int = __numericAdd(a, b)
            """.trimIndent(),
        )

        assertTrue(resolved.diagnostics.any { it.message.contains("Unknown name '__numericAdd'") },
                   resolved.diagnostics.joinToString { it.message })
    }

    @Test
    fun `numeric types cannot be constructed as classes`() {
        val resolved = TestPlatform.resolve(
            """
            namespace app

            def main(): Int = Int(1)
            """.trimIndent(),
        )

        assertTrue(resolved.diagnostics.any { it.message.contains("Unknown name 'Int'") },
                   resolved.diagnostics.joinToString { it.message })
    }

    @Test
    fun `stdlib manifest marks the prelude and primitive types`() {
        assertEquals(listOf("natsu.core"), Stdlib.preludeNamespaces())
        assertEquals(
            setOf("Byte", "Short", "Int", "Long", "Float", "Double"),
            Stdlib.primitiveTypes,
        )
    }
}
