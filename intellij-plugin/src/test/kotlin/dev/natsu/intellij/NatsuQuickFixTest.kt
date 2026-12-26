package dev.natsu.intellij

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.testFramework.fixtures.BasePlatformTestCase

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
        val fix = NatsuQuickFixes.forDiagnostic(file, diagnostic!!)
        assertNotNull(fix)

        WriteCommandAction.runWriteCommandAction(project) {
            fix!!.invoke(project, myFixture.editor, file)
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
        val fix = NatsuQuickFixes.forDiagnostic(file, diagnostic!!)
        assertNotNull(fix)

        WriteCommandAction.runWriteCommandAction(project) {
            fix!!.invoke(project, myFixture.editor, file)
        }

        assertTrue(myFixture.editor.document.text.contains("def main(): Color = Red"))
    }
}
