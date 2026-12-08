package dev.natsu.diagnostic

import dev.natsu.source.SourceFile
import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiagnosticTest {
    @Test
    fun `tracks CRLF line positions`() {
        val source = SourceFile("test.nat", "a\r\nbc\n")

        assertEquals(1, source.position(0).line)
        assertEquals(1, source.position(0).column)
        assertEquals(2, source.position(3).line)
        assertEquals(1, source.position(3).column)
        assertEquals(2, source.position(4).line)
        assertEquals(2, source.position(4).column)
        assertEquals("a", source.lineText(1))
        assertEquals("bc", source.lineText(2))
    }

    @Test
    fun `snapshots parser diagnostics`() {
        val source = SourceFile("parser/errors.nat", TestPlatform.fixture("parser/errors.nat"))
        val result = TestPlatform.parse(source.text, source.path)
        val rendered = result.diagnostics.joinToString("\n\n") { DiagnosticRenderer.render(source, it) }

        TestPlatform.assertSnapshot("parser/errors.diag", rendered)
    }

    @Test
    fun `renders a caret at the offending source position`() {
        val source = SourceFile("test.nat", "let x = #\n")
        val result = TestPlatform.parse(source.text, source.path)
        val diagnostic = result.diagnostics.first { it.message.startsWith("Unrecognized character") }
        val rendered = DiagnosticRenderer.render(source, diagnostic)

        assertTrue(rendered.startsWith("test.nat:1:9: error: Unrecognized character '#'"), rendered)
        assertTrue(rendered.contains("\nlet x = #\n"), rendered)
        assertTrue(rendered.contains("        ^"), rendered)
    }
}
