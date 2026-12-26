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
}
