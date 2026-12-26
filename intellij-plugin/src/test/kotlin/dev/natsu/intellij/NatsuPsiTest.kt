package dev.natsu.intellij

import com.intellij.psi.tree.TokenSet
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuPsiTest : BasePlatformTestCase() {
    fun testParserBuildsDeclarationNodes() {
        val file = myFixture.configureByText(
            "test.nat",
            """
                namespace app

                effect ask {
                  def askValue(): Int
                }

                enum Option[A] {
                  case None
                  case Some(value: A)

                  def map[B](f: (A) -> B @pure): Option[B] @pure = None
                }

                def main(): Unit @io = ()
            """.trimIndent(),
        )
        val root = file.node

        assertEquals(NatsuElementTypes.FILE, root.elementType)
        val effect = root.findChildByType(NatsuElementTypes.EFFECT)
        assertNotNull(effect)
        assertNotNull(effect!!.findChildByType(NatsuElementTypes.OPERATION))
        assertTrue(effect.text.startsWith("effect ask"))

        val enum = root.findChildByType(NatsuElementTypes.ENUM)
        assertNotNull(enum)
        assertEquals(
            2,
            enum!!.getChildren(TokenSet.create(NatsuElementTypes.ENUM_CASE)).size,
        )
        assertNotNull(enum.findChildByType(NatsuElementTypes.FUNCTION))
        assertTrue(enum.text.startsWith("enum Option"))
        assertNotNull(root.findChildByType(NatsuElementTypes.FUNCTION))
    }

    fun testParserBuildsExpressionNodes() {
        val file = myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def compute(): Int @pure = {
                  let x = 1
                  x + 2
                }
            """.trimIndent(),
        )
        val root = file.node
        val function = root.findChildByType(NatsuElementTypes.FUNCTION)
        assertNotNull(function)
        val block = function!!.findChildByType(NatsuElementTypes.BLOCK)
        assertNotNull(block)
        assertNotNull(block!!.findChildByType(NatsuElementTypes.VALUE))
        assertNotNull(block.findChildByType(NatsuElementTypes.BINARY))
    }
}
