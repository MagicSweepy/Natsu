package dev.natsu.gradle

import dev.natsu.backend.JvmBackendException
import dev.natsu.backend.NatsuJar
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

abstract class NatsuJarTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classesDirectory: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val entryFile: RegularFileProperty

    @get:OutputFile
    abstract val archiveFile: RegularFileProperty

    @TaskAction
    fun packageJar() {
        val directory = classesDirectory.get().asFile
        if (!directory.isDirectory) {
            throw GradleException("Natsu classes directory not found: ${directory.path}")
        }
        val classes = linkedMapOf<String, ByteArray>()
        directory.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .forEach { file ->
                val name = file.relativeTo(directory).invariantSeparatorsPath.removeSuffix(".class")
                classes[name] = file.readBytes()
            }
        val mainName = entryFile.get().asFile.readText(Charsets.UTF_8).trim()
        if (mainName.isEmpty()) {
            throw GradleException("Natsu entry point metadata is empty")
        }
        val output = archiveFile.get().asFile
        try {
            NatsuJar.write(classes, mainName, output)
        } catch (error: JvmBackendException) {
            throw GradleException("Natsu jar packaging failed: ${error.message}", error)
        }
        logger.lifecycle("Built Natsu jar ${output.path}")
    }
}
