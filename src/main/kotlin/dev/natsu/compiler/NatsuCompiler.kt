package dev.natsu.compiler

import dev.natsu.core.CoreProgram
import dev.natsu.scope.ModuleCatalog
import dev.natsu.source.SourceFile
import java.io.File

data class CompiledProgram(val modules: List<Frontend.LoadedModule>,
                           val classes: Map<String, ByteArray>,
                           val entry: String,
                           val program: CoreProgram,
                           val diagnostics: List<Frontend.ModuleDiagnostics>)

class NatsuCompilationException(val diagnostics: List<Frontend.ModuleDiagnostics>) :
    RuntimeException("Natsu compilation failed")

/**
 * Stable compiler entry point for tools. [load] exposes all front-end diagnostics;
 * [compile] only succeeds for a program without errors.
 */
class NatsuCompiler(private val readModule: (String) -> List<SourceFile>,
                    private val backend: Backend = JvmCompilerBackend,
                    private val catalog: ModuleCatalog = ModuleCatalog.EMPTY) {
    constructor(readModule: (String) -> List<SourceFile>) : this(readModule, JvmCompilerBackend)

    fun load(root: SourceFile,
             includeModuleFiles: Boolean = false,
             keepTypeErrors: Boolean = false): Frontend.LoadResult =
        Frontend(catalog = catalog, readModule = readModule)
            .load(root, includeModuleFiles, keepTypeErrors)

    fun compile(root: SourceFile, includeModuleFiles: Boolean = false): CompiledProgram =
        compile(load(root, includeModuleFiles))

    fun compile(loaded: Frontend.LoadResult): CompiledProgram {
        if (loaded.hasErrors) throw NatsuCompilationException(loaded.diagnostics)
        val entry = loaded.rootMain ?: throw NatsuCompilationException(loaded.diagnostics)
        val classes = backend.compile(loaded.program)
        return CompiledProgram(loaded.modules, classes, entry, loaded.program, loaded.diagnostics)
    }

    fun buildJar(root: SourceFile, output: File, includeModuleFiles: Boolean = false): Int {
        val compiled = compile(root, includeModuleFiles)
        return backend.buildJar(compiled.program, compiled.classes, compiled.entry, output)
    }

    companion object {
        fun forDirectory(rootDirectory: File): NatsuCompiler {
            val loader = ModuleLoader.directory(rootDirectory)
            return NatsuCompiler(loader::read, catalog = SourceModuleCatalog(rootDirectory, loader::read))
        }
    }
}
