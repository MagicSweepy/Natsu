package dev.natsu.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.xmlb.XmlSerializer

class NatsuRunConfigurationTest : BasePlatformTestCase() {
    fun testTemplateConfigurationStoresScriptPath() {
        val type = NatsuRunConfigurationType()
        val factory = type.configurationFactories.single()
        val configuration = factory.createTemplateConfiguration(project) as NatsuRunConfiguration
        configuration.scriptPath = "/tmp/Main.nat"

        assertEquals(NatsuRunConfigurationType.ID, factory.id)
        assertEquals("/tmp/Main.nat", configuration.scriptPath)
    }

    fun testConfigurationStoresExecutionOptions() {
        val type = NatsuRunConfigurationType()
        val factory = type.configurationFactories.single()
        val configuration = factory.createTemplateConfiguration(project) as NatsuRunConfiguration
        configuration.scriptPath = "/tmp/Main.nat"
        configuration.workingDirectory = "/tmp/work"
        configuration.programArguments = "--flag value"
        configuration.environmentVariables = mapOf("NATSU_TEST" to "yes")

        assertEquals("/tmp/work", configuration.workingDirectory)
        assertEquals("--flag value", configuration.programArguments)
        assertEquals(mapOf("NATSU_TEST" to "yes"), configuration.environmentVariables)

        val options = NatsuRunConfigurationOptions().apply {
            setScriptPath("/tmp/Main.nat")
            setWorkingDirectory("/tmp/work")
            setProgramArguments("--flag value")
            setEnvironmentVariables(mapOf("NATSU_TEST" to "yes"))
        }
        val restored = XmlSerializer.deserialize(
            XmlSerializer.serialize(options),
            NatsuRunConfigurationOptions::class.java,
        )
        assertEquals("/tmp/Main.nat", restored.getScriptPath())
        assertEquals("/tmp/work", restored.getWorkingDirectory())
        assertEquals("--flag value", restored.getProgramArguments())
        assertEquals(mapOf("NATSU_TEST" to "yes"), restored.getEnvironmentVariables())
    }
}
