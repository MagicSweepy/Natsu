package dev.natsu.ide

import dev.natsu.compiler.Frontend
import dev.natsu.compiler.PrimitiveTypes
import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.scope.ModuleCatalog
import dev.natsu.scope.Symbol
import dev.natsu.scope.SymbolKind
import dev.natsu.source.SourceFile
import dev.natsu.syntax.Lexer
import dev.natsu.syntax.TokenKind
import dev.natsu.type.TApp
import dev.natsu.type.TConst
import dev.natsu.type.TFun
import dev.natsu.type.Type
import dev.natsu.type.TypeOps
import dev.natsu.syntax.AssignExpr
import dev.natsu.syntax.BinaryExpr
import dev.natsu.syntax.BlockExpr
import dev.natsu.syntax.CallExpr
import dev.natsu.syntax.CaseDecl
import dev.natsu.syntax.CatchExpr
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.ConstructorPattern
import dev.natsu.syntax.Decl
import dev.natsu.syntax.DeclStatement
import dev.natsu.syntax.EffectDecl
import dev.natsu.syntax.EnumDecl
import dev.natsu.syntax.Expr
import dev.natsu.syntax.ExprStatement
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.FieldAccessExpr
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.HandleExpr
import dev.natsu.syntax.IfExpr
import dev.natsu.syntax.InfixExpr
import dev.natsu.syntax.LambdaExpr
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.LiteralPattern
import dev.natsu.syntax.MatchExpr
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.OperationDecl
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.Span
import dev.natsu.syntax.Syntax
import dev.natsu.syntax.ThrowExpr
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.TupleExpr
import dev.natsu.syntax.TupleIndexExpr
import dev.natsu.syntax.TuplePattern
import dev.natsu.syntax.UnaryExpr
import dev.natsu.syntax.VariablePattern
import dev.natsu.syntax.WildcardPattern
import java.io.File

enum class IdeSymbolKind {
    NAMESPACE,
    FUNCTION,
    VALUE,
    CLASS,
    TRAIT,
    OBJECT,
    ENUM,
    ENUM_CASE,
    EFFECT,
    OPERATION,
    EXPOSE,
    TYPE,
    CONSTRUCTOR,
    PARAMETER,
    LOCAL,
    FIELD,
    EXTERNAL,
}

data class IdeSymbol(val name: String,
                     val kind: IdeSymbolKind,
                     val span: Span,
                     val children: List<IdeSymbol> = emptyList())

data class IdeCompletion(val name: String,
                         val kind: IdeSymbolKind,
                         val detail: String? = null)

data class IdeDefinition(val name: String,
                         val kind: IdeSymbolKind,
                         val file: String,
                         val span: Span,
                         val owner: String? = null)

data class IdeUsage(val file: String, val span: Span)

/** Offset-based queries used by IDE integrations; currently symbol listing and visible names. */
class NatsuIdeService {
    private companion object {
        val TYPE_COMPLETION_KINDS = setOf(
            IdeSymbolKind.TYPE,
            IdeSymbolKind.CLASS,
            IdeSymbolKind.TRAIT,
            IdeSymbolKind.ENUM,
            IdeSymbolKind.EFFECT,
            IdeSymbolKind.EXTERNAL,
        )
        val TYPE_COMPLETION_SYMBOL_KINDS = setOf(
            SymbolKind.TYPE,
            SymbolKind.CLASS,
            SymbolKind.TRAIT,
            SymbolKind.ENUM,
            SymbolKind.EFFECT,
            SymbolKind.EXTERNAL,
        )
        val BUILTIN_TYPE_NAMES = listOf(
            "Bool", "String", "Char", "Unit", "Nothing", "List", "io", "exn",
        )
    }

