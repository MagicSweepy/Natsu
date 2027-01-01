package dev.natsu.compiler

import dev.natsu.core.CoreInliner
import dev.natsu.core.CoreLowering
import dev.natsu.core.CoreLoweringException
import dev.natsu.core.CoreProgram
import dev.natsu.core.CoreSpans
import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.DiagnosticEdit
import dev.natsu.diagnostic.DiagnosticFix
import dev.natsu.diagnostic.Suggestions
import dev.natsu.diagnostic.WarningLevel
import dev.natsu.scope.ModuleCatalog
import dev.natsu.scope.ModuleTable
import dev.natsu.scope.Resolve
import dev.natsu.scope.ResolveResult
import dev.natsu.source.ModuleSourceMap
import dev.natsu.source.ModuleSourceSegment
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.Decl
import dev.natsu.syntax.EffectDecl
import dev.natsu.syntax.EnumDecl
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.ModuleAST
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.Span
import dev.natsu.syntax.Syntax
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.UsingDecl
import dev.natsu.type.FunctionSignature
import dev.natsu.type.TypeCheck
import dev.natsu.type.TypeCheckResult
import java.io.File
import java.util.IdentityHashMap

class Frontend(private val catalog: ModuleCatalog = ModuleCatalog.EMPTY,
               private val readModule: (String) -> List<SourceFile>) {
    constructor(readModule: (String) -> List<SourceFile>) : this(ModuleCatalog.EMPTY, readModule)

    data class LoadedModule(val source: SourceFile,
                            val namespace: String,
                            val resolved: ResolveResult,
                            val checked: TypeCheckResult,
                            val program: CoreProgram,
                            val sourceMap: ModuleSourceMap? = null)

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

    fun load(root: SourceFile,
             includeModuleFiles: Boolean = false,
             keepTypeErrors: Boolean = false): LoadResult {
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

        fun missingModuleFixes(using: UsingDecl, dependency: String): List<DiagnosticFix> {
            val namespaces = LinkedHashSet<String>()
            namespaces.addAll(loaded.keys)
            namespaces.addAll(catalog.namespaces())
            val span = dependencySpan(using, dependency)
            return Suggestions.nearest(dependency, namespaces).map { candidate ->
                DiagnosticFix(
                    "Replace module '$dependency' with '$candidate'",
                    listOf(DiagnosticEdit(span, candidate)),
                )
            }
        }

        fun loadModule(files: List<SourceFile>, expected: String?): LoadedModule? {
            if (files.isEmpty()) return null
            val primary = files.first()
            val parsed = files.map { file -> file to Syntax.parse(file) }
            parsed.forEach { (file, result) -> report(file, result.diagnostics) }
            if (parsed.any { (_, result) -> result.diagnostics.any { it.warningLevel == WarningLevel.ERROR } }) {
                return null
            }
            val namespace = declaredNamespace(parsed.first().second.module)
            parsed.drop(1).forEach { (file, result) ->
                val declared = declaredNamespace(result.module)
                if (declared != namespace) {
                    fail(file, "Module '$namespace' has a file declaring namespace '$declared'", result.module.span)
                    return null
                }
            }
            if (expected != null && namespace != expected) {
                fail(primary, "Module '$expected' declares namespace '$namespace'", parsed.first().second.module.span)
                return null
            }
            loaded[namespace]?.let { return it }
            if (!visiting.add(namespace)) {
                fail(primary, "Cyclic module import involving '$namespace'", parsed.first().second.module.span)
                return null
            }
            try {
                val merged = mergeSources(namespace, parsed.map { (file, result) -> file to result.module })
                if (merged == null) {
                    fail(primary, "Duplicate declaration in module '$namespace'", parsed.first().second.module.span)
                    return null
                }
                val source = merged.source
                val module = merged.module
                val mapping = merged.mapping

                fun reportMapped(items: List<Diagnostic>) {
                    if (mapping == null) {
                        report(source, items)
                        return
                    }
                    val groups = linkedMapOf<SourceFile, MutableList<Diagnostic>>()
                    items.forEach { diagnostic ->
                        val mapped = mapDiagnostic(diagnostic, mapping)
                        if (mapped == null) {
                            report(source, listOf(diagnostic))
                        } else {
                            groups.getOrPut(mapped.first) { arrayListOf() }.add(mapped.second)
                        }
                    }
                    groups.forEach { (originSource, mapped) -> report(originSource, mapped) }
                }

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
                        fail(primary, "Cyclic module import involving '$dependency'", using.span)
                        dependencyFailed = true
                        return@forEach
                    }
                    val dependencyFiles = readModule(dependency)
                    if (dependencyFiles.isEmpty()) {
                        if (missing.add(dependency)) {
                            reportMapped(
                                listOf(
                                    Diagnostic(
                                        WarningLevel.ERROR,
                                        "Module '$dependency' not found",
                                        using.span,
                                        code = "module-not-found",
                                        fixes = missingModuleFixes(using, dependency),
                                    ),
                                ),
                            )
                        }
                        dependencyFailed = true
                        return@forEach
                    }
                    if (loadModule(dependencyFiles, dependency) == null) {
                        dependencyFailed = true
                    }
                }
                if (dependencyFailed) {
                    return null
                }
                val table = ModuleTable(loaded.values.associate { it.namespace to it.resolved.moduleScope })
                val signatures = IdentityHashMap<FunctionDecl, FunctionSignature>()
                loaded.values.forEach { signatures.putAll(it.checked.universe.signatureIndex) }
                val resolved = Resolve.resolve(source, module, table, mapping, catalog,
                                               Stdlib.preludeNamespaces().toSet())
                reportMapped(resolved.diagnostics)
                if (resolved.diagnostics.any { it.warningLevel == WarningLevel.ERROR }) {
                    return null
                }
                val checked = TypeCheck.check(resolved, table, signatures)
                reportMapped(checked.diagnostics)
                if (checked.diagnostics.any { it.warningLevel == WarningLevel.ERROR } && !keepTypeErrors) {
                    return null
                }
                val program = try {
                    CoreLowering(resolved, checked).lower()
                } catch (error: CoreLoweringException) {
                    if (!keepTypeErrors) {
                        fail(source, error.message ?: "core lowering failed", error.span ?: Span.NONE)
                        return null
                    }
                    CoreProgram.EMPTY
                }
                val loadedModule = LoadedModule(source, namespace, resolved, checked, program, mapping)
                loaded[namespace] = loadedModule
                return loadedModule
            } finally {
                visiting.remove(namespace)
            }
        }

        val preludeNamespaces = Stdlib.preludeNamespaces()
        val rootNamespace = declaredNamespace(Syntax.parse(root).module)
        val rootPreludeIndex = preludeNamespaces.indexOf(rootNamespace)

        fun loadPrelude(namespace: String) {
            if (loaded.containsKey(namespace) || namespace in visiting) return
            val preludeFiles = readModule(namespace).ifEmpty { Stdlib.read(namespace) }
            if (preludeFiles.isNotEmpty()) {
                loadModule(preludeFiles, namespace)
            }
        }

        if (rootPreludeIndex < 0) {
            preludeNamespaces.forEach(::loadPrelude)
        } else {
            preludeNamespaces.take(rootPreludeIndex).forEach(::loadPrelude)
        }
        val rootFiles = if (includeModuleFiles) rootModuleFiles(root) else listOf(root)
        val rootModule = loadModule(rootFiles, null)
        if (rootPreludeIndex >= 0) {
            preludeNamespaces.drop(rootPreludeIndex + 1).forEach(::loadPrelude)
        }
        val modules = loaded.values.toList()
        return LoadResult(modules, CoreInliner(merge(modules.map { it.program })).run(), diagnostics, rootModule)
    }

    private fun mapDiagnostic(diagnostic: Diagnostic,
                              mapping: ModuleSourceMap): Pair<SourceFile, Diagnostic>? {
        val origin = mapping.origin(diagnostic.span) ?: return null
        val fixes = diagnostic.fixes.mapNotNull { fix ->
            val edits = fix.edits.mapNotNull { edit ->
                val mapped = mapping.origin(edit.span) ?: return@mapNotNull null
                if (mapped.source.path != origin.source.path) return@mapNotNull null
                DiagnosticEdit(mapped.span, edit.replacement)
            }
            if (edits.size == fix.edits.size) DiagnosticFix(fix.title, edits) else null
        }
        return origin.source to diagnostic.copy(span = origin.span, fixes = fixes)
    }

    private fun dependencySpan(using: UsingDecl, dependency: String): Span {
        val start = using.path.span.start
        val pathEnd = using.path.span.end
        if (using.wildcard || using.names.isNotEmpty()) return Span(start, pathEnd)
        val last = using.path.parts.last()
        val end = pathEnd - last.length - 1
        return Span(start, end.coerceAtLeast(start))
    }

    private fun rootModuleFiles(root: SourceFile): List<SourceFile> {
        val namespace = declaredNamespace(Syntax.parse(root).module)
        if (namespace.isEmpty()) return listOf(root)
        val rootPath = normalizedPath(root.path)
        val siblings = readModule(namespace)
            .filter { normalizedPath(it.path) != rootPath }
            .filter { File(it.path).isFile }
            .filter { declaredNamespace(Syntax.parse(it).module) == namespace }
        return listOf(root) + siblings
    }

    private fun normalizedPath(path: String): String = try {
        File(path).canonicalPath
    } catch (_: Exception) {
        path
    }

    private data class MergedModule(val source: SourceFile,
                                    val module: ModuleAST,
                                    val mapping: ModuleSourceMap?)

    private fun mergeSources(namespace: String, files: List<Pair<SourceFile, ModuleAST>>): MergedModule? {
        if (files.size == 1) return MergedModule(files.first().first, files.first().second, null)
        val names = linkedSetOf<String>()
        files.forEach { (_, module) ->
            module.declarations.forEach { declaration ->
                val name = declarationName(declaration)
                if (name != null && !names.add(name)) return null
            }
        }
        val builder = StringBuilder()
        val segments = arrayListOf<ModuleSourceSegment>()
        files.forEachIndexed { index, (file, module) ->
            if (index > 0) builder.append('\n')
            val text = file.text
            val namespaceSpan = module.namespace?.span
            val removedStart = if (index == 0 || namespaceSpan == null)
                0
            else
                namespaceSpan.start.coerceIn(0, text.length)
            val removedLength = if (index == 0 || namespaceSpan == null)
                0
            else
                namespaceSpan.end.coerceIn(removedStart, text.length) - removedStart
            val mergedStart = builder.length
            if (removedLength == 0) {
                builder.append(text)
            } else {
                builder.append(text.removeRange(removedStart, removedStart + removedLength))
            }
            segments.add(ModuleSourceSegment(file, mergedStart, builder.length, removedStart, removedLength))
        }
        val source = SourceFile("$namespace/", builder.toString())
        return MergedModule(source, Syntax.parse(source).module, ModuleSourceMap(segments))
    }

    private fun declarationName(declaration: Decl): String? = when (declaration) {
        is LetDecl      -> declaration.name
        is FunctionDecl -> declaration.name
        is ClassDecl    -> declaration.name
        is TraitDecl    -> declaration.name
        is ObjectDecl   -> declaration.name
        is EnumDecl     -> declaration.name
        is EffectDecl   -> declaration.name
        else                             -> null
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
