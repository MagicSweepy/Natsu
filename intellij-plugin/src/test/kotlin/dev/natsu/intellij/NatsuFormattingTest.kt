package dev.natsu.intellij

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.codeStyle.CodeStyleManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuFormattingTest : BasePlatformTestCase() {
    fun testReformatAddsIndentAndSpaces() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def main(limit:Int):Int={
                let count=1
                count+limit
                }
            """.trimIndent(),
        )
        WriteCommandAction.runWriteCommandAction(project) {
            CodeStyleManager.getInstance(project).reformat(myFixture.file)
        }
        val expected = """
            namespace app

            def main(limit: Int): Int = {
              let count = 1
              count + limit
            }
        """.trimIndent()
        assertEquals(expected, myFixture.editor.document.text.trimEnd())
    }
}
