package dev.natsu.command

import dev.natsu.core.CoreLowering
import dev.natsu.core.CoreLoweringException
import dev.natsu.core.CoreProgram
import dev.natsu.core.CoreSpans
import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.WarningLevel
import dev.natsu.scope.ModuleTable
import dev.natsu.scope.Resolve
import dev.natsu.scope.ResolveResult
import dev.natsu.source.SourceFile
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.ModuleAST
import dev.natsu.syntax.Span
import dev.natsu.syntax.Syntax
import dev.natsu.type.FunctionSignature
import dev.natsu.type.TypeCheck
import dev.natsu.type.TypeCheckResult
import java.util.IdentityHashMap

class ModuleLoader(private val readModule: (String) -> SourceFile?) {
    data class LoadedModule(val source: SourceFile,
                            val namespace: String,
                            val resolved: ResolveResult,
                            val checked: TypeCheckResult,
                            val program: CoreProgram)

    data class ModuleDiagnostics(val source: SourceFile, val diagnostics: List<Diagnostic>)

    data class LoadResult(val modules: List<LoadedModule>,
                          val program: CoreProgram,
                          val diagnostics: List<ModuleDiagnostics>,
                          val root: LoadedModule?) {
        val hasErrors: Boolean
            get() = diagnostics.any { group ->
                group.diagnostics.any { it.warningLevel == WarningLevel.ERROR }
            }

        val rootMain: String?
            get() = root?.let { if (it.namespace.isEmpty()) "main" else "${it.namespace}#main" }

        private val spanSources: IdentityHashMap<Span, SourceFile> = IdentityHashMap<Span, SourceFile>().also { map ->
            modules.forEach { module ->
                CoreSpans.collect(module.program).forEach { span -> map.putIfAbsent(span, module.source) }
            }
        }

        fun sourceOf(span: Span?): SourceFile? = span?.let { spanSources[it] }
    }

    fun load(root: SourceFile): LoadResult {
        val loaded = linkedMapOf<String, LoadedModule>()
        val diagnostics = arrayListOf<ModuleDiagnostics>()
        val visiting = linkedSetOf<String>()

        fun report(source: SourceFile, items: List<Diagnostic>) {
            if (items.isNotEmpty()) {
                diagnostics.add(ModuleDiagnostics(source, items))
            }
        }

        fun fail(source: SourceFile, message: String, span: Span) {
            report(source, listOf(Diagnostic(WarningLevel.ERROR, message, span)))
        }

        fun loadModule(source: SourceFile, expected: String?): LoadedModule? {
            val parsed = Syntax.parse(source)
            report(source, parsed.diagnostics)
            if (parsed.diagnostics.any { it.warningLevel == WarningLevel.ERROR }) {
                return null
            }
            val module = parsed.module
            val namespace = declaredNamespace(module)
            if (expected != null && namespace != expected) {
                fail(source, "Module '$expected' declares namespace '$namespace'", module.span)
                return null
            }
            loaded[namespace]?.let { return it }
            if (!visiting.add(namespace)) {
                fail(source, "Cyclic module import involving '$namespace'", module.span)
                return null
            }
            try {
                var dependencyFailed = false
                val missing = linkedSetOf<String>()
                module.usings.forEach { using ->
                    val dependency = when {
                        using.wildcard           -> using.path.text
                        using.names.isNotEmpty() -> using.path.text
                        else                     -> using.path.parts.dropLast(1).joinToString(".")
                    }
                    if (dependency.isEmpty()) {
                        return@forEach
                    }
                    if (loaded.containsKey(dependency)) {
                        return@forEach
                    }
                    if (dependency in visiting) {
                        fail(source, "Cyclic module import involving '$dependency'", using.span)
                        dependencyFailed = true
                        return@forEach
                    }
                    val dependencySource = readModule(dependency)
                    if (dependencySource == null) {
                        if (missing.add(dependency)) {
                            fail(source, "Module '$dependency' not found", using.span)
                        }
                        dependencyFailed = true
                        return@forEach
                    }
                    if (loadModule(dependencySource, dependency) == null) {
                        dependencyFailed = true
                    }
                }
                if (dependencyFailed) {
                    return null
                }
                val table = ModuleTable(loaded.values.associate { it.namespace to it.resolved.moduleScope })
                val signatures = IdentityHashMap<FunctionDecl, FunctionSignature>()
                loaded.values.forEach { signatures.putAll(it.checked.universe.signatureIndex) }
                val resolved = Resolve.resolve(source, module, table)
                report(source, resolved.diagnostics)
                if (resolved.diagnostics.any { it.warningLevel == WarningLevel.ERROR }) {
                    return null
                }
                val checked = TypeCheck.check(resolved, table, signatures)
                report(source, checked.diagnostics)
                if (checked.diagnostics.any { it.warningLevel == WarningLevel.ERROR }) {
                    return null
                }
                val program = try {
                    CoreLowering(resolved, checked).lower()
                } catch (error: CoreLoweringException) {
                    fail(source, error.message ?: "core lowering failed", error.span ?: Span.NONE)
                    return null
                }
                val loadedModule = LoadedModule(source, namespace, resolved, checked, program)
                loaded[namespace] = loadedModule
                return loadedModule
            } finally {
                visiting.remove(namespace)
            }
        }

        val rootModule = loadModule(root, null)
        val modules = loaded.values.toList()
        return LoadResult(modules, merge(modules.map { it.program }), diagnostics, rootModule)
    }

    private fun declaredNamespace(module: ModuleAST): String
        = module.namespace?.name?.text ?: ""

    private fun merge(programs: List<CoreProgram>): CoreProgram = CoreProgram(
        functions = programs.flatMap { it.functions },
        classes = programs.flatMap { it.classes },
        traits = programs.flatMap { it.traits },
        enums = programs.flatMap { it.enums },
        effects = programs.flatMap { it.effects },
        objects = programs.flatMap { it.objects },
        exposes = programs.flatMap { it.exposes },
        values = programs.flatMap { it.values })
}