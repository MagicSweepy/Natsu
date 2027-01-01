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

    fun testGotoDeclarationFindsInfixFunction() {
        val code = """
            namespace app

            infix def combine(left: Int, right: Int): Int = left * 10 + right

            def main(): Unit @io = println("${'$'}{1 comb<caret>ine 2}")
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val targets = NatsuGotoDeclarationHandler().getGotoDeclarationTargets(
            file,
            myFixture.editor.caretModel.offset,
            myFixture.editor,
        )

        assertNotNull(targets)
        assertTrue(targets!!.isNotEmpty())
        assertEquals(code.indexOf("def combine"), targets[0].textRange.startOffset)
    }

    fun testGotoDeclarationFindsSymbolicMethod() {
        val code = """
            namespace app

            class Box(let &: Int) {
              def ?(): Int = &
            }

            def main(): Int = {
              let box = Box(1)
              box.?<caret>()
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val targets = NatsuGotoDeclarationHandler().getGotoDeclarationTargets(
            file,
            myFixture.editor.caretModel.offset,
            myFixture.editor,
        )

        assertNotNull(targets)
        assertTrue(targets!!.isNotEmpty())
        assertEquals(code.indexOf("def ?"), targets[0].textRange.startOffset)
    }

    fun testGotoDeclarationFindsSymbolicTypeParameter() {
        val code = """
            namespace app

            def identity[&](value: &<caret>): & = value
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val targets = NatsuGotoDeclarationHandler().getGotoDeclarationTargets(
            file,
            myFixture.editor.caretModel.offset,
            myFixture.editor,
        )

        assertNotNull(targets)
        assertTrue(targets!!.isNotEmpty())
        assertEquals(
            code.indexOf("def identity[") + "def identity[".length,
            targets[0].textRange.startOffset,
        )
    }

    fun testGotoDeclarationFindsSymbolicPatternVariable() {
        val code = """
            namespace app

            def bump(value: Int): Int =
              match (value) {
                case * -> *<caret> + 1
              }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val targets = NatsuGotoDeclarationHandler().getGotoDeclarationTargets(
            file,
            myFixture.editor.caretModel.offset,
            myFixture.editor,
        )

        assertNotNull(targets)
        assertTrue(targets!!.isNotEmpty())
        assertEquals(code.indexOf("case *") + "case ".length, targets[0].textRange.startOffset)
    }

    fun testGotoDeclarationFindsSymbolicEffectLabel() {
        val code = """
            namespace app

            effect & {
              def *(value: Int): Int
            }

            def answer(): Int @&<caret> = *(41)
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val targets = NatsuGotoDeclarationHandler().getGotoDeclarationTargets(
            file,
            myFixture.editor.caretModel.offset,
            myFixture.editor,
        )

        assertNotNull(targets)
        assertTrue(targets!!.isNotEmpty())
        assertEquals(code.indexOf("effect &"), targets[0].textRange.startOffset)
    }

    fun testGotoDeclarationFindsSymbolicHandlerOperation() {
        val code = """
            namespace app

            effect & {
              def *(value: Int): Int
            }

            def answer(): Int @& = *(41)

            def main(): Unit @io = {
              let result = handle { answer() } with {
                *<caret>(value) -> resume(value + 1)
              }
              println("${'$'}{result}")
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val targets = NatsuGotoDeclarationHandler().getGotoDeclarationTargets(
            file,
            myFixture.editor.caretModel.offset,
            myFixture.editor,
        )

        assertNotNull(targets)
        assertTrue(targets!!.isNotEmpty())
        assertEquals(code.indexOf("def *"), targets[0].textRange.startOffset)
    }
}
