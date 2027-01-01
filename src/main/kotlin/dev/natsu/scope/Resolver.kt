package dev.natsu.scope

import dev.natsu.builtin.Builtins
import dev.natsu.compiler.PrimitiveTypes
import dev.natsu.diagnostic.DiagnosticEdit
import dev.natsu.diagnostic.DiagnosticFix
import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.diagnostic.Suggestions
import dev.natsu.source.ModuleSourceMap
import dev.natsu.source.SourceFile
import dev.natsu.syntax.AssignExpr
import dev.natsu.syntax.BinaryExpr
import dev.natsu.syntax.BlockExpr
import dev.natsu.syntax.BoolLiteralExpr
import dev.natsu.syntax.ByNeedTypeAST
import dev.natsu.syntax.CallExpr
import dev.natsu.syntax.CatchExpr
import dev.natsu.syntax.CharLiteralExpr
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.ConstructorPattern
import dev.natsu.syntax.Decl
import dev.natsu.syntax.DeclStatement
import dev.natsu.syntax.EffectAnnotation
import dev.natsu.syntax.EffectDecl
import dev.natsu.syntax.EnumDecl
import dev.natsu.syntax.Expr
import dev.natsu.syntax.ExprStatement
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.FieldAccessExpr
import dev.natsu.syntax.qualifiedPath
import dev.natsu.syntax.FloatLiteralExpr
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.FunctionTypeAST
import dev.natsu.syntax.HandleExpr
import dev.natsu.syntax.IfExpr
import dev.natsu.syntax.InfixExpr
import dev.natsu.syntax.IntLiteralExpr
import dev.natsu.syntax.KEYWORDS
import dev.natsu.syntax.LambdaExpr
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.LiteralPattern
import dev.natsu.syntax.MatchExpr
import dev.natsu.syntax.ModuleAST
import dev.natsu.syntax.NamedTypeAST
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.ParentRef
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.QualifiedName
import dev.natsu.syntax.Span
import dev.natsu.syntax.StringInterpolationPart
import dev.natsu.syntax.StringLiteralExpr
import dev.natsu.syntax.SuperExpr
import dev.natsu.syntax.Syntax
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.ThrowExpr
import dev.natsu.syntax.TupleExpr
import dev.natsu.syntax.TupleIndexExpr
import dev.natsu.syntax.TuplePattern
import dev.natsu.syntax.TupleTypeAST
import dev.natsu.syntax.TypeAST
import dev.natsu.syntax.TypeLambdaAST
import dev.natsu.syntax.TypeParam
import dev.natsu.syntax.UnaryExpr
import dev.natsu.syntax.UnitLiteralExpr
import dev.natsu.syntax.UnitTypeAST
import dev.natsu.syntax.UsingDecl
import dev.natsu.syntax.VariableExpr
import dev.natsu.syntax.VariablePattern
import dev.natsu.syntax.Visibility
import dev.natsu.syntax.WildcardPattern
import dev.natsu.syntax.WildcardTypeAST

