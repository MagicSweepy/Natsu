package dev.natsu.builtin

import dev.natsu.backend.runtime.NatsuRuntime
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BuiltinsTest {
    @Test
    fun `keeps builtin names unique`() {
        assertEquals(Builtins.all.size, Builtins.all.map { it.name }.toSet().size)
    }

    @Test
    fun `runtime methods take and return objects`() {
        val methods = NatsuRuntime::class.java.declaredMethods
        Builtins.all.forEach { builtin ->
            val expected = builtin.arity + if (builtin.withSpan) 3 else 0
            val candidates = methods.filter { it.name == builtin.name }
            val method = candidates.firstOrNull { it.parameterCount == expected }
            assertNotNull(method, "'${builtin.name}' has no runtime method with $expected parameter(s)")
            assertTrue(Modifier.isStatic(method.modifiers), "'${builtin.name}' must be a static method")
            val nonObject = method.parameterTypes.take(builtin.arity).filter { it != java.lang.Object::class.java }
            assertTrue(nonObject.isEmpty(), "'${builtin.name}' takes non-Object parameter(s): $nonObject")
            assertEquals(java.lang.Object::class.java, method.returnType, "'${builtin.name}' must return Object")
        }
    }
}
