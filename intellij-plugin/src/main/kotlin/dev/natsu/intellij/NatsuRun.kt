package dev.natsu.intellij

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.util.execution.ParametersListUtil
import java.io.File

internal object NatsuRun {
    fun buildJar(script: File, output: File) {
        NatsuLoad.buildJar(script, output)
    }

    fun workingDirectory(script: File, configured: String): File =
        if (configured.isBlank()) {
            script.absoluteFile.parentFile ?: File(".")
        } else {
            File(configured).absoluteFile
        }

    fun command(script: File,
                jar: File,
                configuredWorkingDirectory: String = "",
                programArguments: String = "",
                environment: Map<String, String> = emptyMap()): GeneralCommandLine {
        val java = javaExecutable()
        return GeneralCommandLine(java.absolutePath)
            .withParameters(listOf("-jar", jar.absolutePath) + ParametersListUtil.parse(programArguments))
            .withWorkDirectory(workingDirectory(script, configuredWorkingDirectory))
            .withEnvironment(environment)
    }

    private fun javaExecutable(): File {
        val home = File(System.getProperty("java.home"))
        return listOf(File(home, "bin/java.exe"), File(home, "bin/java")).first { it.isFile }
    }
}
