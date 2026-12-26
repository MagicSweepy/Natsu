package dev.natsu.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuStdlibTest : BasePlatformTestCase() {
    fun testResolvesBundledStdlibSource() {
        val file = myFixture.configureByText("test.nat", "namespace app\n")
        val stdlib = NatsuPsiFiles.resolve(file, "stdlib/natsu/Option.nat")

        assertNotNull(stdlib)
        assertTrue(stdlib!!.text.contains("enum Option"))
    }
}
