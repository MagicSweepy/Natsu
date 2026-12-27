package dev.natsu.compiler

import dev.natsu.scope.ModuleCatalog
import dev.natsu.scope.ModuleExport
import dev.natsu.scope.SymbolKind
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.ConstructorPattern
import dev.natsu.syntax.Decl
import dev.natsu.syntax.EffectDecl
import dev.natsu.syntax.EnumDecl
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.Syntax
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.TuplePattern
import dev.natsu.syntax.VariablePattern
import dev.natsu.syntax.Visibility
import java.io.File
import java.io.IOException

class SourceModuleCatalog(private val rootDirectories: List<File>,
                          private val readModule: (String) -> List<SourceFile>) : ModuleCatalog {
    constructor(rootDirectory: File, readModule: (String) -> List<SourceFile>) :
        this(listOf(rootDirectory), readModule)

    private val namespaces by lazy { discoverNamespaces() }
    private val exportsByNamespace = HashMap<String, List<ModuleExport>>()

    override fun namespaces(): List<String> = namespaces

    override fun exports(namespace: String): List<ModuleExport> =
        exportsByNamespace.getOrPut(namespace) { exportsOf(namespace) }

    private fun discoverNamespaces(): List<String> {
        val found = linkedSetOf<String>()
        rootDirectories.forEach { root ->
            if (!root.isDirectory) return@forEach
            root.walkTopDown()
                .onFail { _, _ -> }
                .filter { it.isFile && it.extension.equals("nat", ignoreCase = true) }
                .forEach { file ->
                    val source = try {
                        readSourceFile(file)
                    } catch (_: IOException) {
                        return@forEach
                    }
                    val namespace = Syntax.parse(source).module.namespace?.name?.text
                    if (!namespace.isNullOrEmpty()) found.add(namespace)
                }
        }
        found.addAll(Stdlib.namespaces())
        return found.sorted()
    }

    private fun exportsOf(namespace: String): List<ModuleExport> {
        val result = LinkedHashSet<ModuleExport>()
        readModule(namespace).forEach { source ->
            val module = Syntax.parse(source).module
            if (module.namespace?.name?.text != namespace) return@forEach
            module.declarations.forEach { declaration ->
                collect(declaration, namespace, result)
            }
        }
        return result.toList()
    }

    private fun collect(declaration: Decl, namespace: String, result: MutableSet<ModuleExport>) {
        fun add(name: String, kind: SymbolKind) {
            if (name.isNotEmpty() && importable(declaration)) result.add(ModuleExport(namespace, name, kind))
        }
        when (declaration) {
            is FunctionDecl -> add(declaration.name, SymbolKind.FUNCTION)
            is LetDecl -> {
                if (declaration.pattern == null) {
                    add(declaration.name, SymbolKind.VALUE)
                } else {
                    patternNames(declaration.pattern).forEach { add(it, SymbolKind.VALUE) }
                }
            }
            is ClassDecl -> {
                add(declaration.name, SymbolKind.CLASS)
                if (declaration.constructorVisibility != Visibility.PRIVATE &&
                    declaration.constructorVisibility != Visibility.PACKAGE
                ) {
                    result.add(ModuleExport(namespace, declaration.name, SymbolKind.CONSTRUCTOR))
                }
            }
            is TraitDecl -> add(declaration.name, SymbolKind.TRAIT)
            is ObjectDecl -> add(declaration.name, SymbolKind.OBJECT)
            is EnumDecl -> {
                add(declaration.name, SymbolKind.ENUM)
                if (importable(declaration)) {
                    declaration.cases.forEach { result.add(ModuleExport(namespace, it.name, SymbolKind.CONSTRUCTOR)) }
                }
            }
            is EffectDecl -> {
                result.add(ModuleExport(namespace, declaration.name, SymbolKind.EFFECT))
                declaration.operations.forEach {
                    result.add(ModuleExport(namespace, it.name, SymbolKind.OPERATION))
                }
            }
            is ExposeDecl -> add(declaration.name, SymbolKind.EXPOSE)
        }
    }

    private fun importable(declaration: Decl): Boolean {
        val visibility = when (declaration) {
            is FunctionDecl -> declaration.modifiers.visibility
            is LetDecl      -> declaration.modifiers.visibility
            is ClassDecl    -> declaration.modifiers.visibility
            is TraitDecl    -> declaration.modifiers.visibility
            is ObjectDecl   -> declaration.modifiers.visibility
            is EnumDecl     -> declaration.modifiers.visibility
            is ExposeDecl   -> declaration.modifiers.visibility
            is EffectDecl   -> Visibility.PUBLIC
        }
        return visibility != Visibility.PRIVATE && visibility != Visibility.PACKAGE
    }

    private fun patternNames(pattern: Pattern): List<String> {
        val names = arrayListOf<String>()
        when (pattern) {
            is VariablePattern -> names.add(pattern.name)
            is ConstructorPattern -> pattern.arguments.forEach { names.addAll(patternNames(it)) }
            is TuplePattern -> pattern.elements.forEach { names.addAll(patternNames(it)) }
            is OrPattern -> names.addAll(patternNames(pattern.alternatives.first()))
            else -> Unit
        }
        return names
    }
}
