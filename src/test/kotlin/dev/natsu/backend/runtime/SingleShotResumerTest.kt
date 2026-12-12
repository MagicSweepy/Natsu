package dev.natsu.backend.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SingleShotResumerTest {
    private class CountingCont : Cont(null, null) {
        var runs = 0

        override fun run(value: Any?): Step {
            runs++
            return Step.done(value)
        }
    }

    @Test
    fun `allows one resumption and rejects the second`() {
        val inner = CountingCont()
        val resumer = SingleShotResumer(inner, "demo.nat", 3, 9)
        assertEquals(1, resumer.invoke(1).value)
        val error = assertFailsWith<NatsuRuntimeException> { resumer.invoke(2) }
        assertTrue(error.message!!.contains("more than once"))
        assertEquals(1, inner.runs)
    }

    @Test
    fun `checks are enabled unless explicitly disabled`() {
        val property = System.getProperty("natsu.checks")?.lowercase()
        val environment = System.getenv("NATSU_RUNTIME_CHECKS")?.lowercase()
        if (property == "false" || environment == "0") return
        assertTrue(NatsuRuntime.checks)
    }
}
