package dev.natsu.intellij

import com.intellij.icons.AllIcons
import com.intellij.ide.FileIconProvider
import com.intellij.openapi.util.IconLoader
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.natsu.ide.IdeSymbolKind

class NatsuIconTest : BasePlatformTestCase() {
    fun testFileTypeUsesNatsuFileIcon() {
        val icon = NatsuFileType.icon
        assertNotSame(AllIcons.FileTypes.Text, icon)
        assertNotSame(AllIcons.FileTypes.Any_type, icon)
        assertEquals(16, icon.iconWidth)
        assertEquals(16, icon.iconHeight)
    }

    fun testPluginLogoIsPackaged() {
        val icon = IconLoader.getIcon("/META-INF/pluginIcon.svg", NatsuIconTest::class.java)
        assertEquals(40, icon.iconWidth)
        assertEquals(40, icon.iconHeight)
    }

    fun testEverySymbolKindHasAnIcon() {
        IdeSymbolKind.values().forEach { kind ->
            val icon = NatsuIcons.forKind(kind)
            assertEquals("$kind width", 16, icon.iconWidth)
            assertEquals("$kind height", 16, icon.iconHeight)
        }
    }

    fun testFileIconProviderIsRegistered() {
        assertTrue(FileIconProvider.EP_NAME.extensionList.any { it is NatsuFileIconProvider })
    }

    fun testFileIconProviderUsesMatchingPrimaryDeclaration() {
        val provider = NatsuFileIconProvider()
        val traitFile = myFixture.tempDirFixture.createFile(
            "Show.nat",
            "trait Show[A] {\n  def show(value: A): String\n}\n",
        )
        val effectFile = myFixture.tempDirFixture.createFile(
            "State.nat",
            "effect state[S] {\n  def get(): S\n}\n",
        )
        val enumFile = myFixture.tempDirFixture.createFile(
            "Option.nat",
            "enum Option[A] {\n  case None\n}\n",
        )
        val exposeFile = myFixture.tempDirFixture.createFile(
            "IntShow.nat",
            "trait Show[A] {\n  def show(value: A): String\n}\n\nexpose IntShow: Show[Int] {\n  def show(value: Int): String = \"\$value\"\n}\n",
        )

        assertSame(NatsuIcons.forKind(IdeSymbolKind.TRAIT), provider.getIcon(traitFile, 0, project))
        assertSame(NatsuIcons.forKind(IdeSymbolKind.EFFECT), provider.getIcon(effectFile, 0, project))
        assertSame(NatsuIcons.forKind(IdeSymbolKind.ENUM), provider.getIcon(enumFile, 0, project))
        assertSame(NatsuIcons.forKind(IdeSymbolKind.EXPOSE), provider.getIcon(exposeFile, 0, project))
    }

    fun testFileIconProviderFallsBackForFilesWithoutMatchingPrimaryDeclaration() {
        val provider = NatsuFileIconProvider()
        val functionsOnly = myFixture.tempDirFixture.createFile(
            "Numeric.nat",
            "def abs(value: Int): Int @pure = value\n",
        )
        val mismatched = myFixture.tempDirFixture.createFile(
            "Thing.nat",
            "trait Other[A] {\n  def show(value: A): String\n}\n",
        )

        assertNull(provider.getIcon(functionsOnly, 0, project))
        assertNull(provider.getIcon(mismatched, 0, project))
    }
}
