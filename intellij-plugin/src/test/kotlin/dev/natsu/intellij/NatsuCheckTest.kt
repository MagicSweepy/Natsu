package dev.natsu.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuCheckTest : BasePlatformTestCase() {
    fun testInProcessDiagnosticsReportCompilerErrors() {
        NatsuCheck.diagnosticsOverride = null
        val file = myFixture.configureByText(
            "test.nat",
            "namespace app\n\ndef main(): Unit @io = missing()\n",
        )
        val diagnostics = NatsuCheck.diagnostics(file)
        assertTrue(diagnostics.any { it.severity == "error" && it.message.contains("missing") })
    }

    fun testInProcessDiagnosticsAcceptValidSource() {
        NatsuCheck.diagnosticsOverride = null
        val file = myFixture.configureByText(
            "test.nat",
            "namespace app\n\ndef main(): Unit @io = println(\"ok\")\n",
        )
        assertTrue(NatsuCheck.diagnostics(file).isEmpty())
    }
}
