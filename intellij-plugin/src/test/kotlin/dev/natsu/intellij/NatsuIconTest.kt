package dev.natsu.intellij

import com.intellij.icons.AllIcons
import com.intellij.openapi.util.IconLoader
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.natsu.ide.IdeSymbolKind

class NatsuIconTest : BasePlatformTestCase() {
    fun testFileTypeUsesNatsuLogo() {
        val icon = NatsuFileType.icon
        assertNotSame(AllIcons.FileTypes.Text, icon)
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
}
