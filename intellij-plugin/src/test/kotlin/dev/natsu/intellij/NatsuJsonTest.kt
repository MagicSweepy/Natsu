package dev.natsu.intellij

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class NatsuJsonTest {
    @Test
    fun `parses diagnostics emitted by natsu check`() {
        val parsed = NatsuJson.parseDiagnostics(
            """[{"file":"D:\\work\\app.nat","start":12,"end":17,"line":3,"column":4,"severity":"error","message":"Unknown name \"x\"\nnext"}]""",
        )
        val diagnostics = assertNotNull(parsed)
        assertEquals(1, diagnostics.size)
        val diagnostic = diagnostics.single()
        assertEquals("D:\\work\\app.nat", diagnostic.file)
        assertEquals(12, diagnostic.start)
        assertEquals(17, diagnostic.end)
        assertEquals(3, diagnostic.line)
        assertEquals(4, diagnostic.column)
        assertEquals("error", diagnostic.severity)
        assertEquals("Unknown name \"x\"\nnext", diagnostic.message)
    }

    @Test
    fun `parses an empty diagnostics array`() {
        assertEquals(emptyList(), NatsuJson.parseDiagnostics("[]"))
    }

    @Test
    fun `rejects malformed json`() {
        assertNull(NatsuJson.parseDiagnostics("{"))
        assertNull(NatsuJson.parseDiagnostics("not json"))
    }
}
