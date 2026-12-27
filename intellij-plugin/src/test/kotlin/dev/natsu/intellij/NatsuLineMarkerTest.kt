package dev.natsu.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuLineMarkerTest : BasePlatformTestCase() {
    fun testDeclarationsShowKindIcons() {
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

                enum Color {
                  case Red
                  case Blue
                  def label(): String = "color"
                }

                def main(): Unit = ()
            """.trimIndent(),
        )

        val gutters = gutters()
        assertEquals(
            setOf(
                "Natsu class User",
                "Natsu function describe",
                "Natsu object User",
                "Natsu value prefix",
                "Natsu enum Color",
                "Natsu enum case Red",
                "Natsu enum case Blue",
                "Natsu function label",
                "Natsu function main",
            ),
            gutters.mapNotNull { it.tooltipText }.toSet(),
        )
        assertEquals(9, gutters.size)
        assertTrue(gutters.all { it.icon.iconWidth == 14 && it.icon.iconHeight == 14 })
        assertTrue(gutters.all { it.tooltipText?.startsWith("Natsu ") == true })
        assertTrue(gutters.none { it.tooltipText?.startsWith("Navigate to") == true })
        assertTrue(gutters.none { it.tooltipText?.startsWith("Implemented") == true })
        assertTrue(gutters.none { it.tooltipText?.startsWith("Overrides") == true })
    }

    fun testLocalDeclarationsAreExcluded() {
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
        assertEquals(1, gutters.size)
        assertEquals("Natsu function main", gutters.single().tooltipText)
    }

    private fun gutters(): List<com.intellij.codeInsight.daemon.GutterMark> {
        myFixture.doHighlighting()
        return myFixture.findAllGutters()
    }
}