class Resolver(private val source: SourceFile,
               private val diagnostics: DiagnosticPool,
               private val modules: ModuleTable,
               private val sourceMap: ModuleSourceMap? = null,
               private val catalog: ModuleCatalog = ModuleCatalog.EMPTY,
               private val preludeNamespaces: Set<String> = emptySet()) {
    private val file = source.path
    private val values = Scope(null)
    private val types = Scope(null)
    private val imports = ImportScope()
    private val qualifiedAccesses = linkedMapOf<FieldAccessExpr, QualifiedValue>()
    private val qualifiedConstructors = linkedMapOf<ConstructorPattern, QualifiedValue>()
    private val references = linkedSetOf<Reference>()
    private val enumCases = linkedMapOf<String, List<Symbol>>()
    private val effectOperations = linkedMapOf<String, List<Symbol>>()
    private val memberScopes = linkedMapOf<String, Scope>()
    private val declaredMembers = linkedMapOf<String, MutableMap<String, Symbol>>()
    private val supertypes = linkedMapOf<String, Set<String>>()
    private val topLevelOrder = linkedMapOf<String, Int>()

    private var namespace = ""
    private var moduleId = file
    private var access = AccessContext("", file, file)
    private var topLevelIndex = -1
    private var currentTypeParams: Map<String, Symbol> = emptyMap()
    private lateinit var currentModule: ModuleAST
    private val parsedOrigins = HashMap<String, ModuleAST>()
    private val importExports: List<ModuleExport> by lazy {
        val result = linkedSetOf<ModuleExport>()
        modules.all().forEach { module ->
            exportSymbols(module).forEach { symbol ->
                result.add(ModuleExport(module.namespace, symbol.name, symbol.kind))
            }
        }
        catalog.namespaces().forEach { namespace ->
            result.addAll(catalog.exports(namespace))
        }
        result.toList()
    }

    private companion object {
        const val RESUME = "resume"

        val BUILTIN_VALUES = Builtins.names
        val BUILTIN_TYPES = setOf("Bool", "String", "Char", "Unit", "Nothing")
        val PRELUDE_TYPES = setOf("List")
        val BUILTIN_EFFECTS = setOf("io", "exn")

        val VALUE_KINDS = setOf(SymbolKind.CONSTRUCTOR, SymbolKind.OBJECT, SymbolKind.EXPOSE)
    }

    fun resolve(module: ModuleAST): ModuleScope {
        currentModule = module
        namespace = module.namespace?.name?.text ?: ""
        moduleId = file
        access = AccessContext(namespace, moduleId, file)

        collectImports(module.usings)
        collectPreludeImports()
        module.declarations.forEachIndexed { index, decl -> declare(decl, index) }
        collectSupertypes(module.declarations)
        buildMemberScopes(module.declarations)
        module.declarations.forEach { resolveDeclaration(it) }

        return ModuleScope(namespace, moduleId, file, module, values, types, enumCases, effectOperations, imports,
                           qualifiedAccesses, qualifiedConstructors, declaredMembers.mapValues { it.value.toMap() },
                           references.toList(), sourceMap)
    }

    private fun collectImports(usings: List<UsingDecl>) {
        usings.forEach { using ->
            when {
                using.wildcard           -> importWildcard(using)
                using.names.isNotEmpty() -> using.names.forEach { importName(using.path.text, it, using.span) }
                else                     -> {
                    val modulePath = using.path.parts.dropLast(1).joinToString(".")
                    val name = using.path.parts.last()
                    importName(modulePath, name, using.span)
                }
            }
        }
    }

    private fun importWildcard(using: UsingDecl) {
        val module = modules.find(using.path.text)
        if (module == null) {
            imports.acceptsUnknownValues = true
            imports.acceptsUnknownTypes = true
            return
        }
        exportSymbols(module).forEach { imports.add(it) }
    }

    private fun importName(modulePath: String, name: String, span: Span) {
        val module = modules.find(modulePath)
        if (module == null) {
            imports.addExternal(name, span)
            return
        }
        val type = module.types.lookupLocal(name)
        val symbols = arrayListOf<Symbol>()
        module.values.lookupLocal(name)?.let { symbols.add(it) }
        type?.let { symbols.add(it) }
        if (type?.kind == SymbolKind.ENUM) {
            module.enumCases[name]?.let { symbols.addAll(it) }
        }
        if (type?.kind == SymbolKind.EFFECT) {
            module.effectOperations[name]?.let { symbols.addAll(it) }
        }
        if (symbols.isEmpty()) {
            diagnostics.error("Unknown import '$name' in module '$modulePath'", span, code = "unknown-import")
            return
        }
        symbols.filter { !importable(it) }.forEach { symbol -> reportImportVisibility(symbol, span) }
        symbols.filter { importable(it) }.distinct().forEach { imports.add(it) }
    }

    private fun importable(symbol: Symbol): Boolean
        = symbol.visibility != Visibility.PRIVATE && symbol.visibility != Visibility.PACKAGE

    private fun reportImportVisibility(symbol: Symbol, span: Span) {
        when (symbol.visibility) {
            Visibility.PRIVATE -> diagnostics.error("private name '${symbol.name}' is not accessible here", span)
            Visibility.PACKAGE -> {
                val namespace = access.namespace.ifEmpty { "<default>" }
                diagnostics.error("package-visible name '${symbol.name}' is outside namespace $namespace", span)
            }
            else               -> Unit
        }
    }

    private fun exportSymbols(module: ModuleScope): List<Symbol> {
        val symbols = arrayListOf<Symbol>()
        module.values.lookupLocalAll().forEach { symbols.add(it) }
        module.types.lookupLocalAll().forEach { symbols.add(it) }
        module.enumCases.values.forEach { symbols.addAll(it) }
        module.effectOperations.values.forEach { symbols.addAll(it) }
        return symbols.distinct().filter { importable(it) }
    }

    private fun collectPreludeImports() {
        preludeNamespaces.forEach { prelude ->
            if (prelude == namespace) return@forEach
            val module = modules.find(prelude) ?: return@forEach
            module.types.lookupLocalAll().forEach { imports.add(it) }
        }
    }

    private fun declare(decl: Decl, index: Int) {
        when (decl) {
            is FunctionDecl -> defineValue(
                topLevel(decl.name, SymbolKind.FUNCTION, decl.span, decl.modifiers.visibility,
                         isExtension = decl.receiverType != null,
                         isOperator = decl.modifiers.isOperator,
                         isInfix = decl.modifiers.isInfix),
            )
            is LetDecl      -> {
                if (decl.pattern != null) {
                    declareTopLevelPattern(decl.pattern, index, decl.modifiers.visibility)
                } else {
                    topLevelOrder[decl.name] = index
                    defineValue(topLevel(decl.name, SymbolKind.VALUE, decl.span, decl.modifiers.visibility))
                }
            }
            is EffectDecl   -> {
                defineType(topLevel(decl.name, SymbolKind.EFFECT, decl.span))
                val operations = decl.operations.map { operation ->
                    val symbol = member(operation.name, SymbolKind.OPERATION, operation.span, Visibility.PUBLIC, decl.name)
                    defineValue(symbol)
                    symbol
                }
                effectOperations[decl.name] = operations
            }
            is TraitDecl    -> defineType(topLevel(decl.name, SymbolKind.TRAIT, decl.span, decl.modifiers.visibility))
            is ClassDecl    -> {
                defineType(topLevel(decl.name, SymbolKind.CLASS, decl.span, decl.modifiers.visibility))
                if (!PrimitiveTypes.isPrimitive(decl.name)) {
                    defineValue(topLevel(decl.name, SymbolKind.CONSTRUCTOR, decl.span, decl.constructorVisibility))
                }
            }
            is ObjectDecl   -> {
                defineValue(topLevel(decl.name, SymbolKind.OBJECT, decl.span, decl.modifiers.visibility))
                if (decl.modifiers.isInline) {
                    defineType(topLevel(decl.name, SymbolKind.TYPE, decl.span, decl.modifiers.visibility))
                }
            }
            is EnumDecl     -> {
                defineType(topLevel(decl.name, SymbolKind.ENUM, decl.span, decl.modifiers.visibility))
                val cases = decl.cases.map { case ->
                    if (case.name == decl.name) {
                        diagnostics.error("Constructor '${case.name}' cannot share the enum name", case.span)
                    }
                    val symbol = topLevel(case.name, SymbolKind.CONSTRUCTOR, case.span, Visibility.PUBLIC, decl.name)
                    defineValue(symbol)
                    symbol
                }
                enumCases[decl.name] = cases
            }
            is ExposeDecl   -> defineValue(topLevel(decl.name, SymbolKind.EXPOSE, decl.span, decl.modifiers.visibility))
        }
    }

    private fun declareTopLevelPattern(pattern: Pattern, index: Int, visibility: Visibility) {
        when (pattern) {
            is VariablePattern    -> {
                topLevelOrder[pattern.name] = index
                defineValue(topLevel(pattern.name, SymbolKind.VALUE, pattern.span, visibility))
            }
            is ConstructorPattern -> pattern.arguments.forEach { declareTopLevelPattern(it, index, visibility) }
            is TuplePattern       -> pattern.elements.forEach { declareTopLevelPattern(it, index, visibility) }
            is OrPattern          -> declareTopLevelPattern(pattern.alternatives.first(), index, visibility)
            else                  -> Unit
        }
    }

    private fun topLevel(name: String,
                         kind: SymbolKind,
                         span: Span,
                         visibility: Visibility = Visibility.PUBLIC,
                         owner: String? = null,
                         isExtension: Boolean = false,
                         isOperator: Boolean = false,
                         isInfix: Boolean = false): Symbol {
        if (visibility == Visibility.PROTECTED) {
            diagnostics.error("Top-level declarations cannot be protected", span)
        }
        return Symbol(name, kind, span, visibility, namespace, moduleId, file, owner, isTopLevel = true,
                      isExtension = isExtension, isOperator = isOperator, isInfix = isInfix)
    }

    private fun member(name: String,
                       kind: SymbolKind,
                       span: Span,
                       visibility: Visibility,
                       owner: String,
                       isOperator: Boolean = false,
                       isInfix: Boolean = false): Symbol =
        Symbol(name, kind, span, visibility, namespace, moduleId, file, owner, isTopLevel = false,
               isOperator = isOperator, isInfix = isInfix)

    private fun defineValue(symbol: Symbol) {
        val existing = values.lookupLocal(symbol.name)
        if (existing != null) {
            if (isCompanion(existing.kind, symbol.kind))
                return
            diagnostics.error("Duplicate declaration of '${symbol.name}'", symbol.span)
            return
        }
        values.define(symbol)
    }

    private fun isCompanion(first: SymbolKind, second: SymbolKind): Boolean =
        (first == SymbolKind.CONSTRUCTOR && second == SymbolKind.OBJECT) ||
            (first == SymbolKind.OBJECT && second == SymbolKind.CONSTRUCTOR)

    private fun defineType(symbol: Symbol) {
        if (!types.define(symbol)) {
            diagnostics.error("Duplicate declaration of '${symbol.name}'", symbol.span)
        }
    }

    private fun collectSupertypes(declarations: List<Decl>) {
        val spans = linkedMapOf<String, Span>()
        declarations.forEach { decl ->
            when (decl) {
                is ClassDecl  -> {
                    supertypes[decl.name] = decl.parents.map { it.name.text }.toSet()
                    spans[decl.name] = decl.span
                }
                is ObjectDecl -> {
                    supertypes[decl.name] = decl.parents.map { it.name.text }.toSet()
                    spans[decl.name] = decl.span
                }
                is EnumDecl   -> {
                    supertypes[decl.name] = decl.parents.map { it.name.text }.toSet()
                    spans[decl.name] = decl.span
                }
                is TraitDecl  -> {
                    supertypes[decl.name] = decl.parents.map { it.name.text }.toSet()
                    spans[decl.name] = decl.span
                }
                else          -> Unit
            }
        }
        detectInheritanceCycles(spans)
        supertypes.keys.forEach { supertypes[it] = supertypesOf(it, hashSetOf()) }
    }

    private fun detectInheritanceCycles(spans: Map<String, Span>) {
        val done = hashSetOf<String>()
        val stack = linkedSetOf<String>()

        fun visit(name: String) {
            if (name in done)
                return
            if (!stack.add(name)) {
                diagnostics.error("Cyclic inheritance involving '$name'", spans[name] ?: Span.NONE)
                return
            }
            supertypes[name].orEmpty().forEach { parent ->
                if (supertypes.containsKey(parent)) {
                    visit(parent)
                }
            }
            stack.remove(name)
            done.add(name)
        }

        spans.keys.forEach { visit(it) }
    }

    private fun supertypesOf(name: String, visiting: MutableSet<String> = hashSetOf()): Set<String> {
        if (!visiting.add(name))
            return emptySet()
        val direct = supertypes[name] ?: emptySet()
        val result = linkedSetOf<String>()
        direct.forEach { parent ->
            result.add(parent)
            result.addAll(supertypesOf(parent, visiting))
        }
        return result
    }

    private fun buildMemberScopes(declarations: List<Decl>) {
        declarations.forEach { decl ->
            when (decl) {
                is ClassDecl  -> buildClassMembers(decl)
                is ObjectDecl -> buildObjectMembers(decl)
                is TraitDecl  -> buildTraitMembers(decl)
                is EnumDecl   -> buildEnumMembers(decl)
                else          -> Unit
            }
        }
    }

    private fun buildClassMembers(decl: ClassDecl) {
        val scope = Scope(values)
        val members = linkedMapOf<String, Symbol>()
        decl.params.filter { it.isField }.forEach { param ->
            addMember(scope, members, member(param.name, SymbolKind.FIELD, param.span, param.visibility, decl.name))
        }
        decl.members.forEach { addMemberDeclaration(scope, members, it, decl.name) }
        memberScopes["class:${decl.name}"] = scope
        declaredMembers["class:${decl.name}"] = members
    }

    private fun buildObjectMembers(decl: ObjectDecl) {
        val scope = Scope(values)
        val members = linkedMapOf<String, Symbol>()
        decl.members.forEach { addMemberDeclaration(scope, members, it, decl.name) }
        memberScopes["object:${decl.name}"] = scope
        declaredMembers["object:${decl.name}"] = members
    }

    private fun buildTraitMembers(decl: TraitDecl) {
        val scope = Scope(values)
        val members = linkedMapOf<String, Symbol>()
        decl.members.forEach { addMemberDeclaration(scope, members, it, decl.name) }
        memberScopes["trait:${decl.name}"] = scope
        declaredMembers["trait:${decl.name}"] = members
    }

    private fun buildEnumMembers(decl: EnumDecl) {
        val scope = Scope(values)
        val members = linkedMapOf<String, Symbol>()
        decl.members.forEach { addMemberDeclaration(scope, members, it, decl.name) }
        memberScopes["enum:${decl.name}"] = scope
        declaredMembers["enum:${decl.name}"] = members
    }

    private fun addMemberDeclaration(scope: Scope,
                                     members: MutableMap<String, Symbol>,
                                     decl: Decl,
                                     owner: String) {
        when (decl) {
            is FunctionDecl -> addMember(
                scope, members,
                member(decl.name, SymbolKind.FUNCTION, decl.span, decl.modifiers.visibility, owner,
                       isOperator = decl.modifiers.isOperator,
                       isInfix = decl.modifiers.isInfix),
            )
            is LetDecl      -> {
                if (decl.pattern == null) {
                    addMember(
                        scope, members,
                        member(decl.name, SymbolKind.VALUE, decl.span, decl.modifiers.visibility, owner),
                    )
                }
            }
            else            -> Unit
        }
    }

    private fun addMember(scope: Scope, members: MutableMap<String, Symbol>, symbol: Symbol) {
        if (!scope.define(symbol)) {
            diagnostics.error("Duplicate declaration of '${symbol.name}'", symbol.span)
        } else {
            members[symbol.name] = symbol
        }
    }

    private fun resolveDeclaration(decl: Decl) {
        when (decl) {
            is FunctionDecl -> resolveFunction(decl, values, emptyMap(), allowVararg = true)
            is LetDecl      -> resolveLet(decl, values, emptyMap())
            is EffectDecl   -> resolveEffect(decl)
            is TraitDecl    -> resolveTrait(decl)
            is ClassDecl    -> resolveClass(decl)
            is ObjectDecl   -> resolveObject(decl)
            is EnumDecl     -> resolveEnum(decl)
            is ExposeDecl   -> resolveExpose(decl)
        }
    }

    private fun typeParamSymbol(parameter: TypeParam): Symbol =
        Symbol(parameter.name, SymbolKind.TYPE, parameter.span, namespace = namespace, module = moduleId, file = file)

    private fun typeParamSymbols(parameters: List<TypeParam>): Map<String, Symbol> =
        parameters.associate { it.name to typeParamSymbol(it) }

    private fun resolveLet(decl: LetDecl, scope: Scope, typeParams: Map<String, Symbol>) {
        decl.type?.let { resolveType(it, typeParams) }
        val previousIndex = topLevelIndex
        if (decl.isTopLevel) {
            topLevelIndex = topLevelOrderOf(decl)
        }
        decl.initializer?.let { resolveExpr(it, scope) }
        decl.byHandler?.let { resolveExpr(it.initial, scope) }
        topLevelIndex = previousIndex
        decl.pattern?.let { checkConstructors(it, scope) }
    }

    private fun topLevelOrderOf(decl: LetDecl): Int {
        decl.pattern?.let { return topLevelOrderOf(it) }
        return topLevelOrder[decl.name] ?: -1
    }

    private fun topLevelOrderOf(pattern: Pattern): Int {
        return when (pattern) {
            is VariablePattern    -> topLevelOrder[pattern.name] ?: -1
            is ConstructorPattern -> pattern.arguments.minOfOrNull { topLevelOrderOf(it) } ?: -1
            is TuplePattern       -> pattern.elements.minOfOrNull { topLevelOrderOf(it) } ?: -1
            is OrPattern          -> topLevelOrderOf(pattern.alternatives.first())
            else                  -> -1
        }
    }

    private fun resolveFunction(decl: FunctionDecl,
                                enclosing: Scope,
                                extraTypes: Map<String, Symbol>,
                                allowVararg: Boolean = false) {
        validateVararg(decl, allowVararg)
        val typeParams = extraTypes + typeParamSymbols(decl.typeParams)
        val previousTypes = currentTypeParams
        currentTypeParams = typeParams
        decl.receiverType?.let { resolveType(it, typeParams) }
        decl.params.forEach { resolveType(it.type, typeParams) }
        decl.returnType?.let { resolveType(it, typeParams) }
        decl.effect?.let { resolveEffectAnnotation(it, typeParams) }

        val scope = Scope(enclosing)
        if (decl.receiverType != null) {
            scope.define(Symbol("self", SymbolKind.PARAMETER, decl.span))
        }
        decl.params.forEach { scope.define(Symbol(it.name, SymbolKind.PARAMETER, it.span)) }
        decl.body?.let { resolveExpr(it, scope) }
        currentTypeParams = previousTypes
    }

    private fun validateVararg(decl: FunctionDecl, allowVararg: Boolean) {
        val varargs = decl.params.filter { it.isVararg }
        if (varargs.isEmpty()) return
        if (!allowVararg || decl.receiverType != null) {
            diagnostics.error("Vararg parameters are only supported on top-level functions and non-inline type members", decl.span)
        }
        if (varargs.size > 1) {
            diagnostics.error("Only one vararg parameter is allowed", decl.span)
        }
        if (!decl.params.last().isVararg) {
            diagnostics.error("The vararg parameter must be the last parameter", decl.span)
        }
        if (decl.modifiers.isOperator || decl.modifiers.isInfix) {
            diagnostics.error("Operator and infix functions cannot have a vararg parameter", decl.span)
        }
        if (decl.params.any { it.type is dev.natsu.syntax.ByNeedTypeAST }) {
            diagnostics.error("By-name parameters cannot be combined with a vararg parameter", decl.span)
        }
    }

    private fun resolveEffect(decl: EffectDecl) {
        val typeParams = typeParamSymbols(decl.typeParams)
        decl.operations.forEach { operation ->
            if (operation.params.any { it.isVararg }) {
                diagnostics.error("Vararg parameters are not supported on effect operations", operation.span)
            }
            operation.params.forEach { resolveType(it.type, typeParams) }
            resolveType(operation.returnType, typeParams)
        }
    }

    private fun resolveTrait(decl: TraitDecl) {
        val previous = access
        access = AccessContext(namespace, moduleId, file, decl.name, supertypesOf(decl.name))
        val typeParams = typeParamSymbols(decl.typeParams)
        decl.parents.forEach { resolveParent(it, typeParams, Scope(values)) }
        val scope = memberScopes["trait:${decl.name}"] ?: Scope(values)
        decl.selfAlias?.let { alias -> scope.define(Symbol(alias, SymbolKind.PARAMETER, decl.span)) }
        decl.members.forEach { resolveMember(it, scope, typeParams) }
        access = previous
    }

    private fun resolveClass(decl: ClassDecl) {
        val previous = access
        access = AccessContext(namespace, moduleId, file, decl.name, supertypesOf(decl.name))
        val typeParams = typeParamSymbols(decl.typeParams)
        if (decl.params.any { it.isVararg }) {
            diagnostics.error("Vararg parameters are not supported on constructors", decl.span)
        }

        decl.params.forEach { resolveType(it.type, typeParams) }
        val constructorScope = Scope(values)
        decl.params.forEach { constructorScope.define(Symbol(it.name, SymbolKind.PARAMETER, it.span)) }
        decl.parents.forEach { resolveParent(it, typeParams, constructorScope) }

        val scope = memberScopes["class:${decl.name}"] ?: Scope(values)
        decl.selfAlias?.let { alias -> scope.define(Symbol(alias, SymbolKind.PARAMETER, decl.span)) }
        decl.members.forEach { resolveMember(it, scope, typeParams, allowVararg = !decl.modifiers.isInline) }
        access = previous
    }

    private fun resolveObject(decl: ObjectDecl, enclosing: Scope = values) {
        val previous = access
        val parents = if (enclosing === values) supertypesOf(decl.name) else localSupertypes(decl)
        access = AccessContext(namespace, moduleId, file, decl.name, parents)
        decl.parents.forEach { resolveParent(it, emptyMap(), enclosing) }
        val scope = if (enclosing === values) {
            memberScopes["object:${decl.name}"] ?: localObjectScope(decl, enclosing)
        } else {
            localObjectScope(decl, enclosing)
        }
        decl.selfAlias?.let { alias -> scope.define(Symbol(alias, SymbolKind.PARAMETER, decl.span)) }
        decl.members.forEach { resolveMember(it, scope, emptyMap(), allowVararg = !decl.modifiers.isInline) }
        access = previous
    }

    private fun localSupertypes(decl: ObjectDecl): Set<String> {
        val result = linkedSetOf<String>()
        decl.parents.forEach { parent ->
            val name = parent.name.text.substringAfterLast('.')
            result.add(name)
            result.addAll(supertypesOf(name))
        }
        return result
    }

    private fun localObjectScope(decl: ObjectDecl, enclosing: Scope): Scope {
        val scope = Scope(enclosing)
        val members = linkedMapOf<String, Symbol>()
        decl.members.forEach { addMemberDeclaration(scope, members, it, decl.name) }
        return scope
    }

    private fun resolveEnum(decl: EnumDecl) {
        val previous = access
        access = AccessContext(namespace, moduleId, file, decl.name, supertypesOf(decl.name))
        val typeParams = typeParamSymbols(decl.typeParams)
        decl.cases.forEach { case ->
            case.fields.forEach { resolveType(it.type, typeParams) }
        }
        decl.parents.forEach { resolveParent(it, typeParams, values) }
        val scope = memberScopes["enum:${decl.name}"] ?: Scope(values)
        decl.selfAlias?.let { alias -> scope.define(Symbol(alias, SymbolKind.PARAMETER, decl.span)) }
        decl.members.forEach { resolveMember(it, scope, typeParams) }
        access = previous
    }

    private fun resolveExpose(decl: ExposeDecl, enclosing: Scope = values) {
        val previous = access
        access = AccessContext(namespace, moduleId, file, decl.name)
        val typeParams = currentTypeParams + typeParamSymbols(decl.typeParams)
        if (decl.params.any { it.isVararg }) {
            diagnostics.error("Vararg parameters are not supported on exposes", decl.span)
        }

        decl.params.forEach { resolveType(it.type, typeParams) }
        resolveType(decl.type, typeParams)

        val scope = Scope(enclosing)
        decl.params.forEach { scope.define(Symbol(it.name, SymbolKind.PARAMETER, it.span)) }
        decl.members.forEach { member ->
            if (member is FunctionDecl) {
                scope.define(member(member.name, SymbolKind.FUNCTION, member.span, member.modifiers.visibility, decl.name,
                                   isOperator = member.modifiers.isOperator,
                                   isInfix = member.modifiers.isInfix))
            } else if (member is LetDecl && member.pattern == null) {
                scope.define(member(member.name, SymbolKind.VALUE, member.span, member.modifiers.visibility, decl.name))
            }
        }
        decl.members.forEach { resolveMember(it, scope, typeParams, allowVararg = false) }
        access = previous
    }

    private fun resolveParent(parent: ParentRef, typeParams: Map<String, Symbol>, scope: Scope) {
        checkNamedType(parent.name, parent.name.span, typeParams)
        parent.typeArguments.forEach { resolveType(it, typeParams) }
        parent.arguments.forEach { resolveExpr(it.value, scope) }
    }

    private fun resolveMember(decl: Decl,
                              scope: Scope,
                              typeParams: Map<String, Symbol>,
                              allowVararg: Boolean = true) {
        when (decl) {
            is FunctionDecl -> resolveFunction(decl, scope, typeParams, allowVararg)
            is LetDecl      -> resolveLet(decl, scope, typeParams)
            else            -> Unit
        }
    }

    private fun resolveExpr(expression: Expr, scope: Scope) {
        when (expression) {
            is IntLiteralExpr, is FloatLiteralExpr, is BoolLiteralExpr,
            is CharLiteralExpr, is UnitLiteralExpr -> Unit
            is VariableExpr     -> checkValue(expression.name, expression.span, scope)
            is StringLiteralExpr -> expression.parts.forEach { part ->
                if (part is StringInterpolationPart) {
                    resolveExpr(part.expression, scope)
                }
            }
            is FieldAccessExpr  -> resolveFieldAccess(expression, scope)
            is CallExpr         -> {
                resolveExpr(expression.callee, scope)
                expression.arguments.forEach { resolveExpr(it.value, scope) }
            }
            is UnaryExpr        -> resolveExpr(expression.operand, scope)
            is BinaryExpr       -> {
                resolveExpr(expression.left, scope)
                resolveExpr(expression.right, scope)
            }
            is InfixExpr        -> {
                resolveExpr(expression.left, scope)
                resolveExpr(expression.right, scope)
            }
            is AssignExpr       -> {
                resolveExpr(expression.target, scope)
                resolveExpr(expression.value, scope)
            }
            is BlockExpr        -> resolveBlock(expression, scope)
            is IfExpr           -> {
                resolveExpr(expression.condition, scope)
                resolveExpr(expression.thenBranch, scope)
                expression.elseBranch?.let { resolveExpr(it, scope) }
            }
            is LambdaExpr       -> {
                val inner = Scope(scope)
                if (expression.implicitParams) {
                    inner.define(Symbol("it", SymbolKind.PARAMETER, expression.span))
                }
                expression.params.forEach { inner.define(Symbol(it.name, SymbolKind.PARAMETER, it.span)) }
                resolveExpr(expression.body, inner)
            }
            is HandleExpr       -> {
                resolveExpr(expression.action, scope)
                expression.clauses.forEach { clause ->
                    val inner = Scope(scope)
                    clause.params.forEach { inner.define(Symbol(it, SymbolKind.PARAMETER, clause.span)) }
                    inner.define(Symbol(RESUME, SymbolKind.LOCAL, clause.span))
                    resolveExpr(clause.body, inner)
                }
            }
            is ThrowExpr        -> resolveExpr(expression.value, scope)
            is CatchExpr        -> {
                resolveExpr(expression.action, scope)
                val inner = Scope(scope)
                if (expression.binding != "_") {
                    inner.define(Symbol(expression.binding, SymbolKind.PARAMETER, expression.span))
                }
                resolveExpr(expression.handler, inner)
            }
            is MatchExpr        -> {
                resolveExpr(expression.scrutinee, scope)
                expression.branches.forEach { branch ->
                    val inner = Scope(scope)
                    branch.pattern?.let { declarePattern(it, inner) }
                    branch.pattern?.let { checkConstructors(it, inner) }
                    branch.guard?.let { resolveExpr(it, inner) }
                    resolveExpr(branch.body, inner)
                }
            }
            is TupleExpr        -> expression.elements.forEach { resolveExpr(it, scope) }
            is TupleIndexExpr   -> resolveExpr(expression.receiver, scope)
            is SuperExpr        -> expression.traitName?.let { checkType(it, expression.span) }
        }
    }

    private fun resolveFieldAccess(expression: FieldAccessExpr, scope: Scope) {
        val receiver = expression.receiver
        moduleQualifiedAccess(receiver, expression.name, expression.span)?.let { qualified ->
            qualifiedAccesses[expression] = qualified
            return
        }
        if (receiver is SuperExpr) {
            receiver.traitName?.let { checkType(it, receiver.span) }
            val member = findSuperMember(receiver.traitName, expression.name)
            if (member == null) {
                val fixes = Suggestions.nearest(expression.name, superMemberNames(receiver.traitName)).map { candidate ->
                    DiagnosticFix(
                        "Replace '${expression.name}' with '$candidate'",
                        listOf(DiagnosticEdit(memberSpan(expression), candidate)),
                    )
                }
                diagnostics.error(
                    "Unknown member '${expression.name}' in supertype",
                    memberSpan(expression),
                    code = "unknown-member",
                    fixes = fixes,
                )
            } else {
                checkAccess(member, expression.span)
                references.add(Reference(file, memberSpan(expression), member))
            }
            return
        }
        if (receiver is VariableExpr) {
            val symbol = checkValue(receiver.name, receiver.span, scope)
            if (symbol != null && symbol.kind in VALUE_KINDS) {
                findStaticMember(symbol.name, expression.name)?.let { member ->
                    checkAccess(member, expression.span)
                    references.add(Reference(file, memberSpan(expression), member))
                }
            }
            return
        }
        resolveExpr(receiver, scope)
    }

    private fun memberSpan(expression: FieldAccessExpr): Span {
        val start = expression.span.start.coerceAtLeast(0)
        val end = expression.span.end.coerceAtMost(source.text.length)
        val text = source.text.substring(start, end)
        val index = text.lastIndexOf(expression.name)
        if (index < 0) return expression.span
        val memberStart = start + index
        return Span(memberStart, memberStart + expression.name.length)
    }

    private fun moduleQualifiedAccess(receiver: Expr, name: String, span: Span): QualifiedValue? {
        val path = qualifiedPath(receiver) ?: return null
        if (path.isEmpty())
            return null
        val namespace = path.joinToString(".")
        val module = modules.find(namespace) ?: return null
        val type = module.types.lookupLocal(name)
        val symbols = arrayListOf<Symbol>()
        val value = module.values.lookupLocal(name)
        value?.let { symbols.add(it) }
        if (value?.isExtension == true) {
            val memberSpan = Span(
                (span.end - name.length).coerceAtLeast(span.start),
                span.end.coerceAtMost(source.text.length),
            )
            diagnostics.error("Extension function '$name' must be called with a receiver", memberSpan)
            return QualifiedValue(namespace, name)
        }
        type?.let { symbols.add(it) }
        if (type?.kind == SymbolKind.ENUM) {
            module.enumCases[name]?.let { symbols.addAll(it) }
        }
        if (type?.kind == SymbolKind.EFFECT) {
            module.effectOperations[name]?.let { symbols.addAll(it) }
        }
        if (symbols.isEmpty()) {
            val memberSpan = Span(
                (span.end - name.length).coerceAtLeast(span.start),
                span.end.coerceAtMost(source.text.length),
            )
            val candidates = LinkedHashSet<String>()
            module.values.lookupLocalAll().forEach { candidates.add(it.name) }
            module.types.lookupLocalAll().forEach { candidates.add(it.name) }
            module.enumCases.values.flatten().forEach { candidates.add(it.name) }
            module.effectOperations.values.flatten().forEach { candidates.add(it.name) }
            val fixes = Suggestions.nearest(name, candidates).map { candidate ->
                DiagnosticFix(
                    "Replace '$name' with '$candidate'",
                    listOf(DiagnosticEdit(memberSpan, candidate)),
                )
            }
            diagnostics.error(
                "Unknown name '$name' in module '$namespace'",
                memberSpan,
                code = "unknown-name",
                fixes = fixes,
            )
            return QualifiedValue(namespace, name)
        }
        symbols.forEach { checkAccess(it, span) }
        return QualifiedValue(namespace, name)
    }

    private fun moduleQualifiedPattern(name: String, span: Span): QualifiedValue? {
        val separator = name.lastIndexOf('.')
        if (separator <= 0)
            return null
        val namespace = name.substring(0, separator)
        val simple = name.substring(separator + 1)
        val module = modules.find(namespace)
        if (module == null) {
            diagnostics.error("Unknown module '$namespace'", span)
            return QualifiedValue(namespace, simple)
        }
        val symbol = module.values.lookupLocal(simple)
        if (symbol == null) {
            diagnostics.error("Unknown constructor '$simple' in module '$namespace'", span)
            return QualifiedValue(namespace, simple)
        }
        if (symbol.kind != SymbolKind.CONSTRUCTOR) {
            diagnostics.error("'$simple' is not a constructor", span)
        }
        checkAccess(symbol, span)
        return QualifiedValue(namespace, simple)
    }

    private fun findStaticMember(owner: String, name: String): Symbol? =
        declaredMembers["object:$owner"]?.get(name)
            ?: declaredMembers["class:$owner"]?.get(name)
            ?: declaredMembers["enum:$owner"]?.get(name)
            ?: declaredMembers["expose:$owner"]?.get(name)

    private fun superMemberNames(traitName: String?): Set<String> {
        val names = LinkedHashSet<String>()
        val parents = if (traitName != null) setOf(traitName) else access.supertypes
        parents.forEach { parent ->
            names.addAll(declaredMembers["class:$parent"]?.keys.orEmpty())
            names.addAll(declaredMembers["trait:$parent"]?.keys.orEmpty())
            modules.all().forEach { module ->
                names.addAll(module.declaredMembers["class:$parent"]?.keys.orEmpty())
                names.addAll(module.declaredMembers["trait:$parent"]?.keys.orEmpty())
            }
        }
        return names
    }

    private fun findSuperMember(traitName: String?, name: String): Symbol? {
        val parents = if (traitName != null) {
            setOf(traitName)
        } else {
            access.supertypes.filter { parent ->
                declaredMembers.containsKey("class:$parent") || declaredMembers.containsKey("trait:$parent")
            }
        }
        parents.forEach { parent ->
            declaredMembers["class:$parent"]?.get(name)?.let { return it }
            declaredMembers["trait:$parent"]?.get(name)?.let { return it }
        }
        if (traitName != null) {
            dependencyMember(traitName, name)?.let { return it }
        } else {
            access.supertypes.forEach { parent ->
                dependencyMember(parent, name)?.let { return it }
            }
        }
        return null
    }

    private fun dependencyMember(owner: String, name: String): Symbol? {
        val preferred = imports.types(owner).firstOrNull()?.namespace
        if (preferred != null) {
            modules.find(preferred)?.let { module ->
                module.declaredMembers["class:$owner"]?.get(name)?.let { return it }
                module.declaredMembers["trait:$owner"]?.get(name)?.let { return it }
            }
        }
        modules.all().forEach { module ->
            module.declaredMembers["class:$owner"]?.get(name)?.let { return it }
            module.declaredMembers["trait:$owner"]?.get(name)?.let { return it }
        }
        return null
    }

    private fun checkConstructors(pattern: Pattern, scope: Scope) {
        when (pattern) {
            is ConstructorPattern -> {
                if (pattern.name.contains('.')) {
                    moduleQualifiedPattern(pattern.name, pattern.span)?.let { qualifiedConstructors[pattern] = it }
                } else {
                    checkValue(pattern.name, pattern.span, scope)
                }
                pattern.arguments.forEach { checkConstructors(it, scope) }
            }
            is TuplePattern       -> pattern.elements.forEach { checkConstructors(it, scope) }
            is OrPattern          -> pattern.alternatives.forEach { checkConstructors(it, scope) }
            is LiteralPattern     -> resolveExpr(pattern.expression, scope)
            else                  -> Unit
        }
    }

    private fun resolveBlock(block: BlockExpr, outer: Scope) {
        val scope = Scope(outer)
        block.statements.forEach { statement ->
            when (statement) {
                is ExprStatement -> resolveExpr(statement.expression, scope)
                is DeclStatement -> {
                    val decl = statement.declaration
                    checkLocalVisibility(decl)
                    when (decl) {
                        is LetDecl      -> {
                            decl.type?.let { resolveType(it, currentTypeParams) }
                            decl.initializer?.let { resolveExpr(it, scope) }
                            decl.byHandler?.let { resolveExpr(it.initial, scope) }
                            if (decl.pattern != null) {
                                declarePattern(decl.pattern, scope)
                                checkConstructors(decl.pattern, scope)
                            } else {
                                scope.define(Symbol(decl.name, SymbolKind.LOCAL, decl.span))
                            }
                        }
                        is FunctionDecl -> {
                            if (decl.modifiers.isInfix) {
                                diagnostics.error("Infix functions must be top-level or members", decl.span)
                            }
                            if (decl.modifiers.isInline) {
                                diagnostics.error("Inline functions must be top-level or members", decl.span)
                            }
                            scope.define(Symbol(decl.name, SymbolKind.FUNCTION, decl.span,
                                                isOperator = decl.modifiers.isOperator,
                                                isInfix = decl.modifiers.isInfix))
                            resolveFunction(decl, scope, currentTypeParams)
                        }
                        is ObjectDecl   -> {
                            if (decl.modifiers.isInline) {
                                diagnostics.error("Inline objects must be top-level", decl.span)
                            }
                            scope.define(Symbol(decl.name, SymbolKind.OBJECT, decl.span))
                            resolveObject(decl, scope)
                        }
                        is ExposeDecl   -> {
                            if (decl.modifiers.isInline) {
                                diagnostics.error("Inline exposes must be top-level", decl.span)
                            }
                            scope.define(Symbol(decl.name, SymbolKind.EXPOSE, decl.span))
                            resolveExpose(decl, scope)
                        }
                        else            -> resolveDeclaration(decl)
                    }
                }
            }
        }
    }

    private fun checkLocalVisibility(decl: Decl) {
        val modifiers = when (decl) {
            is FunctionDecl -> decl.modifiers
            is LetDecl      -> decl.modifiers
            is ObjectDecl   -> decl.modifiers
            is ExposeDecl   -> decl.modifiers
            else            -> return
        }
        if (modifiers.visibility != Visibility.PUBLIC) {
            diagnostics.error("Local declarations cannot have a visibility modifier", modifiers.span)
        }
    }

    private fun declarePattern(pattern: Pattern, scope: Scope) {
        when (pattern) {
            is WildcardPattern    -> Unit
            is VariablePattern    -> scope.define(Symbol(pattern.name, SymbolKind.LOCAL, pattern.span))
            is ConstructorPattern -> pattern.arguments.forEach { declarePattern(it, scope) }
            is TuplePattern       -> pattern.elements.forEach { declarePattern(it, scope) }
            is OrPattern          -> declarePattern(pattern.alternatives.first(), scope)
            is LiteralPattern     -> Unit
        }
    }

    private fun checkValue(name: String, span: Span, scope: Scope): Symbol? {
        val local = scope.lookup(name)
            ?: lookupInherited(name)
        if (local != null) {
            checkAccess(local, span)
            checkForwardReference(local, span)
            if (local.isExtension) {
                diagnostics.error("Extension function '${local.name}' must be called with a receiver", span)
            }
            val target = if (local.file.isEmpty()) local.copy(file = file) else local
            references.add(Reference(file, span, target))
            return local
        }
        val imported = imports.values(name)
        if (imported.size > 1) {
            diagnostics.error("Ambiguous import '$name'", span, code = "ambiguous-import")
            return imported.first()
        }
        if (imported.size == 1) {
            val symbol = imported.first()
            checkAccess(symbol, span)
            if (symbol.isExtension) {
                diagnostics.error("Extension function '${symbol.name}' must be called with a receiver", span)
            }
            references.add(Reference(file, span, symbol))
            return symbol
        }
        if (imports.acceptsUnknownValues)
            return null
        if (name in BUILTIN_VALUES)
            return null
        if (name in Builtins.internalNames && namespace in preludeNamespaces)
            return null
        diagnostics.error(
            "Unknown name '$name'",
            span,
            code = "unknown-name",
            fixes = nameFixes(name, span, valueCandidates(scope), valueContext = true),
        )
        return null
    }

    private fun valueCandidates(scope: Scope): Set<String> {
        val candidates = LinkedHashSet<String>()
        scope.visibleSymbols().forEach { candidates.add(it.name) }
        imports.allValues().forEach { candidates.add(it.name) }
        candidates.addAll(BUILTIN_VALUES)
        candidates.addAll(KEYWORDS)
        return candidates
    }

    private fun typeCandidates(typeParams: Set<String>): Set<String> {
        val candidates = LinkedHashSet<String>()
        types.lookupLocalAll().forEach { candidates.add(it.name) }
        imports.allTypes().forEach { candidates.add(it.name) }
        candidates.addAll(typeParams)
        candidates.addAll(BUILTIN_TYPES)
        candidates.addAll(PrimitiveTypes.names)
        candidates.addAll(PRELUDE_TYPES)
        return candidates
    }

    private fun nameFixes(original: String,
                          span: Span,
                          candidates: Set<String>,
                          valueContext: Boolean): List<DiagnosticFix> {
        val fixes = arrayListOf<DiagnosticFix>()
        Suggestions.nearest(original, candidates).forEach { candidate ->
            fixes.add(
                DiagnosticFix(
                    "Replace '$original' with '$candidate'",
                    listOf(DiagnosticEdit(span, candidate)),
                ),
            )
        }
        val exports = importExports.filter { export ->
            export.namespace != namespace &&
                if (valueContext) export.kind.isValueExport() else export.kind.isTypeExport()
        }.distinctBy { it.namespace to it.name }
        exports.filter { it.name == original }.forEach { export ->
            importFix(export, original, span, replacement = null)?.let { fixes.add(it) }
        }
        val threshold = maxOf(1, original.length / 3)
        exports.filter { it.name != original }
            .map { it to Suggestions.distance(original, it.name) }
            .filter { (_, distance) -> distance in 1..threshold }
            .sortedWith(compareBy<Pair<ModuleExport, Int>> { it.second }.thenBy { it.first.namespace }.thenBy { it.first.name })
            .map { it.first }
            .take(3)
            .forEach { export ->
                importFix(export, original, span, replacement = export.name)?.let { fixes.add(it) }
            }
        return fixes.distinctBy { it.title to it.edits }.take(5)
    }

    private fun importFix(export: ModuleExport,
                          original: String,
                          span: Span,
                          replacement: String?): DiagnosticFix? {
        if (export.namespace.isEmpty()) return null
        val importPath = "${export.namespace}.${export.name}"
        val insertion = importInsertion(span, importPath) ?: return null
        val edits = arrayListOf<DiagnosticEdit>()
        if (replacement != null) edits.add(DiagnosticEdit(span, replacement))
        edits.add(DiagnosticEdit(Span.at(insertion.offset), insertion.text))
        val title = if (replacement == null) {
            "Add 'using $importPath'"
        } else {
            "Replace '$original' with '$replacement' and add 'using $importPath'"
        }
        return DiagnosticFix(title, edits)
    }

    private data class ImportInsertion(val offset: Int, val text: String)

    private fun importInsertion(span: Span, importPath: String): ImportInsertion? {
        val origin = sourceMap?.origin(span)
        val target = origin?.source ?: source
        val module = if (origin == null) {
            currentModule
        } else {
            parsedOrigins.getOrPut(origin.source.path) { Syntax.parse(origin.source).module }
        }
        val text = target.text
        val newline = if (text.contains("\r\n")) "\r\n" else "\n"
        fun result(offset: Int, replacement: String): ImportInsertion {
            val merged = sourceMap?.mergedOffset(target.path, offset) ?: offset
            return ImportInsertion(merged, replacement)
        }
        val lastUsing = module.usings.maxByOrNull { it.span.end }
        if (lastUsing != null) {
            val lineEnd = lineEndAfter(text, lastUsing.span.end)
            val blank = lineEnd < text.length && (text[lineEnd] == '\n' || text[lineEnd] == '\r')
            val separator = if (lineEnd == text.length && text.isNotEmpty() &&
                text.last() != '\n' && text.last() != '\r'
            ) newline else ""
            return result(lineEnd, separator + "using $importPath$newline" + if (blank) "" else newline)
        }
        val namespace = module.namespace
        if (namespace != null) {
            val lineEnd = lineEndAfter(text, namespace.span.end)
            val blank = lineEnd < text.length && (text[lineEnd] == '\n' || text[lineEnd] == '\r')
            val separator = if (lineEnd == text.length && text.isNotEmpty() &&
                text.last() != '\n' && text.last() != '\r'
            ) newline else ""
            return result(lineEnd, separator + newline + "using $importPath$newline" + if (blank) "" else newline)
        }
        return result(0, "using $importPath$newline$newline")
    }

    private fun lineEndAfter(text: String, offset: Int): Int {
        var index = offset.coerceIn(0, text.length)
        while (index < text.length && text[index] != '\n' && text[index] != '\r') index++
        if (index >= text.length) return index
        if (text[index] == '\r' && index + 1 < text.length && text[index + 1] == '\n') return index + 2
        return index + 1
    }



    private fun lookupInherited(name: String): Symbol? {
        val owner = access.owner ?: return null
        val candidates = listOf(owner) + access.supertypes
        candidates.forEach { parent ->
            declaredMembers["class:$parent"]?.get(name)?.let { return it }
            declaredMembers["trait:$parent"]?.get(name)?.let { return it }
        }
        candidates.forEach { parent ->
            dependencyMember(parent, name)?.let { return it }
        }
        return null
    }

    private fun checkForwardReference(symbol: Symbol, span: Span) {
        if (topLevelIndex < 0 || !symbol.isTopLevel || symbol.kind != SymbolKind.VALUE)
            return
        val order = topLevelOrder[symbol.name] ?: return
        if (order > topLevelIndex) {
            diagnostics.error("Top-level value '${symbol.name}' cannot be referenced before its declaration", span)
        }
    }

    private fun checkType(name: String, span: Span, typeParams: Map<String, Symbol> = currentTypeParams) {
        if (name in BUILTIN_TYPES || name in PRELUDE_TYPES)
            return
        val local = types.lookup(name)
        if (local != null) {
            checkAccess(local, span)
            references.add(Reference(file, span, local))
            return
        }
        val imported = imports.types(name)
        if (imported.size > 1) {
            diagnostics.error("Ambiguous import '$name'", span, code = "ambiguous-import")
            return
        }
        if (imported.size == 1) {
            checkAccess(imported.first(), span)
            references.add(Reference(file, span, imported.first()))
            return
        }
        if (imports.acceptsUnknownTypes)
            return
        diagnostics.error(
            "Unknown type '$name'",
            span,
            code = "unknown-type",
            fixes = nameFixes(name, span, typeCandidates(typeParams.keys), valueContext = false),
        )
    }

    private fun checkNamedType(name: QualifiedName, span: Span, typeParams: Map<String, Symbol>) {
        if (name.parts.size == 1) {
            val local = name.parts[0]
            if (local in typeParams) {
                typeParams[local]?.let { target -> references.add(Reference(file, span, target)) }
            } else {
                checkType(local, span, typeParams)
            }
            return
        }
        val modulePath = name.parts.dropLast(1).joinToString(".")
        val module = modules.find(modulePath)
        if (module == null) {
            diagnostics.error(
                "Unknown type '${name.text}'",
                span,
                code = "unknown-type",
                fixes = moduleNameFixes(name, modulePath),
            )
            return
        }
        val symbol = module.types.lookupLocal(name.parts.last())
        if (symbol == null) {
            val candidates = module.types.lookupLocalAll().map { it.name } +
                module.enumCases.keys +
                module.effectOperations.keys
            val fixes = Suggestions.nearest(name.parts.last(), candidates).map { candidate ->
                DiagnosticFix(
                    "Replace '${name.parts.last()}' with '$candidate'",
                    listOf(DiagnosticEdit(lastPartSpan(name), candidate)),
                )
            }
            diagnostics.error("Unknown type '${name.text}'", span, code = "unknown-type", fixes = fixes)
            return
        }
        checkAccess(symbol, span)
        references.add(Reference(file, lastPartSpan(name), symbol))
    }

    private fun moduleNameFixes(name: QualifiedName, module: String): List<DiagnosticFix> {
        val namespaces = LinkedHashSet<String>()
        modules.all().forEach { namespaces.add(it.namespace) }
        namespaces.addAll(catalog.namespaces())
        val last = lastPartSpan(name)
        val moduleSpan = Span(name.span.start, (last.start - 1).coerceAtLeast(name.span.start))
        return Suggestions.nearest(module, namespaces).map { candidate ->
            DiagnosticFix(
                "Replace module '$module' with '$candidate'",
                listOf(DiagnosticEdit(moduleSpan, candidate)),
            )
        }
    }

    private fun lastPartSpan(name: QualifiedName): Span {
        val end = name.span.end.coerceAtMost(source.text.length)
        val last = name.parts.lastOrNull() ?: return name.span
        val start = (end - last.length).coerceAtLeast(name.span.start)
        return Span(start, end)
    }

    private fun resolveType(type: TypeAST, typeParams: Map<String, Symbol>) {
        when (type) {
            is NamedTypeAST     -> {
                checkNamedType(type.name, type.name.span, typeParams)
                type.arguments.forEach { resolveType(it, typeParams) }
            }
            is FunctionTypeAST  -> {
                type.params.forEach { resolveType(it, typeParams) }
                resolveType(type.result, typeParams)
                type.effect?.let { resolveEffectAnnotation(it, typeParams) }
            }
            is TupleTypeAST     -> type.elements.forEach { resolveType(it, typeParams) }
            is UnitTypeAST      -> Unit
            is WildcardTypeAST  -> Unit
            is TypeLambdaAST    -> {
                val inner = typeParams + typeParamSymbols(type.params)
                resolveType(type.body, inner)
            }
            is ByNeedTypeAST    -> resolveType(type.type, typeParams)
        }
    }

    private fun resolveEffectAnnotation(annotation: EffectAnnotation, typeParams: Map<String, Symbol>) {
        annotation.labels.forEach { label ->
            label.arguments.forEach { resolveType(it, typeParams) }
            if (label.name in BUILTIN_EFFECTS)
                return@forEach
            val symbol = types.lookup(label.name) ?: imports.types(label.name).firstOrNull()
            if (symbol == null) {
                if (!imports.acceptsUnknownTypes) {
                    diagnostics.error("Unknown effect '${label.name}'", annotation.span, code = "unknown-effect")
                }
            } else if (symbol.kind != SymbolKind.EFFECT) {
                diagnostics.error("'${label.name}' is not an effect", annotation.span, code = "not-an-effect")
            } else {
                val nameSpan = Span(label.span.start, (label.span.start + label.name.length).coerceAtMost(source.text.length))
                references.add(Reference(file, nameSpan, symbol))
            }
        }
    }

    private fun checkAccess(symbol: Symbol, span: Span) {
        when (symbol.visibility) {
            Visibility.PUBLIC   -> Unit
            Visibility.PRIVATE  -> {
                if (symbol.isTopLevel) {
                    if (symbol.file != access.file) {
                        diagnostics.error("private name '${symbol.name}' is not accessible here", span)
                    }
                } else if (symbol.owner != null && symbol.owner != access.owner) {
                    diagnostics.error("private member '${symbol.name}' is not accessible here", span)
                }
            }
            Visibility.PROTECTED -> {
                if (!symbol.isTopLevel && symbol.owner != null &&
                    symbol.owner != access.owner && symbol.owner !in access.supertypes
                ) {
                    diagnostics.error("protected member '${symbol.name}' is not accessible here", span)
                }
            }
            Visibility.PACKAGE  -> {
                if (symbol.namespace != access.namespace) {
                    val namespace = access.namespace.ifEmpty { "<default>" }
                    diagnostics.error("package-visible name '${symbol.name}' is outside namespace $namespace", span)
                }
            }
            Visibility.INTERNAL -> Unit
        }
    }
}

private fun SymbolKind.isValueExport(): Boolean = when (this) {
    SymbolKind.FUNCTION,
    SymbolKind.VALUE,
    SymbolKind.CONSTRUCTOR,
    SymbolKind.OBJECT,
    SymbolKind.EXPOSE,
    SymbolKind.OPERATION,
    SymbolKind.EXTERNAL -> true
    else -> false
}

private fun SymbolKind.isTypeExport(): Boolean = when (this) {
    SymbolKind.TYPE,
    SymbolKind.CLASS,
    SymbolKind.TRAIT,
    SymbolKind.ENUM,
    SymbolKind.EFFECT,
    SymbolKind.EXTERNAL -> true
    else -> false
}