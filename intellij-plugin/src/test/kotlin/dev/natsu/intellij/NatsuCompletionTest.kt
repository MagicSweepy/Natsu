package dev.natsu.intellij

import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuCompletionTest : BasePlatformTestCase() {
    fun testGlobalSymbolsAndKeywordsAreSuggested() {
        assertTrue(
            CompletionContributor.forLanguage(NatsuLanguage).any { it is NatsuCompletionContributor },
        )
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def hello(): Int = 1

                def main(): Unit @io = h<caret>
            """.trimIndent(),
        )
        assertTrue(myFixture.file is NatsuPsiFile)
        myFixture.completeBasic()
        val strings = myFixture.lookupElementStrings ?: emptyList()
        assertTrue("hello in $strings", "hello" in strings)
        assertTrue("handle in $strings", "handle" in strings)
    }

    fun testLocalSymbolsAreSuggested() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def main(limit: Int): Unit = {
                  let count = 1
                  let total = c<caret>
                }
            """.trimIndent(),
        )
        myFixture.completeBasic()
        val strings = myFixture.lookupElementStrings ?: emptyList()

        assertTrue("count in $strings", "count" in strings)
    }
}
