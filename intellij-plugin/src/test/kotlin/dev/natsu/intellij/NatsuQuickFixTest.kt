package dev.natsu.intellij

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.io.File
import java.nio.file.Files

class NatsuQuickFixTest : BasePlatformTestCase() {
    fun testUnknownNameProvidesReplacementFix() {
        val code = """
            namespace app

            def hello(): Unit = ()

            def main(): Unit = hellp()
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        NatsuCheck.diagnosticsOverride = null
        val diagnostic = NatsuCheck.diagnostics(file).firstOrNull {
            it.message.contains("Unknown name 'hellp'")
        }
        assertNotNull(diagnostic)
        val fixes = NatsuQuickFixes.forDiagnostic(file, diagnostic!!)
        assertTrue(fixes.toString(), fixes.isNotEmpty())

        WriteCommandAction.runWriteCommandAction(project) {
            fixes.first().invoke(project, myFixture.editor, file)
        }

        assertTrue(myFixture.editor.document.text.contains("hello()"))
    }

    fun testUnknownTypeProvidesReplacementFix() {
        val code = """
            namespace app

            enum Color {
              case Red
            }

            def main(): Colr = Red
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        NatsuCheck.diagnosticsOverride = null
        val diagnostic = NatsuCheck.diagnostics(file).firstOrNull {
            it.message.contains("Unknown type 'Colr'")
        }
        assertNotNull(diagnostic)
        val fixes = NatsuQuickFixes.forDiagnostic(file, diagnostic!!)
        assertTrue(fixes.toString(), fixes.isNotEmpty())

        WriteCommandAction.runWriteCommandAction(project) {
            fixes.first().invoke(project, myFixture.editor, file)
        }

        assertTrue(myFixture.editor.document.text.contains("def main(): Color = Red"))
    }

    fun testUnknownMemberProvidesReplacementFix() {
        val code = """
            namespace app

            class Box(let value: Int) {
              def get(): Int = value
            }

            def main(): Unit = {
              let x = Box(1).gat()
              ()
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        NatsuCheck.diagnosticsOverride = null
        val diagnostic = NatsuCheck.diagnostics(file).firstOrNull { it.code == "unknown-member" }
        assertNotNull(diagnostic)
        val fixes = NatsuQuickFixes.forDiagnostic(file, diagnostic!!)
        val fix = fixes.firstOrNull { it.text == "Replace 'gat' with 'get'" }
        assertNotNull(fixes.toString(), fix)

        WriteCommandAction.runWriteCommandAction(project) {
            fix!!.invoke(project, myFixture.editor, file)
        }

        assertTrue(myFixture.editor.document.text.contains("Box(1).get()"))
    }

    fun testMissingImportFixAddsUsing() {
        val directory = Files.createTempDirectory("natsu-plugin-import-fix").toFile()
        try {
            val lib = File(directory, "lib").apply { mkdirs() }
            File(lib, "Lib.nat").writeText("namespace lib\n\ndef helper(): Unit = ()\n", Charsets.UTF_8)
            val module = File(directory, "app").apply { mkdirs() }
            val main = File(module, "Main.nat")
            main.writeText("namespace app\n\ndef main(): Unit = helper()\n", Charsets.UTF_8)
            val virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(main)!!
            myFixture.openFileInEditor(virtualFile)
            val file = myFixture.file
            val diagnostic = NatsuCheck.diagnostics(file).first { it.code == "unknown-name" }
            val fixes = NatsuQuickFixes.forDiagnostic(file, diagnostic)
            val fix = fixes.firstOrNull { it.text == "Add 'using lib.helper'" }
            assertNotNull(fixes.toString(), fix)

            WriteCommandAction.runWriteCommandAction(project) {
                fix!!.invoke(project, myFixture.editor, file)
            }
            PsiDocumentManager.getInstance(project).commitAllDocuments()

            assertTrue(file.text.contains("using lib.helper"))
            assertTrue(NatsuCheck.diagnostics(file).toString(), NatsuCheck.diagnostics(file).isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    fun testQuickFixesIgnoreUnstructuredDiagnostics() {
        val file = myFixture.configureByText("test.nat", "def hello(): Unit = ()\n")
        val diagnostic = NatsuDiagnostic(
            file.virtualFile?.path ?: file.name,
            4, 9, 1, 5, "error", "Unknown name 'hello'",
        )
        assertTrue(NatsuQuickFixes.forDiagnostic(file, diagnostic).isEmpty())
    }
}