    fun visibleSymbols(module: Frontend.LoadedModule): List<IdeCompletion> =
        moduleSymbols(module).filterNot { it.isExtension }.map { symbol ->
            val kind = if (symbol.kind == SymbolKind.CLASS && PrimitiveTypes.isPrimitive(symbol.name)) {
                IdeSymbolKind.TYPE
            } else {
                completionKind(symbol.kind)
            }
            IdeCompletion(symbol.name, kind, symbol.namespace.ifEmpty { null })
        }

    fun visibleTypeSymbols(module: Frontend.LoadedModule): List<IdeCompletion> {
        val result = LinkedHashMap<String, IdeCompletion>()
        visibleSymbols(module).filter { it.kind in TYPE_COMPLETION_KINDS }.forEach { result.putIfAbsent(it.name, it) }
        BUILTIN_TYPE_NAMES.forEach { result.putIfAbsent(it, IdeCompletion(it, IdeSymbolKind.TYPE, "builtin")) }
        return result.values.toList()
    }

    fun memberCompletions(module: Frontend.LoadedModule, offset: Int): List<IdeCompletion> {
        val types = module.checked.expressionTypes
        val field = types.keys
            .filterIsInstance<FieldAccessExpr>()
            .filter { offset in it.span.start..it.span.end }
            .minByOrNull { it.span.end - it.span.start }
            ?: return emptyList()
        val receiverType = types[field.receiver] ?: return emptyList()
        val owner = ownerName(receiverType) ?: return emptyList()
        val completions = LinkedHashMap<String, IdeCompletion>()
        module.checked.universe.memberKinds(owner).forEach { member ->
            completions[member.name] = IdeCompletion(member.name, completionKind(member.kind), owner)
        }
        module.checked.universe.allVisibleExtensions().forEach { extension ->
            val function = extension.scheme.type as? TFun ?: return@forEach
            val receiver = function.params.firstOrNull() ?: return@forEach
            if (ownerName(receiver) == owner) {
                completions.putIfAbsent(extension.symbol.name, IdeCompletion(extension.symbol.name, IdeSymbolKind.FUNCTION, owner))
            }
        }
        return completions.values.toList()
    }

    fun importCandidates(catalog: ModuleCatalog,
                         namespace: String,
                         typesOnly: Boolean = false): List<IdeCompletion> {
        val result = LinkedHashMap<String, IdeCompletion>()
        catalog.namespaces().forEach { candidateNamespace ->
            if (candidateNamespace == namespace) return@forEach
            catalog.exports(candidateNamespace).forEach { export ->
                if (typesOnly && export.kind !in TYPE_COMPLETION_SYMBOL_KINDS) return@forEach
                val key = "$candidateNamespace.${export.name}"
                result.putIfAbsent(
                    key,
                    IdeCompletion(export.name, completionKind(export.kind), candidateNamespace),
                )
            }
        }
        return result.values.toList()
    }

    private fun ownerName(type: Type): String? = when (val pruned = TypeOps.prune(type)) {
        is TConst -> pruned.name
        is TApp    -> (TypeOps.prune(pruned.const) as? TConst)?.name
        else       -> null
    }

    fun isTypeContext(source: SourceFile, offset: Int): Boolean {
        val tokens = Lexer(source, DiagnosticPool()).lex()
            .filter { it.kind != TokenKind.EOF && it.kind != TokenKind.NEWLINE }
        if (tokens.isEmpty()) return false
        var index = tokens.indexOfLast { token ->
            token.span.end <= offset && !(token.kind == TokenKind.IDENTIFIER && token.span.end == offset && offset < source.text.length)
        }
        if (index < 0) return false
        if (tokens[index].kind == TokenKind.IDENTIFIER && offset <= tokens[index].span.end) {
            index--
        }
        if (index < 0) return false
        val previous = tokens[index]
        if (previous.text == ":" || previous.text == "->" || previous.text == "@" || previous.text == "[") return true
        if (previous.text == ",") {
            var depth = 0
            for (i in index downTo 0) {
                when (tokens[i].text) {
                    "]" -> depth++
                    "[" -> {
                        if (depth == 0) return true
                        depth--
                    }
                }
            }
            return false
        }
        if (previous.text == ".") {
            var cursor = index
            while (cursor >= 0 && (tokens[cursor].kind == TokenKind.IDENTIFIER || tokens[cursor].text == ".")) cursor--
            if (cursor < 0) return false
            val before = tokens[cursor]
            return before.text == ":" || before.text == "->" || before.text == "@"
        }
        return false
    }

