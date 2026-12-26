package dev.natsu.intellij

import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuAnnotatorTest : BasePlatformTestCase() {
    fun testAnnotatorHighlightsDiagnostics() {
        NatsuCheck.diagnosticsOverride = { file ->
            listOf(
                NatsuDiagnostic(file.virtualFile?.path ?: file.name, 4, 8, 1, 5, "error", "Unknown name 'foo'"),
            )
        }
        try {
            myFixture.configureByText("test.nat", "def foo(): Unit @io = ()\n")
            val highlights = myFixture.doHighlighting()
            val error = highlights.firstOrNull {
                it.severity == HighlightSeverity.ERROR && it.description == "Unknown name 'foo'"
            }
            assertNotNull(error)
            assertEquals(4, error!!.startOffset)
            assertEquals(8, error.endOffset)
        } finally {
            NatsuCheck.diagnosticsOverride = null
        }
    }

    fun testAnnotatorIgnoresNonNatsuFiles() {
        NatsuCheck.diagnosticsOverride = { error("annotator should not run for plain text") }
        try {
            myFixture.configureByText("test.txt", "not natsu")
            assertTrue(myFixture.doHighlighting().none { it.description?.contains("Natsu") == true })
        } finally {
            NatsuCheck.diagnosticsOverride = null
        }
    }
}
