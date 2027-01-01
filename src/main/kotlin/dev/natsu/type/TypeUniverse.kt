package dev.natsu.type

import dev.natsu.builtin.Builtins
import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.scope.ModuleScope
import dev.natsu.compiler.PrimitiveTypes
import dev.natsu.compiler.Stdlib
import dev.natsu.scope.ModuleTable
import dev.natsu.scope.Symbol
import dev.natsu.scope.SymbolKind
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.CaseDecl
import dev.natsu.syntax.ConstructorPattern
import dev.natsu.syntax.Decl
import dev.natsu.syntax.EffectAnnotation
import dev.natsu.syntax.EffectDecl
import dev.natsu.syntax.EnumDecl
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.NamedTypeAST
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.ParentRef
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.TuplePattern
import dev.natsu.syntax.TypeAST
import dev.natsu.syntax.TypeParam
import dev.natsu.syntax.VariablePattern
import java.util.IdentityHashMap

data class VisibleExtension(val symbol: Symbol, val scheme: Scheme)
data class VisibleOperator(val symbol: Symbol, val scheme: Scheme)

class TypeUniverse(val moduleScope: ModuleScope,
                   private val modules: ModuleTable,
                   private val diagnostics: DiagnosticPool,
                   private val fresh: Fresh,
                   private val importedSignatures: Map<FunctionDecl, FunctionSignature> = emptyMap(),
                   private val cachedSignatures: Map<String, FunctionSignature> = emptyMap()) {
    val environment = TypeEnvironment()
    val globalEnv = TypeEnv(null)

    val classes = linkedMapOf<String, ClassInfo>()
    val objects = linkedMapOf<String, ObjectInfo>()
    val traits = linkedMapOf<String, TraitInfo>()
    val enums = linkedMapOf<String, EnumInfo>()
    val effects = linkedMapOf<String, EffectInfo>()
    val exposes = linkedMapOf<String, ExposeInfo>()
    private val exposeSchemes = linkedMapOf<String, Scheme>()
    val signatures = arrayListOf<FunctionSignature>()
    val signatureIndex = IdentityHashMap<FunctionDecl, FunctionSignature>()
    private val reusedSignatures = linkedSetOf<FunctionDecl>()
    private val signatureNames = linkedMapOf<String, FunctionSignature>()
    val letSchemes = linkedMapOf<String, Scheme>()
    val byNameParameters = linkedMapOf<String, List<Boolean>>()
    val varargParameters = linkedMapOf<String, Boolean>()
    private val moduleValueSchemes = linkedMapOf<String, Scheme?>()

    private companion object {
        val BUILTIN_TYPES = setOf("Bool", "String", "Char", "Unit", "Nothing")
        val PRELUDE_NAMESPACES = Stdlib.preludeNamespaces().toSet()
    }

    fun build(): TypeUniverse {
        registerHeaders()
        buildTypeInfos()
        buildValues()
        buildImportedTypeInfos()
        defineImportedValues()
        return this
    }

    fun signatureOf(decl: FunctionDecl): FunctionSignature? = signatureIndex[decl]

    fun allVisibleExtensions(): List<VisibleExtension> {
        val names = linkedSetOf<String>()
        moduleScope.values.lookupLocalAll().filter { it.isExtension }.forEach { names.add(it.name) }
        moduleScope.imports.allValues().filter { it.isExtension }.forEach { names.add(it.name) }
        return names.flatMap { visibleExtensions(it) }
    }

    fun visibleExtensions(name: String): List<VisibleExtension> {
        val own = moduleScope.values.lookupLocal(name)
        if (own != null && own.isExtension) {
            val declaration = moduleScope.module.declarations
                .filterIsInstance<FunctionDecl>()
                .firstOrNull { it.name == name && it.receiverType != null }
                ?: return emptyList()
            val scheme = signatureOf(declaration)?.scheme ?: return emptyList()
            return listOf(VisibleExtension(own, scheme))
        }
        return moduleScope.imports.values(name)
            .filter { it.isExtension }
            .mapNotNull { symbol ->
                val module = modules.find(symbol.namespace) ?: return@mapNotNull null
                val declaration = module.module.declarations
                    .filterIsInstance<FunctionDecl>()
                    .firstOrNull { it.name == symbol.name && it.receiverType != null }
                    ?: return@mapNotNull null
                VisibleExtension(symbol, importedFunctionScheme(declaration, symbol.namespace))
            }
    }

    fun visibleTopLevelOperators(name: String): List<VisibleOperator> {
        val result = arrayListOf<VisibleOperator>()
        val own = moduleScope.values.lookupLocal(name)
        if (own != null && own.isOperator && own.kind == SymbolKind.FUNCTION && !own.isExtension) {
            val declaration = moduleScope.module.declarations
                .filterIsInstance<FunctionDecl>()
                .firstOrNull { it.name == name && it.receiverType == null && it.modifiers.isOperator }
            if (declaration != null) {
                signatureOf(declaration)?.let { result.add(VisibleOperator(own, it.scheme)) }
            }
        }
        moduleScope.imports.values(name)
            .filter { it.isOperator && it.kind == SymbolKind.FUNCTION && !it.isExtension }
            .forEach { symbol ->
                val module = modules.find(symbol.namespace) ?: return@forEach
                val declaration = module.module.declarations
                    .filterIsInstance<FunctionDecl>()
                    .firstOrNull { it.name == symbol.name && it.receiverType == null && it.modifiers.isOperator }
                if (declaration != null) {
                    result.add(VisibleOperator(symbol, importedFunctionScheme(declaration, symbol.namespace)))
                }
            }
        val seen = result.map { it.symbol.namespace to it.symbol.name }.toHashSet()
        PRELUDE_NAMESPACES.forEach { namespace ->
            val module = modules.find(namespace) ?: return@forEach
            val symbol = module.values.lookupLocal(name) ?: return@forEach
            if (!symbol.isOperator || symbol.kind != SymbolKind.FUNCTION || symbol.isExtension) return@forEach
            val declaration = module.module.declarations
                .filterIsInstance<FunctionDecl>()
                .firstOrNull { it.name == name && it.receiverType == null && it.modifiers.isOperator }
                ?: return@forEach
            if (seen.add(symbol.namespace to symbol.name)) {
                result.add(VisibleOperator(symbol, importedFunctionScheme(declaration, namespace)))
            }
        }
        return result
    }

    fun visibleTopLevelInfix(name: String): List<VisibleOperator> {
        val result = arrayListOf<VisibleOperator>()
        val own = moduleScope.values.lookupLocal(name)
        if (own != null && own.isInfix && own.kind == SymbolKind.FUNCTION && !own.isExtension) {
            val declaration = moduleScope.module.declarations
                .filterIsInstance<FunctionDecl>()
                .firstOrNull { it.name == name && it.receiverType == null && it.modifiers.isInfix }
            if (declaration != null) {
                signatureOf(declaration)?.let { result.add(VisibleOperator(own, it.scheme)) }
            }
        }
        moduleScope.imports.values(name)
            .filter { it.isInfix && it.kind == SymbolKind.FUNCTION && !it.isExtension }
            .forEach { symbol ->
                val module = modules.find(symbol.namespace) ?: return@forEach
                val declaration = module.module.declarations
                    .filterIsInstance<FunctionDecl>()
                    .firstOrNull { it.name == symbol.name && it.receiverType == null && it.modifiers.isInfix }
                if (declaration != null) {
                    result.add(VisibleOperator(symbol, importedFunctionScheme(declaration, symbol.namespace)))
                }
            }
        val seen = result.map { it.symbol.namespace to it.symbol.name }.toHashSet()
        PRELUDE_NAMESPACES.forEach { namespace ->
            val module = modules.find(namespace) ?: return@forEach
            val symbol = module.values.lookupLocal(name) ?: return@forEach
            if (!symbol.isInfix || symbol.kind != SymbolKind.FUNCTION || symbol.isExtension) return@forEach
            val declaration = module.module.declarations
                .filterIsInstance<FunctionDecl>()
                .firstOrNull { it.name == name && it.receiverType == null && it.modifiers.isInfix }
                ?: return@forEach
            if (seen.add(symbol.namespace to symbol.name)) {
                result.add(VisibleOperator(symbol, importedFunctionScheme(declaration, namespace)))
            }
        }
        return result
    }

    fun isCached(decl: FunctionDecl): Boolean = decl in reusedSignatures

    fun exportedSignatures(): Map<String, FunctionSignature> = signatureNames.toMap()

    fun memberSymbol(owner: String, name: String): Symbol? {
        val scopes = listOf(moduleScope) + modules.all()
        val visited = linkedSetOf<String>()
        fun search(typeName: String): Symbol? {
            if (!visited.add(typeName)) return null
            val keys = listOf("class:$typeName", "trait:$typeName", "enum:$typeName", "object:$typeName", "expose:$typeName")
            scopes.forEach { scope ->
                keys.forEach { key -> scope.declaredMembers[key]?.get(name)?.let { return it } }
            }
            val parents = listOfNotNull(
                classes[typeName]?.let { it.parents },
                traits[typeName]?.let { it.parents },
                enums[typeName]?.let { it.parents },
                objects[typeName]?.let { it.parents },
            ).flatten()
            parents.forEach { parent ->
                val pruned = TypeOps.prune(parent)
                val parentName = when (pruned) {
                    is TConst -> pruned.name
                    is TApp    -> (TypeOps.prune(pruned.const) as? TConst)?.name
                    else       -> null
                } ?: return@forEach
                search(parentName)?.let { return it }
            }
            return null
        }
        return search(owner)
    }

    fun memberNames(owner: String): List<String> = memberKinds(owner).map { it.name }

    fun memberKinds(owner: String): List<TypeMember> {
        val scopes = listOf(moduleScope) + modules.all()
        val members = LinkedHashMap<String, SymbolKind>()
        val visited = LinkedHashSet<String>()
        fun add(name: String, kind: SymbolKind) {
            members.putIfAbsent(name, kind)
        }
        fun search(typeName: String) {
            if (!visited.add(typeName)) return
            val keys = listOf("class:$typeName", "trait:$typeName", "enum:$typeName", "object:$typeName", "expose:$typeName")
            scopes.forEach { scope ->
                keys.forEach { key ->
                    scope.declaredMembers[key]?.values?.forEach { symbol ->
                        when (symbol.kind) {
                            SymbolKind.FUNCTION, SymbolKind.OPERATION -> add(symbol.name, SymbolKind.FUNCTION)
                            SymbolKind.VALUE, SymbolKind.FIELD -> add(symbol.name, SymbolKind.VALUE)
                            else -> Unit
                        }
                    }
                }
            }
            classes[typeName]?.let { info ->
                info.fields.keys.forEach { add(it, SymbolKind.VALUE) }
                info.methods.keys.forEach { add(it, SymbolKind.FUNCTION) }
            }
            enums[typeName]?.let { info -> info.methods.keys.forEach { add(it, SymbolKind.FUNCTION) } }
            traits[typeName]?.let { info -> info.methods.keys.forEach { add(it, SymbolKind.FUNCTION) } }
            objects[typeName]?.let { info ->
                info.fields.keys.forEach { add(it, SymbolKind.VALUE) }
                info.methods.keys.forEach { add(it, SymbolKind.FUNCTION) }
            }
            exposes[typeName]?.let { info -> info.methods.keys.forEach { add(it, SymbolKind.FUNCTION) } }
            val parents = listOfNotNull(
                classes[typeName]?.parents,
                traits[typeName]?.parents,
                enums[typeName]?.parents,
                objects[typeName]?.parents,
            ).flatten()
            parents.forEach { parent ->
                val pruned = TypeOps.prune(parent)
                val parentName = when (pruned) {
                    is TConst -> pruned.name
                    is TApp    -> (TypeOps.prune(pruned.const) as? TConst)?.name
                    else       -> null
                } ?: return@forEach
                search(parentName)
            }
        }
        search(owner)
        return members.map { (name, kind) -> TypeMember(name, kind) }
    }

    fun moduleValue(namespace: String, name: String): Scheme? {
        val key = "$namespace#$name"
        if (moduleValueSchemes.containsKey(key)) {
            return moduleValueSchemes[key]
        }
        val scheme = buildModuleValueScheme(modules.find(namespace), name)
        moduleValueSchemes[key] = scheme
        return scheme
    }

    private fun buildModuleValueScheme(module: ModuleScope?, name: String): Scheme? {
        if (module == null) {
            return null
        }
        val declarations = module.module.declarations
        declarations.filterIsInstance<FunctionDecl>().firstOrNull { it.name == name }?.let { declaration ->
            return importedFunctionScheme(declaration, module.namespace)
        }
        declarations.filterIsInstance<LetDecl>().firstOrNull { it.name == name && it.pattern == null }?.let { declaration ->
            val type = declaration.type?.let { resolve(it, TypeScope(null), RowScope(fresh, null)) } ?: return null
            return Scheme(emptyList(), emptyList(), type)
        }
        declarations.filterIsInstance<EnumDecl>().forEach { enumDecl ->
            val case = enumDecl.cases.firstOrNull { it.name == name }
            if (case != null) {
                return importedCaseScheme(enumDecl, case)
            }
        }
        declarations.filterIsInstance<ClassDecl>()
            .firstOrNull { it.name == name && !PrimitiveTypes.isPrimitive(it.name) }?.let { declaration ->
                return importedClassInfo(declaration, module.namespace).constructor
            }
        declarations.filterIsInstance<EffectDecl>().forEach { effect ->
            if (effect.operations.any { it.name == name }) {
                return importedEffectInfo(effect).operations[name]?.scheme
            }
        }
        declarations.filterIsInstance<ExposeDecl>().firstOrNull { it.name == name }?.let { declaration ->
            return exposeScheme(importedExposeInfo(declaration, module.namespace), declaration.hasParameterList)
        }
        if (declarations.filterIsInstance<ObjectDecl>().any { it.name == name }) {
            return Scheme(emptyList(), emptyList(), TConst(name))
        }
        return null
    }

    fun operationSymbol(effectName: String, operationName: String): Symbol? {
        moduleScope.effectOperations[effectName]?.firstOrNull { it.name == operationName }?.let { return it }
        return (moduleScope.values.lookupLocalAll() + moduleScope.imports.allValues())
            .firstOrNull { it.kind == SymbolKind.OPERATION && it.name == operationName && it.owner == effectName }
    }

    fun constructorScheme(name: String): Scheme? {
        enums.values.forEach { enum ->
            enum.cases.firstOrNull { it.name == name }?.let { return it.scheme }
        }
        return classes[name]?.constructor
    }

    fun resolveType(type: TypeAST,
                    scope: TypeScope = TypeScope(null),
                    rows: RowScope = RowScope(fresh, null),
                    expected: Kind = Star): Type
        = TypeResolver(fresh, environment, modules, diagnostics, 0, rows).resolve(type, scope, expected)

    fun resolveEffect(annotation: EffectAnnotation,
                      scope: TypeScope = TypeScope(null),
                      rows: RowScope = RowScope(fresh, null)): Row
        = TypeResolver(fresh, environment, modules, diagnostics, 0, rows).resolveEffect(annotation, scope)

    private fun registerHeaders() {
        BUILTIN_TYPES.forEach { environment.define(TypeHeader.of(it, emptyList())) }
        environment.define(TypeHeader.of("List", listOf(Star)))

        moduleScope.module.declarations.forEach { decl ->
            val name = typeDeclarationName(decl) ?: return@forEach
            environment.define(TypeHeader.of(name, paramKinds(typeParameters(decl))))
        }

        moduleScope.imports.allTypes().forEach { symbol ->
            if (environment.find(symbol.name) != null)
                return@forEach
            environment.define(importedHeader(symbol))
        }
        registerImportedModuleHeaders()
    }

    private fun registerImportedModuleHeaders() {
        val importedNamespaces = (moduleScope.imports.allValues() + moduleScope.imports.allTypes())
            .mapNotNull { symbol -> symbol.namespace.takeIf { it.isNotEmpty() } }
        // Type-only imports (`using m.{Functor}`) do not surface value symbols, so also derive the
        // namespace from the `using` clauses themselves.
        val usingNamespaces = moduleScope.module.usings.mapNotNull { using ->
            val namespace = when {
                using.wildcard           -> using.path.text
                using.names.isNotEmpty() -> using.path.text
                else                     -> using.path.parts.dropLast(1).joinToString(".")
            }
            namespace.takeIf { it.isNotEmpty() }
        }
        val namespaces = (importedNamespaces + usingNamespaces).toSet()
        // Register the types of imported modules transitively: an imported object may be typed in
        // terms of a trait declared in another module (ListFunctor :: Functor[List]).
        val visited = linkedSetOf<String>()
        val queue = ArrayDeque(namespaces)
        while (queue.isNotEmpty()) {
            val namespace = queue.removeFirst()
            if (!visited.add(namespace)) continue
            val module = modules.find(namespace) ?: continue
            module.module.declarations.forEach { decl ->
                val name = typeDeclarationName(decl) ?: return@forEach
                if (environment.find(name) == null) {
                    environment.define(TypeHeader.of(name, paramKinds(typeParameters(decl))))
                }
            }
            module.module.usings.forEach { using ->
                val dependency = when {
                    using.wildcard           -> using.path.text
                    using.names.isNotEmpty() -> using.path.text
                    else                     -> using.path.parts.dropLast(1).joinToString(".")
                }
                if (dependency.isNotEmpty()) queue.add(dependency)
            }
        }
    }

    private fun importedHeader(symbol: Symbol): TypeHeader {
        if (symbol.kind == SymbolKind.EXTERNAL || symbol.namespace.isEmpty())
            return TypeHeader.external(symbol.name)
        val module = modules.find(symbol.namespace) ?: return TypeHeader.external(symbol.name)
        val declaration = module.module.declarations.firstOrNull { typeDeclarationName(it) == symbol.name }
            ?: return TypeHeader.external(symbol.name)
        return TypeHeader.of(symbol.name, paramKinds(typeParameters(declaration)))
    }

    private fun buildTypeInfos() {
        moduleScope.module.declarations.forEach { decl ->
            when (decl) {
                is EnumDecl   -> buildEnum(decl)
                is ClassDecl  -> buildClass(decl)
                is TraitDecl  -> buildTrait(decl)
                is ObjectDecl -> buildObject(decl)
                is EffectDecl -> buildEffect(decl)
                else          -> Unit
            }
        }
        moduleScope.module.declarations.forEach { decl ->
            if (decl is ExposeDecl) {
                buildExpose(decl)
            }
        }
    }

    private fun buildImportedTypeInfos() {
        val imported = modules.all().filter { it.namespace.isNotEmpty() }.sortedBy { it.namespace }
        imported.forEach { module ->
            module.module.declarations.forEach { decl ->
                when (decl) {
                    is EffectDecl -> if (effects[decl.name] == null) effects[decl.name] = importedEffectInfo(decl)
                    is ClassDecl  -> if (classes[decl.name] == null)
                        classes[decl.name] = importedClassInfo(decl, module.namespace)
                    is TraitDecl  -> if (traits[decl.name] == null) traits[decl.name] = importedTraitInfo(decl)
                    is EnumDecl   -> if (enums[decl.name] == null)
                        enums[decl.name] = importedEnumInfo(decl, module.namespace)
                    is ObjectDecl -> if (objects[decl.name] == null)
                        objects[decl.name] = importedObjectInfo(decl, module.namespace)
                    else          -> Unit
                }
            }
        }
        imported.forEach { module ->
            module.module.declarations.filterIsInstance<ExposeDecl>().forEach { decl ->
                if (exposes[decl.name] == null) {
                    val info = importedExposeInfo(decl, module.namespace)
                    exposes[decl.name] = info
                    exposeSchemes[decl.name] = exposeScheme(info, decl.hasParameterList)
                }
            }
        }
    }

    private fun importedClassInfo(decl: ClassDecl, namespace: String): ClassInfo {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val classType = appliedType(decl.name, params)
        val paramTypes = decl.params.map { resolve(it.type, scope, rows) }
        val fields = linkedMapOf<String, FieldInfo>()
        decl.params.filter { it.isField }.forEach {
            fields[it.name] = FieldInfo(resolve(it.type, scope, rows), it.visibility)
        }
        decl.members.forEach { member ->
            if (member is LetDecl && member.pattern == null) {
                val type = member.type?.let { resolve(it, scope, rows) } ?: fresh.typeVar(1)
                fields[member.name] = FieldInfo(type, member.modifiers.visibility)
            }
        }
        val constructor = if (PrimitiveTypes.isPrimitive(decl.name)) null
        else Scheme(params, emptyList(), TFun(paramTypes, classType, ClosedRow(emptySet())))
        val methods = importedMethods(decl.members, scope, params)
        val parents = decl.parents.map { resolveParent(it, scope, rows) }
        return ClassInfo(decl.name, params, fields, methods, parents, constructor,
                         decl.modifiers.isAbstract, decl.modifiers.isOpen || decl.modifiers.isAbstract,
                         decl.modifiers.isInline, namespace)
    }

    private fun importedTraitInfo(decl: TraitDecl): TraitInfo {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val methods = importedMethods(decl.members, scope, params, implicitlyOpen = true)
        val parents = decl.parents.map { resolveParent(it, scope, rows) }
        return TraitInfo(decl.name, params, methods, parents)
    }

    private fun importedEnumInfo(decl: EnumDecl, namespace: String): EnumInfo {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val enumType = appliedType(decl.name, params)
        val cases = decl.cases.map { case ->
            val fieldTypes = case.fields.map { resolve(it.type, scope, rows) }
            val type = if (fieldTypes.isEmpty()) enumType else TFun(fieldTypes, enumType, ClosedRow(emptySet()))
            CaseInfo(case.name, Scheme(params, emptyList(), type), case.fields.map { it.name }, fieldTypes)
        }
        val methods = importedMethods(decl.members, scope, params)
        val parents = decl.parents.map { resolveParent(it, scope, rows) }
        return EnumInfo(decl.name, params, cases, methods, parents, namespace)
    }

    private fun importedObjectInfo(decl: ObjectDecl, namespace: String): ObjectInfo {
        val rows = RowScope(fresh, null)
        val scope = TypeScope(null)
        val fields = linkedMapOf<String, FieldInfo>()
        decl.members.forEach { member ->
            if (member is LetDecl && member.pattern == null) {
                val type = member.type?.let { resolve(it, scope, rows) } ?: fresh.typeVar(1)
                fields[member.name] = FieldInfo(type, member.modifiers.visibility)
            }
        }
        val methods = importedMethods(decl.members, scope, emptyList())
        val parents = decl.parents.map { resolveParent(it, scope, rows) }
        return ObjectInfo(decl.name, fields, methods, parents, decl.modifiers.isInline, namespace)
    }

    private fun importedEffectInfo(decl: EffectDecl): EffectInfo {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val label = RowLabel(decl.name, params)
        val operations = linkedMapOf<String, OperationInfo>()
        decl.operations.forEach { operation ->
            val paramTypes = operation.params.map { resolve(it.type, scope, rows) }
            val resultType = resolve(operation.returnType, scope, rows)
            val type = TFun(paramTypes, resultType, ClosedRow(setOf(label)))
            val scheme = Scheme(params, emptyList(), type)
            operations[operation.name] = OperationInfo(operation.name, scheme, paramTypes, resultType, decl.name)
        }
        return EffectInfo(decl.name, params, operations)
    }

    private fun importedExposeInfo(decl: ExposeDecl, namespace: String): ExposeInfo {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val paramTypes = decl.params.map { resolve(it.type, scope, rows) }
        val target = resolve(decl.type, scope, rows)
        val methods = importedMethods(decl.members, scope, params)
        return ExposeInfo(decl.name, params, paramTypes, target, methods, decl.modifiers.isInline, namespace)
    }

    private fun importedMethods(members: List<Decl>,
                                parentScope: TypeScope,
                                classParams: List<TVar>,
                                implicitlyOpen: Boolean = false): Map<String, MethodInfo> {
        val methods = linkedMapOf<String, MethodInfo>()
        members.filterIsInstance<FunctionDecl>().forEach { member ->
            val scope = TypeScope(parentScope)
            val typeParams = member.typeParams.map { parameter ->
                val variable = fresh.typeVar(0, kindOf(parameter), parameter.name, rigid = true)
                scope.define(parameter.name, TypeParamInfo(variable))
                variable
            }
            val imported = importedSignatures[member]
            val scheme = if (imported != null) {
                importedScheme(imported, classParams, typeParams)
            } else {
                val rows = RowScope(fresh, null)
                val paramTypes = member.params.map { resolve(it.type, scope, rows) }
                val resultType = member.returnType?.let { resolve(it, scope, rows) } ?: fresh.typeVar(1)
                val row = member.effect?.let { resolveEffect(it, scope, rows) } ?: ClosedRow(emptySet())
                val type = TFun(paramTypes, resultType, row)
                markImportedPayloads(type)
                Scheme(classParams + typeParams, rows.variables(), type)
            }
            methods[member.name] = MethodInfo(classParams,
                                              scheme,
                                              member.modifiers.visibility,
                                              member.body != null,
                                              implicitlyOpen || member.modifiers.isOpen || member.modifiers.isAbstract || member.modifiers.isOverride,
                                              member.modifiers.isOverride,
                                              member.modifiers.isOperator,
                                              member.modifiers.isInfix,
                                              member.params.lastOrNull()?.isVararg == true)
        }
        return methods
    }

    private fun markImportedPayloads(type: Type) {
        val pruned = TypeOps.prune(type)
        if (pruned !is TFun)
            return
        TypeOps.rowLabels(pruned.row)
            .filter { it.name == "exn" }
            .forEach { label ->
                label.arguments.forEach { argument ->
                    val payload = TypeOps.prune(argument)
                    if (payload is TVar && payload.inferred && !payload.rigid) {
                        payload.wildcard = true
                    }
                }
            }
        pruned.params.forEach { markImportedPayloads(it) }
        markImportedPayloads(pruned.result)
    }

    private fun buildEnum(decl: EnumDecl) {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val enumType = appliedType(decl.name, params)
        val cases = decl.cases.map { case ->
            val fieldTypes = case.fields.map { resolve(it.type, scope, rows) }
            val type = if (fieldTypes.isEmpty()) {
                enumType
            } else {
                TFun(fieldTypes, enumType, ClosedRow(emptySet()))
            }
            CaseInfo(case.name, Scheme(params, emptyList(), type), case.fields.map { it.name }, fieldTypes)
        }
        val methods = buildMethods(decl.members, scope, params, decl.name)
        val parents = decl.parents.map { resolveParent(it, scope, rows) }
        enums[decl.name] = EnumInfo(decl.name, params, cases, methods, parents, moduleScope.namespace)
    }

    private fun buildClass(decl: ClassDecl) {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val classType = appliedType(decl.name, params)
        val paramTypes = decl.params.map { resolve(it.type, scope, rows) }
        val fields = linkedMapOf<String, FieldInfo>()
        decl.params.filter { it.isField }.forEach {
            fields[it.name] = FieldInfo(resolve(it.type, scope, rows), it.visibility)
        }
        decl.members.forEach { member ->
            if (member is LetDecl && member.pattern == null) {
                val type = member.type?.let { resolve(it, scope, rows) } ?: fresh.typeVar(1)
                fields[member.name] = FieldInfo(type, member.modifiers.visibility)
            }
        }
        val constructor = if (PrimitiveTypes.isPrimitive(decl.name)) null
        else Scheme(params, emptyList(), TFun(paramTypes, classType, ClosedRow(emptySet())))
        val methods = buildMethods(decl.members, scope, params, decl.name)
        val parents = decl.parents.map { resolveParent(it, scope, rows) }
        classes[decl.name] = ClassInfo(decl.name, params, fields, methods, parents, constructor,
            decl.modifiers.isAbstract, decl.modifiers.isOpen || decl.modifiers.isAbstract,
            decl.modifiers.isInline, moduleScope.namespace)
    }

    private fun buildTrait(decl: TraitDecl) {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val methods = buildMethods(decl.members, scope, params, decl.name, implicitlyOpen = true)
        val parents = decl.parents.map { resolveParent(it, scope, rows) }
        traits[decl.name] = TraitInfo(decl.name, params, methods, parents)
    }

    private fun buildObject(decl: ObjectDecl) {
        val rows = RowScope(fresh, null)
        val scope = TypeScope(null)
        val fields = linkedMapOf<String, FieldInfo>()
        decl.members.forEach { member ->
            if (member is LetDecl && member.pattern == null) {
                val type = member.type?.let { resolve(it, scope, rows) } ?: fresh.typeVar(1)
                fields[member.name] = FieldInfo(type, member.modifiers.visibility)
            }
        }
        val methods = buildMethods(decl.members, scope, emptyList(), decl.name)
        val parents = decl.parents.map { resolveParent(it, scope, rows) }
        objects[decl.name] = ObjectInfo(decl.name, fields, methods, parents,
                                        decl.modifiers.isInline, moduleScope.namespace)
    }

    private fun buildEffect(decl: EffectDecl) {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val label = RowLabel(decl.name, params)
        val operations = linkedMapOf<String, OperationInfo>()
        decl.operations.forEach { operation ->
            val paramTypes = operation.params.map { resolve(it.type, scope, rows) }
            val resultType = resolve(operation.returnType, scope, rows)
            val type = TFun(paramTypes, resultType, ClosedRow(setOf(label)))
            val scheme = Scheme(params, emptyList(), type)
            operations[operation.name] = OperationInfo(operation.name, scheme, paramTypes, resultType, decl.name)
        }
        effects[decl.name] = EffectInfo(decl.name, params, operations)
    }

    private fun buildExpose(decl: ExposeDecl) {
        val info = exposeInfo(decl)
        exposes[decl.name] = info
        val scheme = exposeScheme(info, decl.hasParameterList)
        exposeSchemes[decl.name] = scheme
        globalEnv.define(decl.name, ValueInfo(scheme))
    }

    private fun exposeInfo(decl: ExposeDecl): ExposeInfo {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val paramTypes = decl.params.map { resolve(it.type, scope, rows) }
        val target = resolve(decl.type, scope, rows)
        val methods = buildMethods(decl.members, scope, params, decl.name)
        return ExposeInfo(decl.name, params, paramTypes, target, methods, decl.modifiers.isInline, moduleScope.namespace)
    }

    private fun exposeScheme(info: ExposeInfo, hasParameterList: Boolean): Scheme {
        val type = if (info.paramTypes.isNotEmpty() || hasParameterList) {
            TFun(info.paramTypes, info.target, ClosedRow(emptySet()))
        } else {
            info.target
        }
        return Scheme(info.typeParams, emptyList(), type)
    }

    private fun buildMethods(members: List<Decl>,
                             parentScope: TypeScope,
                             classParams: List<TVar>,
                             owner: String,
                             implicitlyOpen: Boolean = false): Map<String, MethodInfo> {
        val methods = linkedMapOf<String, MethodInfo>()
        members.forEach { member ->
            if (member is FunctionDecl) {
                val signature = buildSignature(member, parentScope, classParams, owner, isMethod = true)
                methods[member.name] = MethodInfo(classParams, signature.scheme, member.modifiers.visibility, member.body != null,
                    implicitlyOpen || member.modifiers.isOpen || member.modifiers.isAbstract ||
                        member.modifiers.isOverride, member.modifiers.isOverride, member.modifiers.isOperator, member.modifiers.isInfix,
                    member.params.lastOrNull()?.isVararg == true)
            }
        }
        return methods
    }

    private fun buildSignature(decl: FunctionDecl,
                               parentScope: TypeScope,
                               classParams: List<TVar>,
                               owner: String?,
                               isMethod: Boolean): FunctionSignature {
        val scope = TypeScope(parentScope)
        val typeParams = decl.typeParams.map { parameter ->
            val variable = fresh.typeVar(0, kindOf(parameter), parameter.name, rigid = true)
            scope.define(parameter.name, TypeParamInfo(variable))
            variable
        }
        val key = signatureKey(owner, decl.name)
        val cached = cachedSignatures[key]
        if (cached != null) {
            val scheme = importedScheme(cached, classParams, typeParams)
            val type = scheme.type as TFun
            reusedSignatures.add(decl)
            val signature = FunctionSignature(decl, typeParams, classParams, type.params, type.result, type.row, type,
                                              scheme, scope, owner, isMethod, cached.receiverType)
            signatures.add(signature)
            signatureIndex[decl] = signature
            signatureNames[key] = signature
            return signature
        }
        val rows = RowScope(fresh, null)
        val receiverType = decl.receiverType?.let { resolve(it, scope, rows) }
        val paramTypes = decl.params.map { resolve(it.type, scope, rows) }
        val resultType = decl.returnType?.let { resolve(it, scope, rows) } ?: fresh.typeVar(1)
        val row = decl.effect?.let { resolveEffect(it, scope, rows) }
            ?: if (decl.body == null) ClosedRow(emptySet()) else fresh.rowVar(1)
        val type = TFun(listOfNotNull(receiverType) + paramTypes, resultType, row)
        val scheme = Scheme(classParams + typeParams, rows.variables(), type)
        val signature = FunctionSignature(decl, typeParams, classParams, paramTypes, resultType, row, type, scheme, scope, owner,
                                          isMethod, receiverType)
        signatures.add(signature)
        signatureIndex[decl] = signature
        signatureNames[signatureKey(owner, decl.name)] = signature
        return signature
    }

    private fun signatureKey(owner: String?, name: String): String =
        if (owner == null) name else "$owner#$name"

    private fun importedScheme(signature: FunctionSignature,
                               classParams: List<TVar>,
                               typeParams: List<TVar>): Scheme {
        val types = ImportedSignature(signature, classParams, typeParams)
        return Scheme(classParams + typeParams + types.extraTypeVars, types.extraRowVars, types.type())
    }

    private inner class ImportedSignature(private val signature: FunctionSignature,
                                          private val classParams: List<TVar>,
                                          private val typeParams: List<TVar>) {
        private val typeMap = linkedMapOf<TVar, Type>()
        private val rowMap = linkedMapOf<RowVar, Row>()
        private val extraTypes = arrayListOf<TVar>()
        private val extraRows = arrayListOf<RowVar>()

        init {
            signature.classParams.forEachIndexed { index, variable ->
                if (variable.binding == null) {
                    classParams.getOrNull(index)?.let { typeMap[variable] = it }
                }
            }
            signature.typeParams.forEachIndexed { index, variable ->
                if (variable.binding == null) {
                    typeParams.getOrNull(index)?.let { typeMap[variable] = it }
                }
            }
            TypeOps.freeTypeVars(signature.type).forEach { variable ->
                if (variable !in typeMap) {
                    val copy = fresh.typeVar(0, variable.kind, variable.name).also { created ->
                        created.inferred = variable.inferred
                        created.wildcard = variable.wildcard
                    }
                    typeMap[variable] = copy
                    extraTypes.add(copy)
                }
            }
            TypeOps.freeRowVars(signature.type).forEach { variable ->
                val copy = fresh.rowVar(0, variable.name)
                rowMap[variable] = copy
                extraRows.add(copy)
            }
        }

        val extraTypeVars: List<TVar>
            get() = extraTypes

        val extraRowVars: List<RowVar>
            get() = extraRows

        fun type(): Type = TypeOps.substitute(signature.type, typeMap, rowMap)
    }

    private fun buildValues() {
        moduleScope.module.declarations.forEach { decl ->
            when (decl) {
                is FunctionDecl -> {
                    val signature = buildSignature(decl, TypeScope(null), emptyList(), null, isMethod = false)
                    val vararg = decl.params.lastOrNull()?.isVararg == true
                    if (decl.receiverType == null) {
                        globalEnv.define(decl.name, ValueInfo(signature.scheme, vararg = vararg))
                    }
                    byNameParameters[qualify(moduleScope.namespace, decl.name)] = parameterFlags(decl)
                    varargParameters[qualify(moduleScope.namespace, decl.name)] = vararg
                }
                is LetDecl      -> buildLet(decl)
                is ExposeDecl   -> Unit
                else            -> Unit
            }
        }

        enums.values.forEach { enum ->
            enum.cases.forEach { case ->
                globalEnv.define(case.name, ValueInfo(case.scheme))
            }
        }
        objects.values.forEach { obj ->
            if (classes[obj.name] == null) {
                globalEnv.define(obj.name, ValueInfo(Scheme(emptyList(), emptyList(), TConst(obj.name))))
            }
        }
        classes.values.forEach { cls ->
            cls.constructor?.let { globalEnv.define(cls.name, ValueInfo(it)) }
        }
        effects.values.forEach { effect ->
            effect.operations.values.forEach { operation ->
                globalEnv.define(operation.name, ValueInfo(operation.scheme, effect = effect.name))
            }
        }

        defineBuiltins()
    }

    private fun buildLet(decl: LetDecl) {
        if (decl.pattern != null) {
            patternNames(decl).forEach { name ->
                val variable = fresh.typeVar(1)
                globalEnv.define(name, ValueInfo(Scheme(emptyList(), emptyList(), variable)))
            }
            return
        }
        val type = decl.type?.let { resolve(it, TypeScope(null), RowScope(fresh, null)) } ?: fresh.typeVar(1)
        val scheme = Scheme(emptyList(), emptyList(), type)
        letSchemes[decl.name] = scheme
        globalEnv.define(decl.name, ValueInfo(scheme, isMutable = decl.byHandler != null))
    }

    private fun defineBuiltins() {
        Builtins.all.forEach { builtin -> globalEnv.define(builtin.name, ValueInfo(builtin.scheme(fresh))) }
    }

    private fun defineImportedValues() {
        moduleScope.imports.allValues().forEach { symbol ->
            if (symbol.isExtension)
                return@forEach
            if (globalEnv.lookup(symbol.name) != null)
                return@forEach
            val scheme = importedValueScheme(symbol) ?: importedTypeValueScheme(symbol)
            if (scheme != null) {
                val vararg = varargParameters[qualify(symbol.namespace, symbol.name)] == true
                globalEnv.define(symbol.name, ValueInfo(scheme, vararg = vararg))
            } else {
                val variable = fresh.typeVar(0)
                globalEnv.define(symbol.name, ValueInfo(Scheme(listOf(variable), emptyList(), variable)))
            }
        }
    }

    private fun importedTypeValueScheme(symbol: Symbol): Scheme? {
        classes[symbol.name]?.constructor?.let { return it }
        enums.values.forEach { enum ->
            enum.cases.firstOrNull { it.name == symbol.name }?.let { return it.scheme }
        }
        effects.values.forEach { effect ->
            effect.operations[symbol.name]?.let { return it.scheme }
        }
        exposeSchemes[symbol.name]?.let { return it }
        if (objects.containsKey(symbol.name)) {
            return Scheme(emptyList(), emptyList(), TConst(symbol.name))
        }
        return null
    }

    private fun importedValueScheme(symbol: Symbol): Scheme? {
        if (symbol.kind == SymbolKind.EXTERNAL || symbol.namespace.isEmpty())
            return null
        val module = modules.find(symbol.namespace) ?: return null
        val declarations = module.module.declarations
        declarations.filterIsInstance<FunctionDecl>().firstOrNull { it.name == symbol.name }?.let { decl ->
            return importedFunctionScheme(decl, symbol.namespace)
        }
        declarations.filterIsInstance<EnumDecl>().forEach { enumDecl ->
            val case = enumDecl.cases.firstOrNull { it.name == symbol.name }
            if (case != null) {
                return importedCaseScheme(enumDecl, case)
            }
        }
        declarations.filterIsInstance<LetDecl>().firstOrNull { it.name == symbol.name && it.pattern == null }?.let { decl ->
            val type = decl.type?.let { resolve(it, TypeScope(null), RowScope(fresh, null)) } ?: return null
            return Scheme(emptyList(), emptyList(), type)
        }
        return null
    }

    private fun importedFunctionScheme(decl: FunctionDecl, namespace: String): Scheme {
        val (params, scope) = typeParameters(decl.typeParams)
        byNameParameters[qualify(namespace, decl.name)] = parameterFlags(decl)
        varargParameters[qualify(namespace, decl.name)] = decl.params.lastOrNull()?.isVararg == true
        importedSignatures[decl]?.let { imported ->
            return importedScheme(imported, emptyList(), params)
        }
        val rows = RowScope(fresh, null)
        val receiverType = decl.receiverType?.let { resolve(it, scope, rows) }
        val paramTypes = decl.params.map { resolve(it.type, scope, rows) }
        val resultType = decl.returnType?.let { resolve(it, scope, rows) } ?: fresh.typeVar(1)
        val row = decl.effect?.let { resolveEffect(it, scope, rows) } ?: ClosedRow(emptySet())
        val type = TFun(listOfNotNull(receiverType) + paramTypes, resultType, row)
        markImportedPayloads(type)
        return Scheme(params, rows.variables(), type)
    }

    private fun parameterFlags(decl: FunctionDecl): List<Boolean> =
        (if (decl.receiverType != null) listOf(false) else emptyList()) +
            decl.params.map { it.type is dev.natsu.syntax.ByNeedTypeAST }

    private fun qualify(namespace: String, name: String): String =
        if (namespace.isEmpty()) name else "$namespace#$name"

    private fun importedCaseScheme(decl: EnumDecl, case: CaseDecl): Scheme {
        val (params, scope) = typeParameters(decl.typeParams)
        val rows = RowScope(fresh, null)
        val fieldTypes = case.fields.map { resolve(it.type, scope, rows) }
        val enumType = appliedType(decl.name, params)
        val type = if (fieldTypes.isEmpty()) enumType else TFun(fieldTypes, enumType, ClosedRow(emptySet()))
        return Scheme(params, rows.variables(), type)
    }

    private fun resolve(type: TypeAST, scope: TypeScope, rows: RowScope, expected: Kind = Star): Type =
        TypeResolver(fresh, environment, modules, diagnostics, 0, rows).resolve(type, scope, expected)

    private fun resolveParent(parent: ParentRef, scope: TypeScope, rows: RowScope): Type =
        resolve(NamedTypeAST(parent.name, parent.typeArguments, parent.span), scope, rows)

    private fun typeParameters(params: List<TypeParam>): Pair<List<TVar>, TypeScope> {
        val scope = TypeScope(null)
        val variables = params.map { parameter ->
            val variable = fresh.typeVar(0, kindOf(parameter), parameter.name, rigid = true)
            scope.define(parameter.name, TypeParamInfo(variable))
            variable
        }
        return variables to scope
    }

    private fun appliedType(name: String, params: List<TVar>): Type {
        val kind = environment.find(name)?.kind ?: Star
        return if (params.isEmpty()) TConst(name, kind) else TApp(TConst(name, kind), params)
    }

    private fun kindOf(parameter: TypeParam): Kind =
        if (parameter.kindParams.isEmpty()) Star else Arrow(parameter.kindParams.size)

    private fun paramKinds(params: List<TypeParam>): List<Kind> = params.map { kindOf(it) }

    private fun typeDeclarationName(decl: Decl): String? = when (decl) {
        is ClassDecl  -> decl.name
        is TraitDecl  -> decl.name
        is EnumDecl   -> decl.name
        is EffectDecl -> decl.name
        is ObjectDecl -> if (decl.modifiers.isInline) decl.name else null
        else          -> null
    }

    private fun typeParameters(decl: Decl): List<TypeParam> = when (decl) {
        is ClassDecl  -> decl.typeParams
        is TraitDecl  -> decl.typeParams
        is EnumDecl   -> decl.typeParams
        is EffectDecl -> decl.typeParams
        else          -> emptyList()
    }

    private fun patternNames(decl: LetDecl): List<String> {
        val names = arrayListOf<String>()
        fun collect(pattern: Pattern) {
            when (pattern) {
                is VariablePattern -> names.add(pattern.name)
                is ConstructorPattern -> pattern.arguments.forEach { collect(it) }
                is TuplePattern -> pattern.elements.forEach { collect(it) }
                is OrPattern -> collect(pattern.alternatives.first())
                else                                   -> Unit
            }
        }
        decl.pattern?.let { collect(it) }
        return names
    }
}