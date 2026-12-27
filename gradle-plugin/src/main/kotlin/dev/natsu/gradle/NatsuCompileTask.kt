package dev.natsu.gradle

import dev.natsu.backend.JvmBackend
import dev.natsu.backend.JvmBackendException
import dev.natsu.compiler.Frontend
import dev.natsu.compiler.ModuleLoader
import dev.natsu.diagnostic.DiagnosticRenderer
import dev.natsu.diagnostic.WarningLevel
import dev.natsu.source.SourceFile
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.Syntax
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

abstract class NatsuCompileTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDirectory: DirectoryProperty

    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mainFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val dependencyDirectories: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val classesDirectory: DirectoryProperty

    @get:OutputFile
    abstract val entryFile: RegularFileProperty

    @TaskAction
    fun compile() {
        val root = sourceDirectory.get().asFile
        if (!root.isDirectory) {
            throw GradleException("Natsu source directory not found: ${root.path}")
        }
        val files = root.walkTopDown()
            .filter { it.isFile && it.extension == "nat" }
            .sortedBy { it.path }
            .toList()
        if (files.isEmpty()) {
            throw GradleException("No .nat source files found in ${root.path}")
        }
        val entry = selectEntry(root, files)
        val source = SourceFile(entry.path, readText(entry))
        val roots = listOf(root) + dependencyDirectories.files.filter { it.isDirectory }
        val loaded = Frontend(ModuleLoader.roots(roots)::read).load(source, includeModuleFiles = true)
        loaded.diagnostics.forEach { group ->
            group.diagnostics.forEach { diagnostic ->
                val rendered = DiagnosticRenderer.render(group.source, diagnostic)
                if (diagnostic.warningLevel == WarningLevel.ERROR) logger.error(rendered) else logger.warn(rendered)
            }
        }
        if (loaded.hasErrors) {
            throw GradleException("Natsu compilation failed")
        }
        val mainName = loaded.rootMain ?: throw GradleException("Natsu root module '${loaded.root?.namespace}' has no main")
        val main = loaded.program.functions.firstOrNull { it.name == mainName }
        if (main == null || main.params.isNotEmpty()) {
            throw GradleException("No main function in Natsu entry module '${loaded.root?.namespace}'")
        }
        val classes = try {
            JvmBackend(loaded.program).compile()
        } catch (error: JvmBackendException) {
            throw GradleException("Natsu backend error: ${error.message}", error)
        }
        val output = classesDirectory.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        classes.forEach { (internalName, bytes) ->
            val target = File(output, internalName.replace('/', File.separatorChar) + ".class")
            target.parentFile?.mkdirs()
            target.writeBytes(bytes)
        }
        val entryOutput = entryFile.get().asFile
        entryOutput.parentFile?.mkdirs()
        entryOutput.writeText(mainName, Charsets.UTF_8)
        logger.lifecycle("Compiled ${classes.size} Natsu class(es) from ${files.size} source file(s)")
    }

    private fun selectEntry(root: File, files: List<File>): File {
        mainFile.orNull?.asFile?.let { configured ->
            if (!configured.isFile) throw GradleException("Configured Natsu main file not found: ${configured.path}")
            return configured
        }
        val conventional = File(root, "Main.nat")
        if (conventional.isFile) return conventional
        val candidates = files.filter { declaresMain(it) }
        return when (candidates.size) {
            1    -> candidates.single()
            0    -> throw GradleException(
                "No Natsu entry point: create ${conventional.path}, add a top-level main function, or set natsu.mainFile",
            )
            else -> throw GradleException(
                "Multiple Natsu entry points found (${candidates.joinToString { it.relativeTo(root).path }}); set natsu.mainFile",
            )
        }
    }

    private fun declaresMain(file: File): Boolean {
        val parsed = Syntax.parse(SourceFile(file.path, readText(file)))
        if (parsed.diagnostics.any { it.warningLevel == WarningLevel.ERROR }) return false
        return parsed.module.declarations.any { it is FunctionDecl && it.name == "main" }
    }

    private fun readText(file: File): String =
        file.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
}
