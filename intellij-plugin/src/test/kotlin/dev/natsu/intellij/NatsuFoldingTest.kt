package dev.natsu.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuFoldingTest : BasePlatformTestCase() {
    fun testFoldsDeclarationBodies() {
        val code = """
            namespace app

            effect ask {
              def askValue(): Int
            }

            def compute(): Int @pure = {
              let x = 1
              x + 1
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val regions = NatsuFoldingBuilder().buildFoldRegions(file, myFixture.editor.document, false)
        val starts = regions.map { it.range.startOffset }.toSet()

        assertTrue(code.indexOf('{') in starts)
        assertTrue(code.lastIndexOf('{') in starts)
    }
}
