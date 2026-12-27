package dev.natsu.intellij

import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.natsu.ide.IdeSymbolKind

class NatsuStructureViewTest : BasePlatformTestCase() {
    fun testStructureModelUsesDocumentSymbols() {
        val file = myFixture.configureByText(
            "test.nat",
            """
                namespace app

                enum Option[A] {
                  case None
                  case Some(value: A)

                  def map[B](f: (A) -> B @pure): Option[B] @pure = None
                }

                def main(): Unit @io = ()
            """.trimIndent(),
        )
        val builder = NatsuStructureViewFactory().getStructureViewBuilder(file) as TreeBasedStructureViewBuilder
        assertNotNull(builder)
        val model = builder.createStructureViewModel(myFixture.editor)
        val children = model.root.children
        assertEquals(listOf("app", "Option", "main"), children.map { it.presentation.presentableText })
        assertEquals(listOf("None", "Some", "map"), children[1].children.map { it.presentation.presentableText })
        assertEquals("enum", children[1].presentation.locationString)
        assertSame(NatsuIcons.forKind(IdeSymbolKind.ENUM), children[1].presentation.getIcon(false))
        assertNull(NatsuStructureViewFactory().getStructureViewBuilder(myFixture.configureByText("test.txt", "text")))
    }
}
