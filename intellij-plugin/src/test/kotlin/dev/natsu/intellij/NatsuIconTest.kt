package dev.natsu.intellij

import com.intellij.icons.AllIcons
import com.intellij.ide.FileIconProvider
import com.intellij.openapi.util.IconLoader
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.natsu.ide.IdeSymbolKind

class NatsuIconTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        IconLoader.activate()
    }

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

    fun testCombinedFileIconsLoad() {
        listOf(
            IdeSymbolKind.CLASS,
            IdeSymbolKind.TRAIT,
            IdeSymbolKind.OBJECT,
            IdeSymbolKind.ENUM,
            IdeSymbolKind.EFFECT,
        ).forEach { kind ->
            val icon = NatsuIcons.forFileWithExpose(kind)
            assertEquals("$kind width", 16, icon.iconWidth)
            assertEquals("$kind height", 16, icon.iconHeight)
        }
    }

    fun testGutterKindIconsAreFourteen() {
        IdeSymbolKind.values().forEach { kind ->
            val icon = NatsuIcons.forGutterKind(kind)
            assertEquals("$kind width", 14, icon.iconWidth)
            assertEquals("$kind height", 14, icon.iconHeight)
            assertNotSame("$kind badge", NatsuIcons.forKind(kind), icon)
        }
    }

    fun testGutterIconsDoNotOverlayTheNatsuBadge() {
        assertSame(AllIcons.Nodes.Class, NatsuIcons.forGutter(IdeSymbolKind.CLASS))
        assertSame(AllIcons.Nodes.Function, NatsuIcons.forGutter(IdeSymbolKind.FUNCTION))
        assertNotSame(NatsuIcons.forKind(IdeSymbolKind.CLASS), NatsuIcons.forGutter(IdeSymbolKind.CLASS))
        assertNotSame(NatsuIcons.forKind(IdeSymbolKind.FUNCTION), NatsuIcons.forGutter(IdeSymbolKind.FUNCTION))
    }

    fun testFileIconProviderIsRegistered() {
        assertTrue(FileIconProvider.EP_NAME.extensionList.any { it is NatsuFileIconProvider })
    }

    fun testFileIconProviderUsesSingleTypeIcon() {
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

        assertSame(NatsuIcons.forKind(IdeSymbolKind.TRAIT), provider.getIcon(traitFile, 0, project))
        assertSame(NatsuIcons.forKind(IdeSymbolKind.EFFECT), provider.getIcon(effectFile, 0, project))
        assertSame(NatsuIcons.forKind(IdeSymbolKind.ENUM), provider.getIcon(enumFile, 0, project))
    }

    fun testFileIconProviderCombinesTypeWithExpose() {
        val provider = NatsuFileIconProvider()
        val traitExposeFile = myFixture.tempDirFixture.createFile(
            "expose.nat",
            """
                trait Show[A] {
                  def show(value: A): String
                }

                expose IntShow: Show[Int] {
                  def show(value: Int): String = "x"
                }
            """.trimIndent(),
        )
        val enumExposeFile = myFixture.tempDirFixture.createFile(
            "Color.nat",
            """
                enum Color {
                  case Red
                  case Blue
                }

                expose ColorShow: Show[Color] {
                  def show(value: Color): String = "color"
                }
            """.trimIndent(),
        )

        assertSame(
            NatsuIcons.forFileWithExpose(IdeSymbolKind.TRAIT),
            provider.getIcon(traitExposeFile, 0, project),
        )
        assertSame(
            NatsuIcons.forFileWithExpose(IdeSymbolKind.ENUM),
            provider.getIcon(enumExposeFile, 0, project),
        )
    }

    fun testFileIconProviderUsesDocumentIconForMultipleTypes() {
        val provider = NatsuFileIconProvider()
        val mixedTypes = myFixture.tempDirFixture.createFile(
            "Types.nat",
            """
                trait Show[A] {
                  def show(value: A): String
                }

                class Thing
            """.trimIndent(),
        )
        val optionLike = myFixture.tempDirFixture.createFile(
            "Option.nat",
            """
                enum Option[A] {
                  case None
                }

                object OptionFunctor {
                  def run(): Unit = ()
                }
            """.trimIndent(),
        )

        assertNull(provider.getIcon(mixedTypes, 0, project))
        assertNull(provider.getIcon(optionLike, 0, project))
    }

    fun testFileIconProviderUsesFunctionOrValueIconWithoutTypes() {
        val provider = NatsuFileIconProvider()
        val functionsOnly = myFixture.tempDirFixture.createFile(
            "Numeric.nat",
            "def abs(value: Int): Int @pure = value\n",
        )
        val valuesOnly = myFixture.tempDirFixture.createFile(
            "Constants.nat",
            "let answer: Int = 42\n",
        )
        val exposeOnly = myFixture.tempDirFixture.createFile(
            "Instances.nat",
            "expose ColorShow: Show[Color] {\n  def show(value: Color): String = \"color\"\n}\n",
        )
        val emptyFile = myFixture.tempDirFixture.createFile("Empty.nat", "namespace test\n")

        assertSame(NatsuIcons.forKind(IdeSymbolKind.FUNCTION), provider.getIcon(functionsOnly, 0, project))
        assertSame(NatsuIcons.forKind(IdeSymbolKind.VALUE), provider.getIcon(valuesOnly, 0, project))
        assertSame(NatsuIcons.forKind(IdeSymbolKind.EXPOSE), provider.getIcon(exposeOnly, 0, project))
        assertNull(provider.getIcon(emptyFile, 0, project))
    }
}
