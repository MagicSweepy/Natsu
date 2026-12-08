package dev.natsu.command

import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReplTest {
    @Test
    fun `evaluates expressions incrementally without repeating side effects`() {
        val transcript = transcript("let noise = println(\"once\")", "1 + 1", "2 + 2", ":quit")

        assertEquals(1, occurrences(transcript.out, "once"), transcript.out)
        assertTrue(transcript.out.contains("2 : Int"), transcript.out)
        assertTrue(transcript.out.contains("4 : Int"), transcript.out)
        assertEquals("", transcript.err)
    }

    @Test
    fun `expressions see earlier declarations`() {
        val transcript = transcript("let x: Int = 41", "1 + x", ":quit")

        assertTrue(transcript.out.contains("42 : Int"), transcript.out)
        assertEquals("", transcript.err)
    }

    @Test
    fun `keeps declarations across several expressions`() {
        val transcript = transcript("def double(n: Int): Int = n * 2", "double(21)", "double(2)", ":quit")

        assertTrue(transcript.out.contains("42 : Int"), transcript.out)
        assertTrue(transcript.out.contains("4 : Int"), transcript.out)
        assertEquals("", transcript.err)
    }

    @Test
    fun `supports namespace declarations`() {
        val transcript = transcript("namespace demo", "let a = 1", "a + 1", ":quit")

        assertTrue(transcript.out.contains("2 : Int"), transcript.out)
        assertEquals("", transcript.err)
    }

    @Test
    fun `reuses inferred effects from earlier declarations`() {
        val transcript = transcript(
            "effect Ask { def ask(): Int }",
            "def fetch(): Int = ask()",
            "def run(): Int @io = fetch()",
            "1 + 1",
            ":quit",
        )

        assertTrue(transcript.err.contains("Unhandled effect 'Ask'"), transcript.err)
        assertTrue(transcript.out.contains("2 : Int"), transcript.out)
    }

    @Test
    fun `reuses inferred exception payloads from earlier declarations`() {
        val transcript = transcript(
            "def fail(): Nothing = throw \"boom\"",
            "catch { fail() } with { error -> error }",
            ":quit",
        )

        assertTrue(transcript.out.contains("boom : String"), transcript.out)
        assertEquals("", transcript.err)
    }

    @Test
    fun `rejects only the failing declaration`() {
        val transcript = transcript("let a = 1", "let bad: Int = \"text\"", "a + 1", ":quit")

        assertTrue(transcript.err.contains("Expected Int, found String"), transcript.err)
        assertTrue(transcript.out.contains("2 : Int"), transcript.out)
    }

    @Test
    fun `keeps earlier values after a runtime failure`() {
        val transcript = transcript("let a = 1", "let crash = panic(\"stop\")", "a + 1", ":quit")

        assertTrue(transcript.err.contains("panic: stop"), transcript.err)
        assertTrue(transcript.out.contains("2 : Int"), transcript.out)
    }

    @Test
    fun `rejects a late namespace declaration`() {
        val transcript = transcript("let a = 1", "namespace demo", "a + 1", ":quit")

        assertTrue(transcript.err.contains("namespace must be declared before other declarations"), transcript.err)
        assertTrue(transcript.out.contains("2 : Int"), transcript.out)
    }

    @Test
    fun `supports multi-line declarations`() {
        val transcript = transcript(
            "class Point(let x: Int, let y: Int) {",
            "  def sum(): Int = x + y",
            "}",
            "let p = Point(2, 3)",
            "p.sum()",
            ":quit",
        )

        assertTrue(transcript.out.contains("5 : Int"), transcript.out)
        assertEquals("", transcript.err)
    }

    @Test
    fun `supports multi-line match expressions`() {
        val transcript = transcript(
            "enum Color {",
            "  case Red",
            "  case Blue",
            "}",
            "match (Red) {",
            "  case Red -> 1",
            "  case Blue -> 2",
            "}",
            ":quit",
        )

        assertTrue(transcript.out.contains("1 : Int"), transcript.out)
        assertEquals("", transcript.err)
    }

    @Test
    fun `cancels a pending multi-line entry`() {
        val transcript = transcript("class Broken {", ":cancel", "1 + 1", ":quit")

        assertTrue(transcript.out.contains("2 : Int"), transcript.out)
        assertEquals("", transcript.err)
    }

    @Test
    fun `rejects using declarations`() {
        val transcript = transcript("using lib.helper", "1 + 1", ":quit")

        assertTrue(transcript.err.contains("using is not supported in the REPL"), transcript.err)
        assertTrue(transcript.out.contains("2 : Int"), transcript.out)
    }

    private fun transcript(vararg lines: String): TestPlatform.Transcript = TestPlatform.repl(*lines)

    private fun occurrences(text: String, needle: String): Int = TestPlatform.occurrences(text, needle)
}