    fun definitions(module: Frontend.LoadedModule, name: String): List<IdeDefinition> {
        val own = moduleSymbols(module)
        val members = module.resolved.moduleScope.declaredMembers.values.flatMap { it.values }
        return (own + members)
            .distinct()
            .filter { it.name == name }
            .map { symbol ->
                val origin = if (symbol.namespace == module.namespace) {
                    module.sourceMap?.translate(symbol.file, symbol.span) ?: (symbol.file to symbol.span)
                } else {
                    symbol.file to symbol.span
                }
                IdeDefinition(symbol.name, completionKind(symbol.kind), origin.first, origin.second, symbol.owner)
            }
    }

    fun referenceDefinition(loaded: Frontend.LoadResult,
                            path: String,
                            offset: Int,
                            name: String? = null): IdeDefinition? {
        var best: Pair<Int, IdeDefinition>? = null
        loaded.modules.forEach { module ->
            val map = module.sourceMap
            val references = module.resolved.moduleScope.references + module.checked.memberReferences
            references.forEach { reference ->
                if (name != null && reference.target.name != name) return@forEach
                val usage = map?.translate(reference.file, reference.span) ?: (reference.file to reference.span)
                if (usage.first != path) return@forEach
                if (offset !in usage.second.start..usage.second.end) return@forEach
                val target = map?.translate(reference.target.file, reference.target.span)
                    ?: (reference.target.file to reference.target.span)
                val definition = IdeDefinition(
                    reference.target.name,
                    completionKind(reference.target.kind),
                    target.first,
                    target.second,
                    reference.target.owner,
                )
                val length = usage.second.end - usage.second.start
                if (best == null || length < best!!.first) best = length to definition
            }
        }
        return best?.second
    }

    fun usages(loaded: Frontend.LoadResult, definition: IdeDefinition): List<IdeUsage> {
        val result = arrayListOf<IdeUsage>()
        loaded.modules.forEach { module ->
            val map = module.sourceMap
            val references = module.resolved.moduleScope.references + module.checked.memberReferences
            references.forEach { reference ->
                if (reference.target.name != definition.name) return@forEach
                val target = map?.translate(reference.target.file, reference.target.span)
                    ?: (reference.target.file to reference.target.span)
                if (target.first != definition.file || target.second != definition.span) return@forEach
                val usage = map?.translate(reference.file, reference.span) ?: (reference.file to reference.span)
                result += IdeUsage(usage.first, usage.second)
            }
        }
        return result.distinctBy { it.file to it.span }
    }

    fun usagesInProject(rootDirectory: File, definition: IdeDefinition): List<IdeUsage> =
        NatsuProjectIndex(rootDirectory).usages(definition)

    private fun moduleSymbols(module: Frontend.LoadedModule): List<Symbol> {
        val scope = module.resolved.moduleScope
        val result = LinkedHashMap<Pair<String, SymbolKind>, Symbol>()
        fun add(symbol: Symbol) {
            result.putIfAbsent(symbol.name to symbol.kind, symbol)
        }
        scope.values.lookupLocalAll().forEach(::add)
        scope.types.lookupLocalAll().forEach(::add)
        scope.enumCases.values.flatten().forEach(::add)
        scope.effectOperations.values.flatten().forEach(::add)
        scope.imports.allValues().forEach(::add)
        scope.imports.allTypes().forEach(::add)
        return result.values.toList()
    }

