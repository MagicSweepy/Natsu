package dev.natsu.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuGotoDeclarationTest : BasePlatformTestCase() {
    fun testGotoDeclarationFindsSameFileFunction() {
        val code = """
            namespace app

            def hello(): Unit = ()

            def main(): Unit = hello<caret>()
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val targets = NatsuGotoDeclarationHandler().getGotoDeclarationTargets(
            file,
            myFixture.editor.caretModel.offset,
            myFixture.editor,
        )

        assertNotNull(targets)
        assertTrue(targets!!.isNotEmpty())
        assertEquals(code.indexOf("def hello"), targets[0].textRange.startOffset)
    }

    fun testGotoDeclarationFindsExtension() {
        val code = """
            namespace app

            def String.exclaim(): String = self + "!"

            def main(): Unit = println("hi".excl<caret>aim())
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val targets = NatsuGotoDeclarationHandler().getGotoDeclarationTargets(
            file,
            myFixture.editor.caretModel.offset,
            myFixture.editor,
        )

        assertNotNull(targets)
        assertTrue(targets!!.isNotEmpty())
        assertEquals(code.indexOf("def String.exclaim"), targets[0].textRange.startOffset)
    }
}
