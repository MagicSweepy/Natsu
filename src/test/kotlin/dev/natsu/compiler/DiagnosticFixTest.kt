package dev.natsu.compiler

import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.DiagnosticEdit
import dev.natsu.scope.ModuleCatalog
import dev.natsu.scope.ModuleExport
import dev.natsu.scope.SymbolKind
import dev.natsu.source.SourceFile
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DiagnosticFixTest {
    @Test
    fun `unknown name suggests a visible replacement`() {
        val loaded = load(
            """
            namespace app

            def hello(): Unit = ()

            def main(): Unit = hellp()
            """.trimIndent(),
        )
        val diagnostic = diagnostic(loaded, "unknown-name")
        val fix = diagnostic.fixes.first { it.title == "Replace 'hellp' with 'hello'" }
        assertEquals("hello", fix.edits.single().replacement)
    }

    @Test
    fun `unknown type replacement keeps type arguments`() {
        val catalog = object : ModuleCatalog {
            override fun namespaces(): List<String> = listOf("natsu")

            override fun exports(namespace: String): List<ModuleExport> =
                listOf(ModuleExport(namespace, "Option", SymbolKind.ENUM))
        }
        val source = SourceFile(
            "app.nat",
            """
            namespace app

            def use(value: Optin[Int]): Unit = ()
            """.trimIndent(),
        )
        val loaded = Frontend(catalog) { emptyList() }.load(source)
        val diagnostic = diagnostic(loaded, "unknown-type")
        val fix = diagnostic.fixes.first { it.edits.any { edit -> edit.replacement == "Option" } }
        val text = apply(source.text, fix.edits)
        assertTrue(text.contains("Option[Int]"), text)
        assertTrue(text.contains("using natsu.Option"), text)
    }

    @Test
    fun `unknown member suggests a member replacement`() {
        val loaded = load(
            """
            namespace app

            class Box(let value: Int) {
              def get(): Int = value
            }

            def main(): Unit = {
              let x = Box(1).gat()
              ()
            }
            """.trimIndent(),
        )
        val diagnostic = diagnostic(loaded, "unknown-member")
        val fix = diagnostic.fixes.first { it.title == "Replace 'gat' with 'get'" }
        val source = loaded.diagnostics.first().source
        assertEquals("gat", source.text.substring(fix.edits.single().span.start, fix.edits.single().span.end))
    }

    @Test
    fun `missing module suggests an existing namespace`() {
        val catalog = object : ModuleCatalog {
            override fun namespaces(): List<String> = listOf("natsu.collection")

            override fun exports(namespace: String): List<ModuleExport> = emptyList()
        }
        val source = SourceFile(
            "app.nat",
            """
            namespace app

            using natsu.collecton.*

            def main(): Unit = ()
            """.trimIndent(),
        )
        val loaded = Frontend(catalog) { emptyList() }.load(source)
        val diagnostic = diagnostic(loaded, "module-not-found")
        val fix = diagnostic.fixes.first { it.title == "Replace module 'natsu.collecton' with 'natsu.collection'" }
        val edit = fix.edits.single()
        assertEquals("natsu.collecton", source.text.substring(edit.span.start, edit.span.end))
        assertEquals("natsu.collection", edit.replacement)
    }

    @Test
    fun `missing import fix is mapped to the source file containing the error`() {
        val directory = Files.createTempDirectory("natsu-import-fix").toFile()
        try {
            val lib = File(directory, "lib").apply { mkdirs() }
            File(lib, "Lib.nat").writeText(
                "namespace lib\n\ndef helper(): Unit = ()\n",
                Charsets.UTF_8,
            )
            val module = File(directory, "app").apply { mkdirs() }
            File(module, "First.nat").writeText(
                "namespace app\n\ndef first(): Unit = ()\n",
                Charsets.UTF_8,
            )
            val second = File(module, "Second.nat")
            second.writeText(
                "namespace app\n\ndef main(): Unit = helper()\n",
                Charsets.UTF_8,
            )

            val loaded = NatsuCompiler.forDirectory(directory)
                .load(SourceFile(second.path, second.readText()), includeModuleFiles = true)
            val group = loaded.diagnostics.single { it.source.path == second.absolutePath }
            val diagnostic = group.diagnostics.first { it.code == "unknown-name" }
            val fix = diagnostic.fixes.first { it.title == "Add 'using lib.helper'" }
            val text = apply(second.readText(), fix.edits)

            assertTrue(text.startsWith("namespace app\n\nusing lib.helper\n"), text)
            assertTrue(text.contains("def main(): Unit = helper()"), text)
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun load(source: String): Frontend.LoadResult =
        Frontend { emptyList() }.load(SourceFile("app.nat", source))

    private fun diagnostic(loaded: Frontend.LoadResult, code: String): Diagnostic =
        loaded.diagnostics.flatMap { it.diagnostics }.first { it.code == code }

    private fun apply(text: String, edits: List<DiagnosticEdit>): String {
        var result = text
        edits.sortedByDescending { it.span.start }.forEach { edit ->
            result = result.replaceRange(edit.span.start, edit.span.end, edit.replacement)
        }
        return result
    }
}