    private fun completionKind(kind: SymbolKind): IdeSymbolKind = when (kind) {
        SymbolKind.TYPE -> IdeSymbolKind.TYPE
        SymbolKind.CONSTRUCTOR -> IdeSymbolKind.CONSTRUCTOR
        SymbolKind.EFFECT -> IdeSymbolKind.EFFECT
        SymbolKind.OPERATION -> IdeSymbolKind.OPERATION
        SymbolKind.TRAIT -> IdeSymbolKind.TRAIT
        SymbolKind.CLASS -> IdeSymbolKind.CLASS
        SymbolKind.OBJECT -> IdeSymbolKind.OBJECT
        SymbolKind.ENUM -> IdeSymbolKind.ENUM
        SymbolKind.VALUE -> IdeSymbolKind.VALUE
        SymbolKind.FUNCTION -> IdeSymbolKind.FUNCTION
        SymbolKind.PARAMETER -> IdeSymbolKind.PARAMETER
        SymbolKind.LOCAL -> IdeSymbolKind.LOCAL
        SymbolKind.FIELD -> IdeSymbolKind.FIELD
        SymbolKind.EXPOSE -> IdeSymbolKind.EXPOSE
        SymbolKind.EXTERNAL -> IdeSymbolKind.EXTERNAL
    }

    fun documentSymbols(source: SourceFile): List<IdeSymbol> {
        val module = Syntax.parse(source).module
        val symbols = arrayListOf<IdeSymbol>()
        module.namespace?.let { symbols.add(IdeSymbol(it.name.text, IdeSymbolKind.NAMESPACE, it.span)) }
        module.declarations.forEach { symbols.add(declarationSymbol(it)) }
        return symbols
    }

    fun documentCompletions(source: SourceFile): List<IdeCompletion> {
        val completions = arrayListOf<IdeCompletion>()
        fun add(symbol: IdeSymbol) {
            completions.add(IdeCompletion(symbol.name, symbol.kind))
            symbol.children.forEach(::add)
        }
        documentSymbols(source).forEach(::add)
        return completions
    }

    private data class LocalSymbol(val name: String, val kind: IdeSymbolKind, val span: Span)

    fun localCompletions(source: SourceFile, offset: Int): List<IdeCompletion> =
        localSymbols(source, offset, includeCurrent = false).map { IdeCompletion(it.name, it.kind) }

    fun localDefinitions(source: SourceFile, offset: Int): List<IdeDefinition> =
        localSymbols(source, offset, includeCurrent = true).map {
            IdeDefinition(it.name, it.kind, source.path, it.span)
        }

