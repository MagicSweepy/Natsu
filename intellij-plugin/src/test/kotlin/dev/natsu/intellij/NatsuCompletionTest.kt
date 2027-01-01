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

    fun testExtensionMethodsAreSuggested() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def String.exclaim(): String = self + "!"

                def main(): Unit = {
                  let text = "hi"
                  text.<caret>
                }
            """.trimIndent(),
        )
        myFixture.completeBasic()
        val strings = myFixture.lookupElementStrings ?: emptyList()

        assertTrue("exclaim in $strings", "exclaim" in strings)
    }

    fun testMemberSymbolsAreSuggested() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                class Box(let value: Int) {
                  def get(): Int = value
                }

                def main(): Unit = {
                  let box = Box(1)
                  box.<caret>
                }
            """.trimIndent(),
        )
        myFixture.completeBasic()
        val strings = myFixture.lookupElementStrings ?: emptyList()

        assertTrue("get in $strings", "get" in strings)
        assertTrue("value in $strings", "value" in strings)
        assertTrue("keywords in $strings", "handle" !in strings)
    }

    fun testSymbolicMembersAreSuggested() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                class Box(let &: Int) {
                  def ?(): Int = &
                }

                def main(): Unit = {
                  let box = Box(1)
                  box.<caret>
                }
            """.trimIndent(),
        )
        myFixture.completeBasic()
        val strings = myFixture.lookupElementStrings ?: emptyList()

        assertTrue("? in $strings", "?" in strings)
        assertTrue("& in $strings", "&" in strings)
    }

    fun testSymbolicTypeParameterIsSuggested() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def identity[&](value: <caret>): Unit = ()
            """.trimIndent(),
        )
        myFixture.completeBasic()
        val strings = myFixture.lookupElementStrings ?: emptyList()

        assertTrue("& in $strings", "&" in strings)
    }

    fun testMemberSymbolsRespectTypedPrefix() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                class Box(let value: Int) {
                  def get(): Int = value
                  def getValue(): Int = value
                  def isEmpty(): Bool = false
                }

                def main(): Unit = {
                  let box = Box(1)
                  box.g<caret>
                }
            """.trimIndent(),
        )
        myFixture.completeBasic()
        val strings = myFixture.lookupElementStrings ?: emptyList()

        assertTrue("get in $strings", "get" in strings)
        assertTrue("getValue in $strings", "getValue" in strings)
        assertTrue("isEmpty in $strings", "isEmpty" !in strings)
    }

    fun testTypeContextIncludesTypeParameters() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def identity[T](value: <caret>): Unit = ()
            """.trimIndent(),
        )
        myFixture.completeBasic()
        val strings = myFixture.lookupElementStrings ?: emptyList()

        assertTrue("T in $strings", "T" in strings)
        assertTrue("Int in $strings", "Int" in strings)
    }

    fun testTypeContextSuggestsOnlyTypes() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                enum Color {
                  case Red
                }

                def main(): Unit = ()

                def use(value: <caret>): Unit = ()
            """.trimIndent(),
        )
        myFixture.completeBasic()
        val strings = myFixture.lookupElementStrings ?: emptyList()

        assertTrue("Color in $strings", "Color" in strings)
        assertTrue("Int in $strings", "Int" in strings)
        assertTrue("function in $strings", "main" !in strings)
        assertTrue("keyword in $strings", "handle" !in strings)
    }
}
