package dev.natsu.intellij

import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.lang.ASTNode
import com.intellij.psi.PsiElement
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.natsu.ide.IdeSymbolKind

class NatsuLineMarkerTest : BasePlatformTestCase() {
    fun testTopLevelAndMemberDeclarationIcons() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                trait Show[A] {
                  def show(value: A): String
                }

                expose IntShow: Show[Int] {
                  def show(value: Int): String = "int"
                }

                class User(let name: String) {
                  def describe(): String = name
                }

                object User {
                  let prefix: String = "user:"
                }

                enum Color {
                  case Red
                  case Blue
                }

                effect Log {
                  def log(value: String): Unit
                }

                def main(): Unit = ()

                let topLevel: Int = 1
            """.trimIndent(),
        )

        val gutters = gutters()

        assertEquals(15, gutters.size)
        assertEquals(
            setOf(
                "Natsu trait Show",
                "Natsu function show",
                "Natsu expose IntShow",
                "Navigate to companion object User",
                "Navigate to class User",
                "Natsu function describe",
                "Natsu value prefix",
                "Natsu enum Color",
                "Natsu enum case Red",
                "Natsu enum case Blue",
                "Natsu effect Log",
                "Natsu operation log",
                "Natsu function main",
                "Natsu value topLevel",
            ),
            gutters.mapNotNull { it.tooltipText }.toSet(),
        )
        assertSame(
            NatsuIcons.forKind(IdeSymbolKind.CLASS),
            gutters.single { it.tooltipText == "Navigate to companion object User" }.icon,
        )
        assertSame(
            NatsuIcons.forKind(IdeSymbolKind.OBJECT),
            gutters.single { it.tooltipText == "Navigate to class User" }.icon,
        )
        assertSame(
            NatsuIcons.forKind(IdeSymbolKind.OPERATION),
            gutters.single { it.tooltipText == "Natsu operation log" }.icon,
        )
        assertSame(
            NatsuIcons.forKind(IdeSymbolKind.ENUM_CASE),
            gutters.single { it.tooltipText == "Natsu enum case Red" }.icon,
        )
    }

    fun testLocalDeclarationsDoNotGetGutters() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                def main(): Unit = {
                  let local = 1
                  def nested(): Unit = ()
                  local
                }
            """.trimIndent(),
        )

        val gutters = gutters()

        assertEquals(listOf("Natsu function main"), gutters.map { it.tooltipText })
    }

    fun testCompanionMarkersNavigate() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                class User(let name: String) {
                  def describe(): String = name
                }

                object User {
                  let prefix: String = "user:"
                }
            """.trimIndent(),
        )

        val classElement = declaration(NatsuElementTypes.CLASS)
        val objectElement = declaration(NatsuElementTypes.OBJECT)
        val provider = NatsuLineMarkerProvider()

        navigate(provider, classElement)
        assertEquals(objectElement.textRange.startOffset, myFixture.editor.caretModel.offset)

        navigate(provider, objectElement)
        assertEquals(classElement.textRange.startOffset, myFixture.editor.caretModel.offset)
    }

    fun testUniqueTypeWithExposeUsesCombinedIcon() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                trait Show[A] {
                  def show(value: A): String
                }

                expose IntShow: Show[Int] {
                  def show(value: Int): String = "int"
                }
            """.trimIndent(),
        )

        val gutters = gutters()

        val traitGutter = gutters.single { it.tooltipText == "Natsu trait Show with expose" }
        assertSame(NatsuIcons.forKindWithExpose(IdeSymbolKind.TRAIT), traitGutter.icon)
        assertSame(
            NatsuIcons.forKind(IdeSymbolKind.EXPOSE),
            gutters.single { it.tooltipText == "Natsu expose IntShow" }.icon,
        )
    }

    fun testUnnamedDeclarationFallsBackToKindIcon() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                let (left, right) = (1, 2)
            """.trimIndent(),
        )

        val gutters = gutters()

        assertEquals(listOf("Natsu value"), gutters.map { it.tooltipText })
        assertSame(NatsuIcons.forKind(IdeSymbolKind.VALUE), gutters.single().icon)
    }

    fun testAmbiguousTypesFallBackToKindIcon() {
        myFixture.configureByText(
            "test.nat",
            """
                namespace app

                trait Show[A] {
                  def show(value: A): String
                }

                class Plain

                expose IntShow: Show[Int] {
                  def show(value: Int): String = "int"
                }
            """.trimIndent(),
        )

        val gutters = gutters()

        assertSame(
            NatsuIcons.forKind(IdeSymbolKind.TRAIT),
            gutters.single { it.tooltipText == "Natsu trait Show" }.icon,
        )
        assertSame(
            NatsuIcons.forKind(IdeSymbolKind.CLASS),
            gutters.single { it.tooltipText == "Natsu class Plain" }.icon,
        )
    }

    private fun gutters(): List<com.intellij.codeInsight.daemon.GutterMark> {
        myFixture.doHighlighting()
        return myFixture.findAllGutters()
    }

    private fun declaration(type: com.intellij.psi.tree.IElementType): PsiElement {
        val result = arrayListOf<PsiElement>()
        fun walk(node: ASTNode) {
            if (node.elementType == type) result.add(node.psi)
            var child = node.firstChildNode
            while (child != null) {
                walk(child)
                child = child.treeNext
            }
        }
        walk(myFixture.file.node)
        return result.single()
    }

    @Suppress("UNCHECKED_CAST")
    private fun navigate(provider: NatsuLineMarkerProvider, element: PsiElement) {
        val anchor = element.node.firstChildNode?.psi ?: element
        val marker = provider.getLineMarkerInfo(anchor) as LineMarkerInfo<PsiElement>
        marker.navigationHandler!!.navigate(null, anchor)
    }
}