    private fun localSymbols(source: SourceFile, offset: Int, includeCurrent: Boolean): List<LocalSymbol> {
        val module = Syntax.parse(source).module
        val limit = offset.coerceIn(0, source.text.length)
        val symbols = LinkedHashMap<Pair<String, IdeSymbolKind>, LocalSymbol>()
        fun add(name: String, kind: IdeSymbolKind, span: Span) {
            if (name.isNotEmpty()) symbols.putIfAbsent(name to kind, LocalSymbol(name, kind, span))
        }
        fun addPattern(pattern: Pattern) {
            when (pattern) {
                is VariablePattern    -> add(pattern.name, IdeSymbolKind.LOCAL, pattern.span)
                is ConstructorPattern -> pattern.arguments.forEach(::addPattern)
                is TuplePattern       -> pattern.elements.forEach(::addPattern)
                is OrPattern          -> pattern.alternatives.firstOrNull()?.let(::addPattern)
                is LiteralPattern,
                is WildcardPattern    -> Unit
            }
        }
        fun contains(span: Span): Boolean = limit in span.start..span.end

        lateinit var visitDeclaration: (Decl) -> Unit
        lateinit var visitExpression: (Expr) -> Unit

        visitDeclaration = { declaration ->
            if (contains(declaration.span)) {
                when (declaration) {
                    is FunctionDecl -> {
                        declaration.typeParams.forEach { add(it.name, IdeSymbolKind.TYPE, it.span) }
                        if (declaration.receiverType != null) {
                            add("self", IdeSymbolKind.PARAMETER, declaration.span)
                        }
                        declaration.params.forEach { add(it.name, IdeSymbolKind.PARAMETER, it.span) }
                        declaration.body?.let { visitExpression(it) }
                    }
                    is LetDecl -> {
                        declaration.pattern?.let(::addPattern)
                        declaration.initializer?.let { visitExpression(it) }
                        declaration.byHandler?.initial?.let { visitExpression(it) }
                    }
                    is EffectDecl -> {
                        declaration.typeParams.forEach { add(it.name, IdeSymbolKind.TYPE, it.span) }
                        declaration.operations.forEach { operation ->
                            if (contains(operation.span)) operation.params.forEach { add(it.name, IdeSymbolKind.PARAMETER, it.span) }
                        }
                    }
                    is TraitDecl -> {
                        declaration.typeParams.forEach { add(it.name, IdeSymbolKind.TYPE, it.span) }
                        declaration.members.forEach { visitDeclaration(it) }
                    }
                    is ClassDecl -> {
                        declaration.typeParams.forEach { add(it.name, IdeSymbolKind.TYPE, it.span) }
                        declaration.params.forEach { add(it.name, IdeSymbolKind.PARAMETER, it.span) }
                        declaration.members.forEach { visitDeclaration(it) }
                    }
                    is ObjectDecl -> declaration.members.forEach { visitDeclaration(it) }
                    is ExposeDecl -> {
                        declaration.typeParams.forEach { add(it.name, IdeSymbolKind.TYPE, it.span) }
                        declaration.params.forEach { add(it.name, IdeSymbolKind.PARAMETER, it.span) }
                        declaration.members.forEach { visitDeclaration(it) }
                    }
                    is EnumDecl -> {
                        declaration.typeParams.forEach { add(it.name, IdeSymbolKind.TYPE, it.span) }
                        declaration.members.forEach { visitDeclaration(it) }
                    }
                }
            }
        }

        visitExpression = { expression ->
            if (contains(expression.span)) {
                when (expression) {
                    is BlockExpr -> expression.statements.forEach { statement ->
                        if (statement.span.end <= limit || (includeCurrent && contains(statement.span))) {
                            when (val declaration = (statement as? DeclStatement)?.declaration) {
                                is LetDecl -> {
                                    if (declaration.pattern != null) {
                                        addPattern(declaration.pattern)
                                    } else {
                                        add(declaration.name, IdeSymbolKind.VALUE, declaration.span)
                                    }
                                }
                                is FunctionDecl -> add(declaration.name, IdeSymbolKind.FUNCTION, declaration.span)
                                else -> Unit
                            }
                        }
                        if (!contains(statement.span)) return@forEach
                        when (statement) {
                            is ExprStatement -> visitExpression(statement.expression)
                            is DeclStatement -> {
                                val declaration = statement.declaration
                                when (declaration) {
                                    is LetDecl -> {
                                        declaration.initializer?.let { visitExpression(it) }
                                        declaration.byHandler?.initial?.let { visitExpression(it) }
                                    }
                                    else -> visitDeclaration(declaration)
                                }
                            }
                        }
                    }
                    is LambdaExpr -> {
                        if (expression.implicitParams) {
                            add("it", IdeSymbolKind.PARAMETER, expression.span)
                        }
                        expression.params.forEach { add(it.name, IdeSymbolKind.PARAMETER, it.span) }
                        visitExpression(expression.body)
                    }
                    is CatchExpr -> {
                        if (contains(expression.action.span)) visitExpression(expression.action)
                        if (contains(expression.handler.span)) {
                            add(expression.binding, IdeSymbolKind.LOCAL, expression.span)
                            visitExpression(expression.handler)
                        }
                    }
                    is IfExpr -> {
                        if (contains(expression.condition.span)) visitExpression(expression.condition)
                        if (contains(expression.thenBranch.span)) visitExpression(expression.thenBranch)
                        expression.elseBranch?.let { if (contains(it.span)) visitExpression(it) }
                    }
                    is MatchExpr -> {
                        if (contains(expression.scrutinee.span)) visitExpression(expression.scrutinee)
                        expression.branches.forEach { branch ->
                            if (!contains(branch.span)) return@forEach
                            branch.pattern?.let(::addPattern)
                            branch.guard?.let { if (contains(it.span)) visitExpression(it) }
                            if (contains(branch.body.span)) visitExpression(branch.body)
                        }
                    }
                    is CallExpr -> {
                        if (contains(expression.callee.span)) visitExpression(expression.callee)
                        expression.arguments.forEach { if (contains(it.value.span)) visitExpression(it.value) }
                    }
                    is BinaryExpr -> {
                        if (contains(expression.left.span)) visitExpression(expression.left)
                        if (contains(expression.right.span)) visitExpression(expression.right)
                    }
                    is InfixExpr -> {
                        if (contains(expression.left.span)) visitExpression(expression.left)
                        if (contains(expression.right.span)) visitExpression(expression.right)
                    }
                    is UnaryExpr -> if (contains(expression.operand.span)) visitExpression(expression.operand)
                    is AssignExpr -> {
                        if (contains(expression.target.span)) visitExpression(expression.target)
                        if (contains(expression.value.span)) visitExpression(expression.value)
                    }
                    is FieldAccessExpr -> if (contains(expression.receiver.span)) visitExpression(expression.receiver)
                    is TupleExpr -> expression.elements.forEach { if (contains(it.span)) visitExpression(it) }
                    is TupleIndexExpr -> if (contains(expression.receiver.span)) visitExpression(expression.receiver)
                    is HandleExpr -> {
                        if (contains(expression.action.span)) visitExpression(expression.action)
                        expression.clauses.forEach { clause -> if (contains(clause.span)) visitExpression(clause.body) }
                    }
                    is ThrowExpr -> if (contains(expression.value.span)) visitExpression(expression.value)
                    else -> Unit
                }
            }
        }

        module.declarations.forEach { visitDeclaration(it) }
        return symbols.values.toList()
    }

