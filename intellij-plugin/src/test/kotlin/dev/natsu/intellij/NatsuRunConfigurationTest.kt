package dev.natsu.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuRunConfigurationTest : BasePlatformTestCase() {
    fun testTemplateConfigurationStoresScriptPath() {
        val type = NatsuRunConfigurationType()
        val factory = type.configurationFactories.single()
        val configuration = factory.createTemplateConfiguration(project) as NatsuRunConfiguration
        configuration.scriptPath = "/tmp/Main.nat"

        assertEquals(NatsuRunConfigurationType.ID, factory.id)
        assertEquals("/tmp/Main.nat", configuration.scriptPath)
    }
}
