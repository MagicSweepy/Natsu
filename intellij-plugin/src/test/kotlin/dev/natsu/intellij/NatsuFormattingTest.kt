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
        reformat()
        val expected = """
            namespace app

            def main(limit: Int): Int = {
              let count = 1
              count + limit
            }
        """.trimIndent()
        assertEquals(expected, myFixture.editor.document.text.trimEnd())
    }

    fun testNestedIndentationAndBlankLines() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def main(limit:Int):Int={
                if (true) {
                let count=limit+1

                count
                } else {
                limit
                }
                }
            """.trimIndent(),
        )
        reformat()
        val expected = """
            namespace app

            def main(limit: Int): Int = {
              if (true) {
                let count = limit + 1

                count
              } else {
                limit
              }
            }
        """.trimIndent()
        assertEquals(expected, myFixture.editor.document.text.trimEnd())
    }

    fun testCommentsKeepTheirPlacement() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def main(): Unit = {
                // leading
                let value=1 // trailing
                value
                }
            """.trimIndent(),
        )
        reformat()
        val expected = """
            namespace app

            def main(): Unit = {
              // leading
              let value = 1 // trailing
              value
            }
        """.trimIndent()
        assertEquals(expected, myFixture.editor.document.text.trimEnd())
    }

    fun testFormattingIsIdempotent() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def main():Unit={
                // keep
                let value=1
                value
                }
            """.trimIndent(),
        )
        reformat()
        val once = myFixture.editor.document.text
        reformat()
        assertEquals(once, myFixture.editor.document.text)
    }

    private fun reformat() {
        WriteCommandAction.runWriteCommandAction(project) {
            CodeStyleManager.getInstance(project).reformat(myFixture.file)
        }
    }
}