    private fun declarationSymbol(declaration: Decl): IdeSymbol = when (declaration) {
        is FunctionDecl -> IdeSymbol(declaration.name, IdeSymbolKind.FUNCTION, declaration.span)
        is LetDecl -> IdeSymbol(declaration.name.ifEmpty { "let" }, IdeSymbolKind.VALUE, declaration.span)
        is EffectDecl -> IdeSymbol(
            declaration.name,
            IdeSymbolKind.EFFECT,
            declaration.span,
            declaration.operations.map(::operationSymbol),
        )
        is TraitDecl -> IdeSymbol(
            declaration.name,
            IdeSymbolKind.TRAIT,
            declaration.span,
            declaration.members.map(::declarationSymbol),
        )
        is ClassDecl -> IdeSymbol(
            declaration.name,
            IdeSymbolKind.CLASS,
            declaration.span,
            declaration.members.map(::declarationSymbol),
        )
        is ObjectDecl -> IdeSymbol(
            declaration.name,
            IdeSymbolKind.OBJECT,
            declaration.span,
            declaration.members.map(::declarationSymbol),
        )
        is ExposeDecl -> IdeSymbol(
            declaration.name,
            IdeSymbolKind.EXPOSE,
            declaration.span,
            declaration.members.map(::declarationSymbol),
        )
        is EnumDecl -> IdeSymbol(
            declaration.name,
            IdeSymbolKind.ENUM,
            declaration.span,
            declaration.cases.map(::caseSymbol) + declaration.members.map(::declarationSymbol),
        )
    }

    private fun operationSymbol(operation: OperationDecl): IdeSymbol =
        IdeSymbol(operation.name, IdeSymbolKind.OPERATION, operation.span)

    private fun caseSymbol(case: CaseDecl): IdeSymbol =
        IdeSymbol(case.name, IdeSymbolKind.ENUM_CASE, case.span)
}
