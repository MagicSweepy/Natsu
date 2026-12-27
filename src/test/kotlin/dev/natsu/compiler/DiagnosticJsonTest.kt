package dev.natsu.compiler

import dev.natsu.source.SourceFile
import kotlin.test.Test
import kotlin.test.assertTrue

class DiagnosticJsonTest {
    @Test
    fun `renders parse diagnostics as a json array`() {
        val source = SourceFile("bad.nat", "namespace demo\n\ndef main(: Unit = 1\n")
        val result = Frontend { emptyList() }.load(source)
        val json = DiagnosticJson.render(result.diagnostics)

        assertTrue(json.startsWith("["), json)
        assertTrue(json.endsWith("]"), json)
        assertTrue(json.contains("\"file\":\"bad.nat\""), json)
        assertTrue(json.contains("\"severity\":\"error\""), json)
        assertTrue(json.contains("\"line\":"), json)
        assertTrue(json.contains("\"column\":"), json)
    }

    @Test
    fun `renders an empty array for clean sources`() {
        val source = SourceFile("ok.nat", "namespace demo\n\ndef main(): Unit = {}\n")
        val result = Frontend { emptyList() }.load(source)
        assertTrue(result.diagnostics.isEmpty(), result.diagnostics.toString())
        assertTrue(DiagnosticJson.render(result.diagnostics) == "[]")
    }

    @Test
    fun `renders codes and structured fixes`() {
        val source = SourceFile(
            "fix.nat",
            """
            namespace demo

            def hello(): Unit = ()

            def main(): Unit = hellp()
            """.trimIndent(),
        )
        val result = Frontend { emptyList() }.load(source)
        val json = DiagnosticJson.render(result.diagnostics)

        assertTrue(json.contains("\"code\":\"unknown-name\""), json)
        assertTrue(json.contains("\"fixes\":["), json)
        assertTrue(json.contains("\"replacement\":\"hello\""), json)
    }
}
