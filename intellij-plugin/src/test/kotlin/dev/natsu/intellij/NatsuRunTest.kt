package dev.natsu.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.io.File
import java.nio.file.Files

class NatsuRunTest : BasePlatformTestCase() {
    fun testCommandCarriesWorkingDirectoryArgumentsAndEnvironment() {
        val directory = Files.createTempDirectory("natsu-run-command").toFile()
        try {
            val script = File(directory, "Main.nat")
            val jar = File(directory, "app.jar")
            val workingDirectory = File(directory, "work").apply { mkdirs() }
            val command = NatsuRun.command(
                script,
                jar,
                workingDirectory.path,
                "one \"two words\" --flag",
                mapOf("NATSU_TEST" to "yes"),
            )

            assertEquals(workingDirectory.absoluteFile, command.workDirectory)
            assertEquals(
                listOf("-jar", jar.absolutePath, "one", "two words", "--flag"),
                command.parametersList.list,
            )
            assertEquals("yes", command.environment["NATSU_TEST"])
        } finally {
            directory.deleteRecursively()
        }
    }

    fun testSiblingModuleFilesAreBuiltAndRun() {
        val directory = Files.createTempDirectory("natsu-run-module").toFile()
        try {
            val moduleDirectory = File(directory, "app").apply { mkdirs() }
            File(moduleDirectory, "Helper.nat").writeText(
                "namespace app\n\ndef helper(): Int = 42\n",
                Charsets.UTF_8,
            )
            val main = File(moduleDirectory, "Main.nat")
            main.writeText(
                "namespace app\n\ndef main(): Unit @io = println(\"${'$'}{helper()}\")\n",
                Charsets.UTF_8,
            )
            val jar = File(directory, "app.jar")

            NatsuRun.buildJar(main, jar)
            val process = NatsuRun.command(main, jar).createProcess()
            val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
            assertEquals(output, 0, process.waitFor())
            assertEquals("42\n", output.replace("\r\n", "\n"))
        } finally {
            directory.deleteRecursively()
        }
    }
}
