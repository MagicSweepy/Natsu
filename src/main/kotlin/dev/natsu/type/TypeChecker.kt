package dev.natsu.type

import dev.natsu.diagnostic.DiagnosticEdit
import dev.natsu.diagnostic.DiagnosticFix
import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.diagnostic.Suggestions
import dev.natsu.scope.Reference
import dev.natsu.syntax.AssignExpr
import dev.natsu.syntax.BinaryExpr
import dev.natsu.syntax.BinaryOperator
import dev.natsu.syntax.BlockExpr
import dev.natsu.syntax.BoolLiteralExpr
import dev.natsu.syntax.CallExpr
import dev.natsu.syntax.CatchExpr
import dev.natsu.syntax.CharLiteralExpr
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.ConstructorPattern
import dev.natsu.syntax.Decl
import dev.natsu.syntax.DeclStatement
import dev.natsu.syntax.EnumDecl
import dev.natsu.syntax.Expr
import dev.natsu.syntax.ExprStatement
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.FieldAccessExpr
import dev.natsu.syntax.FloatLiteralExpr
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.HandleExpr
import dev.natsu.syntax.IfExpr
import dev.natsu.syntax.InfixExpr
import dev.natsu.syntax.IntLiteralExpr
import dev.natsu.syntax.LambdaExpr
import dev.natsu.syntax.LambdaParameter
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.LiteralPattern
import dev.natsu.syntax.MatchExpr
import dev.natsu.syntax.NamedTypeAST
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.ParentRef
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.Span
import dev.natsu.syntax.StringInterpolationPart
import dev.natsu.syntax.StringLiteralExpr
import dev.natsu.syntax.SuperExpr
import dev.natsu.syntax.ThrowExpr
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.TupleExpr
import dev.natsu.syntax.TupleIndexExpr
import dev.natsu.syntax.TuplePattern
import dev.natsu.syntax.UnaryExpr
import dev.natsu.syntax.UnaryOperator
import dev.natsu.syntax.UnitLiteralExpr
import dev.natsu.syntax.VariableExpr
import dev.natsu.syntax.VariablePattern
import dev.natsu.syntax.Visibility
import dev.natsu.syntax.WildcardPattern
import java.util.IdentityHashMap

class TypeChecker(private val universe: TypeUniverse,
                  private val diagnostics: DiagnosticPool,
                  private val fresh: Fresh,
                  private val unifier: Unifier) {
    private val INTEGER_TYPE_NAMES = setOf("Byte", "Short", "Int", "Long")
    private val INTEGER_BINARY_OPERATORS = setOf(
        BinaryOperator.ADD, BinaryOperator.SUBTRACT, BinaryOperator.MULTIPLY, BinaryOperator.DIVIDE,
        BinaryOperator.REMAINDER, BinaryOperator.BIT_AND, BinaryOperator.BIT_OR,
    )
    private val env = universe.globalEnv
    private var level = 0
    private var currentTypes: TypeScope = TypeScope(null)
    private var currentClass: String? = null
    private var currentFunction: String? = null
    private var lambdaDepth = 0
    private var calleePosition = false
    private var stateScopeDepth = 0
    private var resumeScopeDepth = 0
    private val inferred = linkedMapOf<String, Type>()
    private val checkedSignatures = arrayListOf<FunctionSignature>()
    private val checkedRows = IdentityHashMap<FunctionSignature, Row>()
    private val subsumedSignatures = hashSetOf<FunctionSignature>()
    private val pendingRows = arrayListOf<PendingRow>()
    private val expressionTypeMap = IdentityHashMap<Expr, Type>()
    private val lambdaParameterTypeMap = IdentityHashMap<LambdaParameter, Type>()
    private val localFunctionSignatureMap = IdentityHashMap<FunctionDecl, FunctionSignature>()
    private val localExposeParameterMap = IdentityHashMap<ExposeDecl, List<Type>>()
    private val localObjectInfos = linkedMapOf<String, ObjectInfo>()

    val expressionTypes: Map<Expr, Type>
        get() = expressionTypeMap
    val lambdaParameterTypes: Map<LambdaParameter, Type>
        get() = lambdaParameterTypeMap
    val localFunctionSignatures: Map<FunctionDecl, FunctionSignature>
        get() = localFunctionSignatureMap
    val localExposeParameters: Map<ExposeDecl, List<Type>>
        get() = localExposeParameterMap

    private data class PendingRow(val actual: Row, val expected: Row, val span: Span)

    private val memberReferenceList = arrayListOf<Reference>()
    val memberReferences: List<Reference>
        get() = memberReferenceList
    private val extensionSelectionMap = IdentityHashMap<FieldAccessExpr, ExtensionSelection>()
    val extensionSelections: Map<FieldAccessExpr, ExtensionSelection>
        get() = extensionSelectionMap
    private val integerLiteralOverrides = IdentityHashMap<IntLiteralExpr, Type>()
    private val operatorSelectionMap = IdentityHashMap<BinaryExpr, OperatorSelection>()
    val operatorSelections: Map<BinaryExpr, OperatorSelection>
        get() = operatorSelectionMap
    private val infixSelectionMap = IdentityHashMap<InfixExpr, OperatorSelection>()
    val infixSelections: Map<InfixExpr, OperatorSelection>
        get() = infixSelectionMap
    private val varargCallMap = IdentityHashMap<CallExpr, VarargCall>()
    val varargCalls: Map<CallExpr, VarargCall>
        get() = varargCallMap
    private val varargCalleeMap = IdentityHashMap<Expr, Boolean>()

    fun check(): Map<String, Type> {
        checkVarargDeclarations()
        checkTopLevel()
        checkTypeMembers()
        checkEffectRows()
        checkPendingRows()
        markUnthrownPayloads()
        checkAmbiguousRows()
        checkMain()
        collectInferred()
        return inferred
    }

    private fun checkVarargDeclarations() {
        val declarations = universe.moduleScope.module.declarations
        declarations.filterIsInstance<FunctionDecl>().forEach(::validateVarargDeclaration)
        declarations.forEach { decl ->
            val members = when (decl) {
                is ClassDecl  -> decl.members
                is TraitDecl  -> decl.members
                is ObjectDecl -> decl.members
                is EnumDecl   -> decl.members
                else          -> emptyList()
            }
            members.filterIsInstance<FunctionDecl>().forEach(::validateVarargDeclaration)
        }
    }

    private fun validateVarargDeclaration(decl: FunctionDecl) {
        val parameter = decl.params.lastOrNull() ?: return
        if (!parameter.isVararg) return
        val signature = universe.signatureOf(decl) ?: return
        if (listElementType(signature.paramTypes.lastOrNull()) == null) {
            diagnostics.error("Vararg parameter must have type List[T]", parameter.span)
        }
    }

    private fun checkEffectRows() {
        checkedSignatures.forEach { signature ->
            if (signature.decl.effect == null || signature.decl.body == null)
                return@forEach
            if (signature in subsumedSignatures)
                return@forEach
            val bodyRow = checkedRows[signature] ?: return@forEach
            subsumeRow(bodyRow, signature.row, signature.decl.span)
        }
    }

    private fun markUnthrownPayloads() {
        checkedSignatures.forEach { signature ->
            if (signature.decl.effect == null)
                return@forEach
            markInferredPayloadsWildcard(signature.row)
        }
    }

    private fun markInferredPayloadsWildcard(row: Row) {
        TypeOps.rowLabels(row).forEach { label ->
            if (label.name != "exn")
                return@forEach
            label.arguments.forEach { argument ->
                val pruned = TypeOps.prune(argument)
                if (pruned is TVar && pruned.inferred && !pruned.rigid && pruned.binding == null) {
                    pruned.wildcard = true
                }
            }
        }
    }

    private fun checkPendingRows() {
        pendingRows.forEach { pending ->
            val actual = TypeOps.pruneRow(pending.actual)
            if (actual is RowVar || (actual is OpenRow && hasUnboundTail(actual.tail))) {
                diagnostics.error("Ambiguous effect row; add an effect annotation", pending.span)
            } else {
                subsumeRow(pending.actual, pending.expected, pending.span, defer = false)
            }
        }
    }

    private fun hasUnboundTail(row: Row): Boolean = when (val pruned = TypeOps.pruneRow(row)) {
        is RowVar    -> true
        is OpenRow   -> hasUnboundTail(pruned.tail)
        is ClosedRow -> false
    }

    private fun checkAmbiguousRows() {
        checkedSignatures.forEach { signature ->
            if (signature.decl.body == null || signature.decl.effect != null)
                return@forEach
            if (hasAmbiguousRow(checkedRows[signature] ?: signature.row, signature)) {
                diagnostics.error("ambiguous effect row; add an effect annotation", signature.decl.span)
            }
        }
    }

    private fun checkTopLevel() {
        val components = functionComponents()
        val componentOf = IdentityHashMap<FunctionDecl, Int>()
        components.forEachIndexed { index, component ->
            component.forEach { componentOf[it] = index }
        }
        val checked = hashSetOf<Int>()
        universe.moduleScope.module.declarations.forEach { decl ->
            when (decl) {
                is LetDecl      -> checkTopLevelLet(decl)
                is FunctionDecl -> {
                    val index = componentOf[decl] ?: return@forEach
                    if (!checked.add(index))
                        return@forEach
                    components[index].forEach { member ->
                        val signature = universe.signatureOf(member) ?: return@forEach
                        if (!universe.isCached(member))
                            checkFunctionBody(signature, env, 1)
                    }
                    components[index].forEach { member ->
                        val signature = universe.signatureOf(member) ?: return@forEach
                        env.define(member.name, ValueInfo(generalize(signature, 0),
                                                         vararg = member.params.lastOrNull()?.isVararg == true))
                    }
                }
                else            -> Unit
            }
        }
    }

    private fun functionComponents(): List<List<FunctionDecl>> {
        val functions = universe.moduleScope.module.declarations.filterIsInstance<FunctionDecl>()
        val byName = functions.associateBy { it.name }
        val graph = linkedMapOf<FunctionDecl, Set<FunctionDecl>>()
        functions.forEach { decl ->
            val references = linkedSetOf<String>()
            decl.body?.let { collectReferences(it, references) }
            graph[decl] = references.mapNotNull { byName[it] }.toSet()
        }
        return stronglyConnected(functions, graph)
    }

    private fun checkFunctionBody(signature: FunctionSignature, enclosing: TypeEnv, bodyLevel: Int) {
        val body = signature.decl.body ?: return
        val functionEnv = enclosing.child()
        signature.receiverType?.let { type ->
            functionEnv.define("self", ValueInfo(mono(type)))
        }
        signature.paramTypes.forEachIndexed { index, type ->
            functionEnv.define(signature.decl.params[index].name, ValueInfo(mono(type)))
        }
        val previousLevel = level
        val previousTypes = currentTypes
        val previousFunction = currentFunction
        level = bodyLevel
        currentTypes = signature.typeScope
        currentFunction = signature.decl.name
        markExpected(body, signature.resultType)
        val result = infer(body, functionEnv, bodyLevel)
        level = previousLevel
        currentTypes = previousTypes
        currentFunction = previousFunction

        checkedSignatures.add(signature)
        checkedRows[signature] = result.row
        checkType(signature.resultType, result.type, body.span)
        if (signature.decl.effect == null) {
            try {
                unifier.unifyRow(signature.row, result.row)
            } catch (_: RowMismatchException) {
                diagnostics.error("ambiguous effect row; add an effect annotation", signature.decl.span)
            }
        } else if (TypeOps.pruneRow(result.row) is ClosedRow) {
            subsumeRow(result.row, signature.row, signature.decl.span)
            subsumedSignatures.add(signature)
            markInferredPayloadsWildcard(signature.row)
        }
    }

    private fun checkTopLevelLet(decl: LetDecl) {
        if (decl.byHandler != null) {
            diagnostics.error("Mutable state bindings are only allowed inside functions", decl.span)
        }
        decl.pattern?.let { checkIrrefutableLet(it, decl.span) }
        val previousLevel = level
        level = 1
        if (decl.pattern != null) {
            val initializer = decl.initializer
            if (initializer != null) {
                val result = infer(initializer, env, level)
                bindPattern(decl.pattern, result.type, env, level)
            }
        } else {
            val info = env.lookup(decl.name)
            val expected = info?.scheme?.type ?: fresh.typeVar(level)
            val initializer = decl.initializer
            if (initializer != null) {
                markExpected(initializer, expected)
                val result = infer(initializer, env, level)
                if (decl.type != null) {
                    checkType(expected, result.type, initializer.span)
                } else {
                    unifyAt(expected, result.type, initializer.span)
                }
                if (decl.type == null && isValue(initializer)) {
                    env.define(decl.name, ValueInfo(generalizeValue(expected, info?.isMutable ?: false, 0)))
                }
            }
        }
        level = previousLevel
    }

    private fun generalizeValue(type: Type, mutable: Boolean, threshold: Int): Scheme {
        if (mutable)
            return mono(type)
        val typeVars = TypeOps.freeTypeVars(type).filter { !it.rigid && it.level > threshold }
        val rowVars = freeRowVars(type).filter { !it.rigid && it.level > threshold }
        return Scheme(typeVars, rowVars, type)
    }

    private fun checkTypeMembers() {
        universe.moduleScope.module.declarations.forEach { decl ->
            when (decl) {
                is ClassDecl  -> checkClassMembers(decl)
                is ObjectDecl -> checkObjectMembers(decl)
                is TraitDecl  -> checkTraitMembers(decl)
                is EnumDecl   -> checkEnumMembers(decl)
                is ExposeDecl -> checkExposeMembers(decl)
                else          -> Unit
            }
        }
    }


    private fun defineSelfAlias(env: TypeEnv, alias: String?, owner: String, params: List<TVar>) {
        if (alias == null) return
        val type = if (params.isEmpty()) TConst(owner) else TApp(TConst(owner), params)
        env.define(alias, ValueInfo(mono(type)))
    }

    private fun checkClassMembers(decl: ClassDecl) {
        val info = universe.classes[decl.name] ?: return
        if (decl.modifiers.isInline) checkInlineClassShape(decl)
        val memberEnv = env.child()
        defineInheritedMembers(info.parents, memberEnv)
        info.fields.forEach { (name, field) -> memberEnv.define(name, ValueInfo(mono(field.type))) }
        info.methods.forEach { (name, method) ->
            memberEnv.define(name, ValueInfo(memberScheme(method), vararg = method.vararg))
        }
        val previousClass = currentClass
        val previousTypes = currentTypes
        currentClass = decl.name
        currentTypes = typeScopeFor(info.typeParams)
        defineSelfAlias(memberEnv, decl.selfAlias, decl.name, info.typeParams)
        checkClassOpenness(decl, info)
        checkOverrideModifiers(decl.name, decl.members)
        decl.members.forEach { member ->
            when (member) {
                is FunctionDecl -> universe.signatureOf(member)?.let {
                    if (!universe.isCached(member)) checkFunctionBody(it, memberEnv, 1)
                }
                is LetDecl      -> checkMemberLet(member, memberEnv)
                else            -> Unit
            }
        }
        val parentEnv = env.child()
        (info.constructor?.type as? TFun)?.params?.forEachIndexed { index, type ->
            decl.params.getOrNull(index)?.let { parameter ->
                parentEnv.define(parameter.name, ValueInfo(mono(type)))
            }
        }
        decl.parents.forEach { reference ->
            if (universe.classes.containsKey(reference.name.text.substringAfterLast('.'))) {
                checkParentArguments(reference, info.parents, parentEnv)
            } else {
                reference.arguments.forEach { argument -> infer(argument.value, parentEnv, level) }
            }
        }
        checkTraitParents(info.methods, info.parents, decl.span)
        checkAbstractImplementations(decl)
        currentClass = previousClass
        currentTypes = previousTypes
    }

    private fun checkInlineClassShape(decl: ClassDecl) {
        if (decl.typeParams.isNotEmpty()) {
            diagnostics.error("Inline classes cannot declare type parameters", decl.span)
        }
        if (decl.params.size != 1 || !decl.params.single().isField) {
            diagnostics.error("Inline classes must declare exactly one field constructor parameter", decl.span)
        }
        if (decl.parents.isNotEmpty()) {
            diagnostics.error("Inline classes cannot have parent classes or traits", decl.span)
        }
        if (decl.members.any { it is LetDecl }) {
            diagnostics.error("Inline classes cannot declare additional fields", decl.span)
        }
        if (decl.modifiers.isAbstract || decl.modifiers.isOpen) {
            diagnostics.error("Inline classes cannot be abstract or open", decl.span)
        }
    }

    private fun checkObjectMembers(decl: ObjectDecl) {
        val info = universe.objects[decl.name] ?: return
        if (decl.modifiers.isInline) checkInlineObjectShape(decl)
        checkObjectParents(decl, info)
        val memberEnv = env.child()
        defineInheritedMembers(info.parents, memberEnv)
        info.fields.forEach { (name, field) -> memberEnv.define(name, ValueInfo(mono(field.type))) }
        info.methods.forEach { (name, method) ->
            memberEnv.define(name, ValueInfo(memberScheme(method), vararg = method.vararg))
        }
        val previousClass = currentClass
        currentClass = decl.name
        defineSelfAlias(memberEnv, decl.selfAlias, decl.name, emptyList())
        checkOverrideModifiers(decl.name, decl.members)
        decl.members.forEach { member ->
            when (member) {
                is FunctionDecl -> universe.signatureOf(member)?.let {
                    if (!universe.isCached(member)) checkFunctionBody(it, memberEnv, 1)
                }
                is LetDecl      -> checkMemberLet(member, memberEnv)
                else            -> Unit
            }
        }
        checkTraitParents(info.methods, info.parents, decl.span)
        checkObjectAbstractImplementations(decl, info)
        currentClass = previousClass
    }

    private fun checkInlineObjectShape(decl: ObjectDecl) {
        if (decl.parents.isNotEmpty()) {
            diagnostics.error("Inline objects cannot have parent classes or traits", decl.span)
        }
        if (decl.members.any { it is LetDecl }) {
            diagnostics.error("Inline objects cannot have fields; use computed getter methods", decl.span)
        }
        if (universe.classes.containsKey(decl.name) || universe.traits.containsKey(decl.name) ||
            universe.enums.containsKey(decl.name)) {
            diagnostics.error("Inline object '${decl.name}' cannot share its name with a class, trait, or enum", decl.span)
        }
    }

    private fun checkInlineExposeShape(decl: ExposeDecl) {
        if (decl.hasParameterList || decl.params.isNotEmpty()) {
            diagnostics.error("Inline exposes cannot have parameter lists or parameters", decl.span)
        }
        if (decl.typeParams.isNotEmpty()) {
            diagnostics.error("Inline exposes cannot declare type parameters", decl.span)
        }
        if (decl.members.any { it is LetDecl }) {
            diagnostics.error("Inline exposes cannot have fields; use computed getter methods", decl.span)
        }
    }

    private fun isInlineObjectType(type: Type): Boolean =
        TypeOps.prune(type).let { pruned -> pruned is TConst && universe.objects[pruned.name]?.isInline == true }

    private fun isInlineExposeTargetType(type: Type): Boolean {
        val owner = ownerName(type) ?: return false
        return universe.exposes.values.any { expose -> expose.isInline && ownerName(expose.target) == owner }
    }

    private fun checkObjectParents(decl: ObjectDecl, info: ObjectInfo) {
        decl.parents.forEach { reference ->
            val name = reference.name.text.substringAfterLast('.')
            val classInfo = universe.classes[name] ?: return@forEach
            if (!classInfo.isOpen)
                diagnostics.error("Class '${classInfo.name}' is not open and cannot be inherited", reference.span)
            checkParentArguments(reference, info.parents, env)
        }
    }

    private fun checkParentArguments(reference: ParentRef, parents: List<Type>, environment: TypeEnv) {
        val name = reference.name.text.substringAfterLast('.')
        val classInfo = universe.classes[name] ?: return
        val parentType = parents.firstOrNull { ownerName(it) == name }
        val arguments = parentType?.let { argumentsOf(it) } ?: emptyList()
        val constructor = classInfo.constructor ?: return
        val type = TypeOps.prune(
            TypeOps.substitute(constructor.type, parameterMap(classInfo.typeParams, arguments), emptyMap()),
        ) as? TFun ?: return
        if (reference.arguments.size != type.params.size)
            diagnostics.error("Class '${classInfo.name}' expects ${type.params.size} argument(s), found ${reference.arguments.size}",
                              reference.span)
        reference.arguments.forEachIndexed { index, argument ->
            val expected = type.params.getOrNull(index)
            if (expected != null) markExpected(argument.value, expected)
            val value = infer(argument.value, environment, level)
            expected?.let { checkType(it, value.type, argument.value.span) }
        }
    }

    private fun defineInheritedMembers(parents: List<Type>, memberEnv: TypeEnv) {
        parents.forEach { parent ->
            val pruned = TypeOps.prune(parent)
            val name = ownerName(pruned) ?: return@forEach
            val arguments = argumentsOf(pruned)
            universe.classes[name]?.let { info ->
                info.fields.forEach { (fieldName, field) ->
                    if (field.visibility != Visibility.PRIVATE) {
                        val type = TypeOps.substitute(
                            field.type,
                            parameterMap(info.typeParams, arguments),
                            emptyMap())
                        memberEnv.define(fieldName, ValueInfo(mono(type)))
                    }
                }
                info.methods.forEach { (methodName, method) ->
                    if (method.visibility != Visibility.PRIVATE) {
                        memberEnv.define(methodName, ValueInfo(inheritedScheme(method, arguments), vararg = method.vararg))
                    }
                }
                defineInheritedMembers(
                    info.parents.map { TypeOps.substitute(it, parameterMap(info.typeParams, arguments), emptyMap()) },
                    memberEnv)
            }
            universe.traits[name]?.let { info ->
                info.methods.forEach { (methodName, method) ->
                    if (method.visibility != Visibility.PRIVATE) {
                        memberEnv.define(methodName, ValueInfo(inheritedScheme(method, arguments), vararg = method.vararg))
                    }
                }
                defineInheritedMembers(
                    info.parents.map { TypeOps.substitute(it, parameterMap(info.typeParams, arguments), emptyMap()) },
                    memberEnv)
            }
        }
    }

    // Sibling calls must instantiate method type parameters; only owner parameters stay rigid.
    private fun memberScheme(info: MethodInfo): Scheme {
        val variables = info.scheme.typeVars - info.classParams.toSet()
        return Scheme(variables, info.scheme.rowVars, info.scheme.type)
    }

    private fun inheritedScheme(info: MethodInfo, arguments: List<Type>): Scheme {
        val substituted = TypeOps.substitute(info.scheme.type, parameterMap(info.classParams, arguments), emptyMap())
        val variables = info.scheme.typeVars - info.classParams.toSet()
        return Scheme(variables, info.scheme.rowVars, substituted)
    }

    private fun checkObjectAbstractImplementations(decl: ObjectDecl, info: ObjectInfo) {
        val missing = linkedMapOf<String, String>()
        val visited = hashSetOf<String>()
        var current = info.parents.firstNotNullOfOrNull { parent ->
            ownerName(parent)?.takeIf { universe.classes[it] != null }
        }
        while (current != null && visited.add(current)) {
            val classInfo = universe.classes[current] ?: break
            classInfo.methods.forEach { (name, method) ->
                if (!method.hasBody && method.visibility != Visibility.PRIVATE && !missing.containsKey(name)) {
                    missing[name] = current
                }
            }
            current = classInfo.parents.firstNotNullOfOrNull { parent ->
                ownerName(parent)?.takeIf { universe.classes[it] != null }
            }
        }
        missing.forEach { (name, owner) ->
            if (!hasObjectConcreteMethod(info, name)) {
                diagnostics.error("Object '${decl.name}' must implement abstract member '$name' from '$owner'", decl.span)
            }
        }
    }

    private fun hasObjectConcreteMethod(info: ObjectInfo, memberName: String): Boolean {
        info.methods[memberName]?.let { return it.hasBody }
        return info.parents.any { parent ->
            val className = ownerName(parent) ?: return@any false
            hasConcreteMethod(className, memberName)
        }
    }

    private fun checkLocalObjectMembers(decl: ObjectDecl, env: TypeEnv, level: Int) {
        val memberEnv = env.child()
        val classParents = decl.parents.filter { universe.classes.containsKey(it.name.text.substringAfterLast('.')) }
        val parents = classParents.map { reference ->
            universe.resolveType(NamedTypeAST(reference.name, reference.typeArguments, reference.span), currentTypes)
        }
        classParents.forEach { reference ->
            val name = reference.name.text.substringAfterLast('.')
            val classInfo = universe.classes[name] ?: return@forEach
            if (!classInfo.isOpen)
                diagnostics.error("Class '${classInfo.name}' is not open and cannot be inherited", reference.span)
            checkParentArguments(reference, parents, env)
        }
        defineInheritedMembers(parents, memberEnv)
        val fields = linkedMapOf<String, FieldInfo>()
        decl.members.forEach { member ->
            if (member is LetDecl && member.pattern == null) {
                val type = member.type?.let { universe.resolveType(it, currentTypes) } ?: fresh.typeVar(level)
                fields[member.name] = FieldInfo(type, member.modifiers.visibility)
                memberEnv.define(member.name, ValueInfo(mono(type)))
            }
        }
        val signatures = linkedMapOf<String, FunctionSignature>()
        decl.members.forEach { member ->
            if (member is FunctionDecl) {
                val signature = localSignature(member, memberEnv, emptyList(), decl.name, currentTypes, level + 1)
                signatures[member.name] = signature
                localFunctionSignatureMap[member] = signature
                memberEnv.define(member.name, ValueInfo(signature.scheme,
                                                        vararg = member.params.lastOrNull()?.isVararg == true))
            }
        }
        signatures.values.forEach { signature ->
            val parameter = signature.decl.params.lastOrNull()
            if (parameter?.isVararg == true && listElementType(signature.paramTypes.lastOrNull()) == null) {
                diagnostics.error("Vararg parameter must have type List[T]", parameter.span)
            }
        }
        val methods = signatures.mapValues { (name, signature) ->
            val member = decl.members.filterIsInstance<FunctionDecl>().first { it.name == name }
            MethodInfo(emptyList(),
                       signature.scheme,
                       member.modifiers.visibility,
                       member.body != null,
                       member.modifiers.isOpen || member.modifiers.isAbstract,
                       member.modifiers.isOverride,
                       member.modifiers.isOperator,
                       member.modifiers.isInfix,
                       member.params.lastOrNull()?.isVararg == true)
        }
        val info = ObjectInfo(decl.name, fields, methods, parents)
        localObjectInfos[decl.name] = info
        env.define(decl.name, ValueInfo(mono(TConst(decl.name)), objectInfo = info))
        val previousClass = currentClass
        currentClass = decl.name
        checkOverrideModifiers(decl.name, decl.members)
        decl.members.forEach { member ->
            when (member) {
                is LetDecl      -> if (member.pattern == null) checkMemberLet(member, memberEnv)
                is FunctionDecl -> {
                    val previousLambdaDepth = lambdaDepth
                    lambdaDepth++
                    signatures[member.name]?.let { checkFunctionBody(it, memberEnv, level + 1) }
                    lambdaDepth = previousLambdaDepth
                }
                else            -> Unit
            }
        }
        checkObjectAbstractImplementations(decl, info)
        currentClass = previousClass
    }

    private fun checkTraitMembers(decl: TraitDecl) {
        val info = universe.traits[decl.name] ?: return
        val memberEnv = env.child()
        info.methods.forEach { (name, method) ->
            memberEnv.define(name, ValueInfo(memberScheme(method), vararg = method.vararg))
        }
        val previousClass = currentClass
        val previousTypes = currentTypes
        currentClass = decl.name
        currentTypes = typeScopeFor(info.typeParams)
        defineSelfAlias(memberEnv, decl.selfAlias, decl.name, info.typeParams)
        checkOverrideModifiers(decl.name, decl.members)
        decl.members.forEach { member ->
            if (member is FunctionDecl) {
                universe.signatureOf(member)?.let {
                    if (!universe.isCached(member)) checkFunctionBody(it, memberEnv, 1)
                }
            }
        }
        currentClass = previousClass
        currentTypes = previousTypes
    }

    private fun checkEnumMembers(decl: EnumDecl) {
        val info = universe.enums[decl.name] ?: return
        val memberEnv = env.child()
        info.methods.forEach { (name, method) ->
            memberEnv.define(name, ValueInfo(memberScheme(method), vararg = method.vararg))
        }
        val previousClass = currentClass
        val previousTypes = currentTypes
        currentClass = decl.name
        currentTypes = typeScopeFor(info.typeParams)
        defineSelfAlias(memberEnv, decl.selfAlias, decl.name, info.typeParams)
        checkOverrideModifiers(decl.name, decl.members)
        decl.members.forEach { member ->
            if (member is FunctionDecl) {
                universe.signatureOf(member)?.let {
                    if (!universe.isCached(member)) checkFunctionBody(it, memberEnv, 1)
                }
            }
        }
        checkTraitParents(info.methods, info.parents, decl.span)
        currentClass = previousClass
        currentTypes = previousTypes
    }

    private fun checkExposeMembers(decl: ExposeDecl) {
        val exposeInfo = universe.exposes[decl.name] ?: return
        if (decl.modifiers.isInline) checkInlineExposeShape(decl)
        val typeScope = typeScopeFor(exposeInfo.typeParams)
        val memberEnv = env.child()
        decl.params.forEach { parameter ->
            val type = universe.resolveType(parameter.type, typeScope)
            memberEnv.define(parameter.name, ValueInfo(mono(type)))
        }
        val signatures = linkedMapOf<String, FunctionSignature>()
        decl.members.forEach { member ->
            if (member is FunctionDecl) {
                val signature = universe.signatureOf(member) ?: return@forEach
                signatures[member.name] = signature
                memberEnv.define(member.name, ValueInfo(signature.scheme))
            }
        }
        signatures.values.forEach {
            if (!universe.isCached(it.decl)) checkFunctionBody(it, memberEnv, 1)
        }
        checkExposeInterface(exposeInfo, decl.span)
    }

    private fun checkLocalExpose(decl: ExposeDecl, env: TypeEnv, level: Int) {
        val typeScope = TypeScope(currentTypes)
        val typeParams = decl.typeParams.map { parameter ->
            val kind = if (parameter.kindParams.isEmpty()) Star else Arrow(parameter.kindParams.size)
            val variable = fresh.typeVar(level, kind, parameter.name, rigid = true)
            typeScope.define(parameter.name, TypeParamInfo(variable))
            variable
        }
        val paramTypes = decl.params.map { universe.resolveType(it.type, typeScope) }
        val target = universe.resolveType(decl.type, typeScope)
        localExposeParameterMap[decl] = paramTypes
        val valueType = if (decl.params.isNotEmpty() || decl.hasParameterList) {
            TFun(paramTypes, target, ClosedRow(emptySet()))
        } else {
            target
        }
        env.define(decl.name, ValueInfo(Scheme(typeParams, emptyList(), valueType)))

        val memberEnv = env.child()
        decl.params.forEachIndexed { index, parameter ->
            memberEnv.define(parameter.name, ValueInfo(mono(paramTypes[index])))
        }
        val signatures = linkedMapOf<String, FunctionSignature>()
        decl.members.forEach { member ->
            if (member is FunctionDecl) {
                val signature = localSignature(member, memberEnv, typeParams, decl.name, typeScope)
                signatures[member.name] = signature
                localFunctionSignatureMap[member] = signature
                memberEnv.define(member.name, ValueInfo(signature.scheme,
                                                        vararg = member.params.lastOrNull()?.isVararg == true))
            }
        }
        val previousLambdaDepth = lambdaDepth
        lambdaDepth++
        signatures.values.forEach { checkFunctionBody(it, memberEnv, level + 1) }
        lambdaDepth = previousLambdaDepth
        val methods = linkedMapOf<String, MethodInfo>()
        signatures.forEach { (name, signature) ->
            val method = decl.members.filterIsInstance<FunctionDecl>().first { it.name == name }
            methods[name] = MethodInfo(
                typeParams, signature.scheme, method.modifiers.visibility, method.body != null,
                isOperator = method.modifiers.isOperator,
                isInfix = method.modifiers.isInfix,
                vararg = method.params.lastOrNull()?.isVararg == true)
        }
        checkExposeInterface(ExposeInfo(decl.name, typeParams, paramTypes, target, methods), decl.span)
    }

    private fun checkExposeInterface(info: ExposeInfo, span: Span) {
        val target = TypeOps.prune(info.target)
        val traitName = traitNameOf(target) ?: return
        val arguments = argumentsOf(target)
        val trait = universe.traits[traitName]
        if (trait == null) {
            diagnostics.error("Expose target '$traitName' is not a trait", span)
            return
        }
        if (arguments.size != trait.typeParams.size) {
            diagnostics.error("Trait '$traitName' expects ${trait.typeParams.size} type argument(s), found ${arguments.size}", span)
            return
        }
        trait.methods.forEach { (methodName, expected) ->
            val actual = info.methods[methodName]
            if (actual == null) {
                diagnostics.error("Missing member '$methodName' for trait '$traitName'", span)
                return@forEach
            }
            checkMethodConformance(expected, actual, trait, arguments, span)
        }
        info.methods.keys.forEach { methodName ->
            if (trait.methods[methodName] == null) {
                diagnostics.error("Member '$methodName' is not part of trait '$traitName'", span)
            }
        }
    }

    private fun checkTraitParents(methods: Map<String, MethodInfo>,
                                  parents: List<Type>,
                                  span: Span) {
        parents.forEach { parent ->
            val traitName = traitNameOf(TypeOps.prune(parent)) ?: return@forEach
            val trait = universe.traits[traitName] ?: return@forEach
            val arguments = argumentsOf(TypeOps.prune(parent))
            if (arguments.size != trait.typeParams.size)
                return@forEach
            trait.methods.forEach { (methodName, expected) ->
                val actual = methods[methodName] ?: inheritedMethod(currentClass, methodName)
                if (actual == null) {
                    if (!expected.hasBody) {
                        diagnostics.error("Missing member '$methodName' for trait '$traitName'", span)
                    }
                } else {
                    checkMethodConformance(expected, actual, trait, arguments, span)
                }
            }
        }
    }

    private fun inheritedMethod(className: String?, memberName: String): MethodInfo? {
        var current = className ?: return null
        val visited = hashSetOf<String>()
        while (visited.add(current)) {
            val info = universe.classes[current] ?: return null
            info.parents.forEach { parent ->
                val parentName = ownerName(parent) ?: return@forEach
                universe.classes[parentName]?.methods?.get(memberName)?.takeIf { it.hasBody }?.let { return it }
                universe.traits[parentName]?.methods?.get(memberName)?.takeIf { it.hasBody }?.let { return it }
            }
            current = info.parents.firstNotNullOfOrNull { parent ->
                ownerName(parent)?.takeIf { universe.classes[it] != null }
            } ?: return null
        }
        return null
    }

    private data class InheritedMethod(val info: MethodInfo, val owner: String, val isTrait: Boolean)

    private fun checkClassOpenness(decl: ClassDecl, info: ClassInfo) {
        info.parents.forEach { parent ->
            val parentName = ownerName(parent) ?: return@forEach
            val parentInfo = universe.classes[parentName] ?: return@forEach
            if (!parentInfo.isOpen)
                diagnostics.error("Class '${parentInfo.name}' is not open and cannot be inherited", decl.span)
        }
    }

    private fun checkOverrideModifiers(owner: String, members: List<Decl>) {
        members.filterIsInstance<FunctionDecl>().forEach { member ->
            val inherited = inheritedMethodForOverride(owner, member.name)
            when {
                member.modifiers.isOverride && inherited == null ->
                    diagnostics.error("Member '${member.name}' overrides nothing", member.span)
                member.modifiers.isOverride && inherited != null && !inherited.info.isOpen ->
                    diagnostics.error("Member '${member.name}' cannot override final member of '${inherited.owner}'", member.span)
                !member.modifiers.isOverride && inherited != null && inherited.info.isOpen ->
                    diagnostics.error("Member '${member.name}' hides an inheritable member of '${inherited.owner}'; add 'override'", member.span)
                !member.modifiers.isOverride && inherited != null && !inherited.info.isOpen ->
                    diagnostics.error("Member '${member.name}' hides final member of '${inherited.owner}'", member.span)
            }
            if (member.modifiers.isOverride && inherited != null && inherited.info.isOpen) {
                checkOverrideVisibility(member, inherited)
                if (!inherited.isTrait) {
                    val expected = inheritedMethodType(owner, member.name)
                    val actual = universe.signatureOf(member)?.type
                    if (expected != null && actual != null)
                        checkType(expected, actual, member.span)
                }
            }
        }
    }

    private fun checkOverrideVisibility(member: FunctionDecl, inherited: InheritedMethod) {
        val target = inherited.info.visibility
        val actual = member.modifiers.visibility
        if (widensVisibility(actual, target))
            return
        diagnostics.error("Member '${member.name}' cannot change visibility from '${visibilityText(target)}' to '${visibilityText(actual)}'",
                          member.span)
    }

    private fun widensVisibility(actual: Visibility, target: Visibility): Boolean = when {
        actual == target                                              -> true
        actual == Visibility.PUBLIC                                   -> true
        actual == Visibility.INTERNAL && target == Visibility.PACKAGE -> true
        else                                                          -> false
    }

    private fun visibilityText(visibility: Visibility): String = when (visibility) {
        Visibility.PUBLIC    -> "public"
        Visibility.PRIVATE   -> "private"
        Visibility.PROTECTED -> "protected"
        Visibility.PACKAGE   -> "package"
        Visibility.INTERNAL  -> "internal"
    }

    private fun inheritedMethodForOverride(owner: String, memberName: String): InheritedMethod? {
        val visited = hashSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.add(owner)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            val parents = parentsOf(current)
            parents.forEach { parent ->
                val name = ownerName(parent) ?: return@forEach
                universe.classes[name]?.methods?.get(memberName)
                    ?.takeIf { it.visibility != Visibility.PRIVATE }
                    ?.let { return InheritedMethod(it, name, false) }
            }
            parents.forEach { parent ->
                val name = ownerName(parent) ?: return@forEach
                universe.traits[name]?.methods?.get(memberName)
                    ?.takeIf { it.visibility != Visibility.PRIVATE }
                    ?.let { return InheritedMethod(it, name, true) }
            }
            parents.forEach { parent -> ownerName(parent)?.let { queue.add(it) } }
        }
        return null
    }

    private fun inheritedMethodType(owner: String, memberName: String, ownerArguments: List<Type>? = null): Type? {
        val parameters = typeParametersOf(owner)
        val arguments = ownerArguments ?: parameters
        parentsOf(owner).forEach { parent ->
            val substituted = TypeOps.substitute(parent, parameterMap(parameters, arguments), emptyMap())
            val name = typeNameOf(substituted) ?: return@forEach
            val parentArguments = argumentsOf(substituted)
            universe.classes[name]?.methods?.get(memberName)?.let { method ->
                return TypeOps.substitute(method.scheme.type,
                                          parameterMap(universe.classes[name]!!.typeParams, parentArguments),
                                          emptyMap())
            }
            if (universe.classes[name] != null) {
                inheritedMethodType(name, memberName, parentArguments)?.let { return it }
            }
        }
        return null
    }

    private fun checkAbstractImplementations(decl: ClassDecl) {
        if (decl.modifiers.isAbstract)
            return
        val missing = linkedMapOf<String, String>()
        val visited = hashSetOf<String>()
        var current: String? = decl.name
        while (true) {
            val owner = current ?: break
            if (!visited.add(owner))
                break
            val info = universe.classes[owner] ?: break
            info.methods.forEach { (name, method) ->
                if (!method.hasBody && method.visibility != Visibility.PRIVATE && !missing.containsKey(name)) {
                    missing[name] = owner
                }
            }
            current = info.parents.firstNotNullOfOrNull { parent ->
                ownerName(parent)?.takeIf { universe.classes[it] != null }
            }
        }
        missing.forEach { (name, owner) ->
            if (!hasConcreteMethod(decl.name, name)) {
                diagnostics.error("Class '${decl.name}' must implement abstract member '$name' from '$owner'", decl.span)
            }
        }
    }

    private fun hasConcreteMethod(className: String, memberName: String): Boolean {
        val visited = hashSetOf<String>()
        var current: String? = className
        while (current != null && visited.add(current)) {
            val info = universe.classes[current] ?: return false
            info.methods[memberName]?.let { return it.hasBody }
            current = info.parents.firstNotNullOfOrNull { parent ->
                ownerName(parent)?.takeIf { universe.classes[it] != null }
            }
        }
        return false
    }

    private fun parentsOf(owner: String): List<Type> {
        localObjectInfos[owner]?.let { return it.parents }
        universe.classes[owner]?.let { return it.parents }
        universe.traits[owner]?.let { return it.parents }
        universe.enums[owner]?.let { return it.parents }
        universe.objects[owner]?.let { return it.parents }
        return emptyList()
    }

    private fun typeParametersOf(owner: String): List<TVar> {
        universe.classes[owner]?.let { return it.typeParams }
        universe.traits[owner]?.let { return it.typeParams }
        universe.enums[owner]?.let { return it.typeParams }
        return emptyList()
    }

    private fun checkMethodConformance(expected: MethodInfo,
                                       actual: MethodInfo,
                                       trait: TraitInfo,
                                       arguments: List<Type>,
                                       span: Span) {
        val expectedType = TypeOps.substitute(expected.scheme.type, parameterMap(trait.typeParams, arguments), emptyMap())
        val expectedVars = expected.scheme.typeVars - trait.typeParams.toSet()
        val actualVars = actual.scheme.typeVars - actual.classParams.toSet()
        val expectedInstance = instantiate(Scheme(expectedVars, expected.scheme.rowVars, expectedType), level)
        val actualInstance = instantiate(Scheme(actualVars, actual.scheme.rowVars, actual.scheme.type), level)
        checkType(expectedInstance, actualInstance, span)
    }

    private fun traitNameOf(type: Type): String? = when (type) {
        is TConst -> type.name
        is TApp   -> (TypeOps.prune(type.const) as? TConst)?.name
        else      -> null
    }

    private fun argumentsOf(type: Type): List<Type> = when (type) {
        is TApp  -> type.args
        is TConst -> emptyList()
        else     -> emptyList()
    }

    private fun checkMemberLet(decl: LetDecl, memberEnv: TypeEnv) {
        val initializer = decl.initializer ?: return
        val annotation = decl.type?.let { universe.resolveType(it, currentTypes) }
        val expected = annotation
            ?: memberEnv.lookupLocal(decl.name)?.scheme?.type
            ?: fresh.typeVar(level)
        markExpected(initializer, expected)
        val result = infer(initializer, memberEnv, level)
        if (annotation != null) {
            checkType(expected, result.type, initializer.span)
        } else {
            unifyAt(expected, result.type, initializer.span)
        }
        memberEnv.define(decl.name, ValueInfo(mono(expected),
                                              isMutable = decl.byHandler != null,
                                              isState = decl.byHandler != null,
                                              stateDepth = lambdaDepth))
    }

    private fun checkMain() {
        val main = universe.moduleScope.module.declarations.filterIsInstance<FunctionDecl>()
            .firstOrNull { it.name == "main" } ?: return
        val signature = universe.signatureOf(main) ?: return
        val row = TypeOps.pruneRow(signature.row)
        val labels = TypeOps.rowLabels(row)
        val extra = labels.filter { it.name != "io" }
        extra.forEach { label ->
            diagnostics.error("unhandled effect '${labelText(label)}' in main", main.span)
        }
        if (row is RowVar || row is OpenRow) {
            diagnostics.error("ambiguous effect row; add an annotation to main", main.span)
        }
    }

    private fun collectInferred() {
        universe.moduleScope.module.declarations.forEach { decl ->
            when (decl) {
                is FunctionDecl -> env.lookup(decl.name)?.let { inferred[decl.name] = it.scheme.type }
                is LetDecl      -> if (decl.pattern == null) {
                    env.lookup(decl.name)?.let { inferred[decl.name] = it.scheme.type }
                }
                else            -> Unit
            }
        }
    }

    private fun infer(expression: Expr, env: TypeEnv, level: Int, allowExtension: Boolean = false,
                      expected: Type? = null): Inferred {
        val result = inferExpression(expression, env, level, allowExtension, expected)
        expressionTypeMap[expression] = result.type
        return result
    }

    private fun inferExpression(expression: Expr, env: TypeEnv, level: Int, allowExtension: Boolean,
                                expected: Type?): Inferred = when (expression) {
        is IntLiteralExpr    -> inferIntLiteral(expression, expected)
        is FloatLiteralExpr  -> Inferred(TConst("Double"), emptyRow())
        is BoolLiteralExpr   -> Inferred(TConst("Bool"), emptyRow())
        is CharLiteralExpr   -> Inferred(TConst("Char"), emptyRow())
        is UnitLiteralExpr   -> Inferred(TConst("Unit"), emptyRow())
        is StringLiteralExpr -> inferString(expression, env, level)
        is VariableExpr      -> inferVariable(expression, env, level)
        is SuperExpr         -> inferSuper(expression)
        is FieldAccessExpr   -> inferFieldAccess(expression, env, level, allowExtension)
        is CallExpr          -> inferCall(expression, env, level)
        is UnaryExpr         -> inferUnary(expression, env, level)
        is BinaryExpr        -> inferBinary(expression, env, level)
        is InfixExpr         -> inferInfix(expression, env, level)
        is AssignExpr        -> inferAssign(expression, env, level)
        is BlockExpr         -> inferBlock(expression, env, level)
        is IfExpr            -> inferIf(expression, env, level)
        is LambdaExpr        -> inferLambda(expression, env, level, expected)
        is HandleExpr        -> inferHandle(expression, env, level)
        is ThrowExpr         -> inferThrow(expression, env, level)
        is CatchExpr         -> inferCatch(expression, env, level)
        is MatchExpr         -> inferMatch(expression, env, level)
        is TupleExpr         -> {
            val elements = expression.elements.map { infer(it, env, level) }
            Inferred(TTuple(elements.map { it.type }), combineRows(elements.map { it.row }))
        }
        is TupleIndexExpr    -> inferTupleIndex(expression, env, level)
    }

    private fun inferIntLiteral(expression: IntLiteralExpr, expected: Type? = null): Inferred {
        val value = expression.value
        if (value == null) {
            diagnostics.error("Integer literal is out of range for Long", expression.span)
            return Inferred(TConst("Int"), emptyRow())
        }
        integerLiteralOverrides[expression]?.let { return Inferred(it, emptyRow()) }
        integerTypeName(expected)?.let { name ->
            if (integerFits(name, value)) return Inferred(TConst(name), emptyRow())
        }
        val name = if (integerFits("Int", value)) "Int" else "Long"
        return Inferred(TConst(name), emptyRow())
    }

    private fun markExpected(expression: Expr, expected: Type?) {
        val type = expected?.let { TypeOps.prune(it) } ?: return
        when (expression) {
            is IfExpr -> {
                markExpected(expression.thenBranch, type)
                expression.elseBranch?.let { markExpected(it, type) }
                return
            }
            is MatchExpr -> {
                expression.branches.forEach { markExpected(it.body, type) }
                return
            }
            is BlockExpr -> {
                val last = expression.statements.lastOrNull()
                if (last is ExprStatement) markExpected(last.expression, type)
                return
            }
            is TupleExpr -> if (type is TTuple && expression.elements.size == type.elements.size) {
                expression.elements.forEachIndexed { index, element -> markExpected(element, type.elements[index]) }
                return
            }
            is LambdaExpr -> if (type is TFun) {
                markLambdaExpected(expression, type)
                return
            }
            else -> Unit
        }
        val name = integerTypeName(type) ?: return
        when (expression) {
            is IntLiteralExpr -> if (integerFits(name, expression.value)) {
                integerLiteralOverrides[expression] = TConst(name)
            }
            is UnaryExpr -> {
                if ((expression.operator == UnaryOperator.NEGATE || expression.operator == UnaryOperator.POSITIVE) &&
                    expression.operand is IntLiteralExpr
                ) {
                    val value = expression.operand.value
                    if (value != null && integerFits(name, if (expression.operator == UnaryOperator.NEGATE) -value else value))
                        integerLiteralOverrides[expression.operand] = TConst(name)
                } else if (expression.operator == UnaryOperator.NEGATE || expression.operator == UnaryOperator.POSITIVE) {
                    markExpected(expression.operand, type)
                }
            }
            is BinaryExpr -> if (expression.operator in INTEGER_BINARY_OPERATORS) {
                markExpected(expression.left, type)
                markExpected(expression.right, type)
            }
            else -> Unit
        }
    }

    private fun markLambdaExpected(lambda: LambdaExpr, expected: TFun) {
        if (!lambda.implicitParams) {
            lambda.params.forEachIndexed { index, parameter ->
                if (parameter.type == null && index < expected.params.size) {
                    lambdaParameterTypeMap[parameter] = expected.params[index]
                }
            }
        }
        markExpected(lambda.body, expected.result)
    }

    private fun integerTypeName(type: Type?): String? {
        val pruned = type?.let { TypeOps.prune(it) } ?: return null
        val name = when (pruned) {
            is TConst -> pruned.name
            is TApp -> (TypeOps.prune(pruned.const) as? TConst)?.name
            else -> null
        }
        return name?.takeIf { it in INTEGER_TYPE_NAMES }
    }

    private fun integerRange(name: String): LongRange = when (name) {
        "Byte" -> Byte.MIN_VALUE.toLong()..Byte.MAX_VALUE.toLong()
        "Short" -> Short.MIN_VALUE.toLong()..Short.MAX_VALUE.toLong()
        "Int" -> Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()
        else -> Long.MIN_VALUE..Long.MAX_VALUE
    }

    private fun integerFits(name: String, value: Long?): Boolean
        = value != null && value in integerRange(name)

    private fun isIntegerLiteralLike(expression: Expr): Boolean = when (expression) {
        is IntLiteralExpr -> true
        is UnaryExpr -> (expression.operator == UnaryOperator.NEGATE || expression.operator == UnaryOperator.POSITIVE) &&
            isIntegerLiteralLike(expression.operand)
        else -> false
    }

    private fun integerLiteralDefaultType(expression: Expr): String? = when (expression) {
        is IntLiteralExpr -> expression.value?.let { if (integerFits("Int", it)) "Int" else "Long" }
        is UnaryExpr -> when (expression.operator) {
            UnaryOperator.NEGATE -> {
                val operand = expression.operand
                if (operand is IntLiteralExpr) {
                    operand.value?.let { if (integerFits("Int", -it)) "Int" else "Long" }
                } else {
                    null
                }
            }
            UnaryOperator.POSITIVE -> integerLiteralDefaultType(expression.operand)
            UnaryOperator.NOT      -> null
        }
        else -> null
    }

    private fun hasIntegerLiteralOverride(expression: Expr): Boolean = when (expression) {
        is IntLiteralExpr -> integerLiteralOverrides.containsKey(expression)
        is UnaryExpr -> hasIntegerLiteralOverride(expression.operand)
        else -> false
    }

    private fun inferVariable(expression: VariableExpr, env: TypeEnv, level: Int): Inferred {
        val info = env.lookup(expression.name)
        if (info == null) {
            val fixes = Suggestions.nearest(expression.name, env.visibleNames()).map { candidate ->
                DiagnosticFix(
                    "Replace '${expression.name}' with '$candidate'",
                    listOf(DiagnosticEdit(expression.span, candidate)),
                )
            }
            diagnostics.error(
                "Unknown value '${expression.name}'",
                expression.span,
                code = "unknown-name",
                fixes = fixes,
            )
            return Inferred(fresh.typeVar(level), emptyRow())
        }
        if (info.isResume) {
            when {
                !calleePosition                -> diagnostics.error("resume can only be used as a direct call", expression.span)
                lambdaDepth > info.resumeDepth -> diagnostics.error("resume escapes its handler", expression.span)
            }
        }
        if (info.isState && lambdaDepth > info.stateDepth) {
            diagnostics.error("State binding '${expression.name}' escapes its enclosing scope", expression.span)
        }
        if (info.isLocalFunction && (info.capturesStateScope || info.capturesResumeScope)) {
            when {
                lambdaDepth > 0 -> diagnostics.error("Local function '${expression.name}' captures state or resume into a lambda", expression.span)
                !calleePosition -> diagnostics.error("Local function '${expression.name}' capturing state or resume escapes", expression.span)
            }
        }
        return Inferred(instantiate(info.scheme, level), emptyRow())
    }

    private fun inferSuper(expression: SuperExpr): Inferred {
        diagnostics.error("Super is only valid as the receiver of a member access", expression.span)
        return Inferred(fresh.typeVar(level), emptyRow())
    }

    private fun inferFieldAccess(expression: FieldAccessExpr, env: TypeEnv, level: Int, allowExtension: Boolean = false): Inferred {
        val qualified = universe.moduleScope.qualifiedAccess[expression]
        if (qualified != null) {
            val scheme = universe.moduleValue(qualified.namespace, qualified.name)
            val type = if (scheme != null) instantiate(scheme, level) else fresh.typeVar(level)
            return Inferred(type, emptyRow())
        }
        val receiver = expression.receiver
        if (receiver is SuperExpr) {
            val type = superMemberType(receiver.traitName, expression.name, expression.span)
            if (superMethodVararg(receiver.traitName, expression.name)) varargCalleeMap[expression] = true
            return Inferred(type, emptyRow())
        }
        if (receiver is VariableExpr) {
            val localObject = env.lookup(receiver.name)?.objectInfo
            if (localObject != null) {
                infer(receiver, env, level)
                val result = staticObjectMember(localObject, expression.name, expression.span)
                if (objectMethodVararg(localObject, expression.name)) varargCalleeMap[expression] = true
                return result
            }
            val objectInfo = universe.objects[receiver.name]
            val shadowed = env !== universe.globalEnv && env.lookupLocal(receiver.name) != null
            if (objectInfo != null && !shadowed) {
                infer(receiver, env, level)
                val result = staticObjectMember(objectInfo, expression.name, expression.span)
                if (objectMethodVararg(objectInfo, expression.name)) varargCalleeMap[expression] = true
                return result
            }
        }

        val target = infer(receiver, env, level)
        if (isNothing(target.type))
            return Inferred(TConst("Nothing"), target.row)
        val member = memberType(target.type, expression.name, level, expression.span)
        val owner = ownerName(target.type)
        val memberName = memberSpan(expression.span, expression.name)
        if (member == null) {
            if (allowExtension) {
                inferExtensionAccess(expression, target, level)?.let { return it }
            }
            diagnostics.error(
                "Type ${TypePrinter.print(target.type)} has no member '${expression.name}'",
                memberName,
                code = "unknown-member",
                fixes = memberFixes(owner, expression.name, memberName),
            )
            return Inferred(fresh.typeVar(level), target.row)
        }
        owner?.let { owner ->
            universe.memberSymbol(owner, expression.name)?.let { symbol ->
                memberReferenceList.add(Reference(universe.moduleScope.file, memberName, symbol))
            }
        }
        if (methodVarargForType(target.type, expression.name) == true) varargCalleeMap[expression] = true
        return Inferred(member, target.row)
    }

    private fun inferExtensionAccess(expression: FieldAccessExpr, receiver: Inferred, level: Int): Inferred? {
        val candidates = universe.visibleExtensions(expression.name)
        if (candidates.isEmpty())
            return null
        val memberName = memberSpan(expression.span, expression.name)
        if (candidates.size > 1) {
            diagnostics.error("Ambiguous extension '${expression.name}'", memberName, code = "ambiguous-extension")
        }
        val candidate = candidates.first()
        val function = instantiate(candidate.scheme, level) as? TFun
        if (function == null) {
            diagnostics.error("Extension '${expression.name}' is not a function", memberName)
            return null
        }
        val receiverType = function.params.firstOrNull()
        if (receiverType == null) {
            diagnostics.error("Extension '${expression.name}' has no receiver", memberName)
            return null
        }
        unifyAt(receiverType, receiver.type, expression.receiver.span)
        val bound = TFun(function.params.drop(1), function.result, function.row)
        extensionSelectionMap[expression] = ExtensionSelection(candidate.symbol, function)
        memberReferenceList.add(Reference(universe.moduleScope.file, memberName, candidate.symbol))
        return Inferred(bound, receiver.row)
    }

    private fun staticObjectMember(info: ObjectInfo, name: String, span: Span): Inferred {
        info.fields[name]?.let { field ->
            checkMemberVisibility(field.visibility, info.name, name, span)
            return Inferred(field.type, emptyRow())
        }
        info.methods[name]?.let { method ->
            checkMemberVisibility(method.visibility, info.name, name, span)
            return Inferred(instantiateMethod(method, emptyList(), level), emptyRow())
        }
        val parent = info.parents.firstNotNullOfOrNull { parent ->
            val parentType = TypeOps.prune(parent)
            memberType(parentType, name, level, span)
        }
        if (parent == null) {
            val memberName = memberSpan(span, name)
            diagnostics.error(
                "Object ${info.name} has no member '$name'",
                memberName,
                code = "unknown-member",
                fixes = memberFixes(info.name, name, memberName),
            )
            return Inferred(fresh.typeVar(level), emptyRow())
        }
        return Inferred(parent, emptyRow())
    }

    private fun inferCall(expression: CallExpr, env: TypeEnv, level: Int): Inferred {
        val callee = expression.callee
        if (callee is VariableExpr && universe.classes[callee.name]?.isAbstract == true) {
            diagnostics.error("Cannot instantiate abstract class '${callee.name}'", expression.span)
        }
        val selfCall = callee is VariableExpr && callee.name == currentFunction
        val previousCallee = calleePosition
        if (callee is VariableExpr)
            calleePosition = true
        val calleeType = infer(callee, env, level, allowExtension = callee is FieldAccessExpr)
        calleePosition = previousCallee
        if (isNothing(calleeType.type)) {
            val rows = arrayListOf(calleeType.row)
            expression.arguments.forEach { rows.add(infer(it.value, env, level).row) }
            return Inferred(TConst("Nothing"), combineRows(rows))
        }
        val signature = functionType(calleeType.type, expression.arguments.size, expression.span)
        val vararg = when (callee) {
            is VariableExpr  -> env.lookup(callee.name)?.vararg == true
            is FieldAccessExpr -> varargCalleeMap[callee] == true
            else              -> false
        }
        val listType = signature.params.lastOrNull()
        val elementType = if (vararg) listElementType(listType) else null
        val fixedCount = if (elementType != null && listType != null) {
            varargCallMap[expression] = VarargCall(signature.params.size - 1, elementType, listType)
            signature.params.size - 1
        } else {
            -1
        }
        if (fixedCount >= 0) {
            if (expression.arguments.any { it.name != null }) {
                diagnostics.error("Named arguments are not supported for vararg calls", expression.span)
            }
            if (expression.arguments.size < fixedCount) {
                diagnostics.error("Expected at least $fixedCount argument(s), found ${expression.arguments.size}",
                                  expression.span)
            }
        } else if (expression.arguments.size != signature.params.size) {
            diagnostics.error("Expected ${signature.params.size} argument(s), found ${expression.arguments.size}", expression.span)
        }
        val rows = arrayListOf(calleeType.row)
        if (!selfCall) {
            rows.add(signature.row)
        }
        expression.arguments.forEachIndexed { index, argument ->
            val expected = if (fixedCount >= 0) {
                if (index < fixedCount) signature.params[index] else elementType
            } else {
                signature.params.getOrNull(index)
            }
            if (expected != null) markExpected(argument.value, expected)
            val value = infer(argument.value, env, level, expected = expected)
            rows.add(value.row)
            expected?.let { checkType(it, value.type, argument.value.span) }
        }
        return Inferred(signature.result, combineRows(rows))
    }

    private fun listElementType(type: Type?): Type? {
        val applied = type?.let { TypeOps.prune(it) } as? TApp ?: return null
        val head = TypeOps.prune(applied.const) as? TConst ?: return null
        if (head.name != "List" || applied.args.size != 1) return null
        if (universe.enums["List"]?.namespace != "natsu.collection") return null
        return applied.args[0]
    }

    private fun functionType(type: Type, arity: Int, span: Span): TFun {
        val pruned = TypeOps.prune(type)
        if (pruned is TFun)
            return pruned
        if (pruned is TVar) {
            val params = List(arity) { fresh.typeVar(level) }
            val result = fresh.typeVar(level)
            val row = fresh.rowVar(level)
            val function = TFun(params, result, row)
            unifyAt(pruned, function, span)
            return function
        }
        diagnostics.error("Expected a function, found ${TypePrinter.print(pruned)}", span)
        val params = List(arity) { fresh.typeVar(level) }
        return TFun(params, fresh.typeVar(level), fresh.rowVar(level))
    }

    private fun inferUnary(expression: UnaryExpr, env: TypeEnv, level: Int): Inferred {
        val literal = expression.operand
        if (expression.operator == UnaryOperator.NEGATE && literal is IntLiteralExpr &&
            !integerLiteralOverrides.containsKey(literal)
        ) {
            val value = literal.value
            if (value != null && !integerFits("Int", value) && integerFits("Int", -value)) {
                integerLiteralOverrides[literal] = TConst("Int")
            }
        }
        val operand = infer(expression.operand, env, level)
        if (isNothing(operand.type))
            return Inferred(TConst("Nothing"), operand.row)
        val type = TypeOps.prune(operand.type)
        when (expression.operator) {
            UnaryOperator.NOT      -> unifyAt(TConst("Bool"), type, expression.span)
            UnaryOperator.NEGATE   -> checkNumeric(type, expression.span)
            UnaryOperator.POSITIVE -> checkNumeric(type, expression.span)
        }
        return Inferred(type, operand.row)
    }

    private fun inferBinary(expression: BinaryExpr, env: TypeEnv, level: Int): Inferred {
        val leftLiteral = isIntegerLiteralLike(expression.left)
        val rightLiteral = isIntegerLiteralLike(expression.right)
        val left: Inferred
        val right: Inferred
        if (leftLiteral && !rightLiteral) {
            right = infer(expression.right, env, level)
            markExpected(expression.left, right.type)
            left = infer(expression.left, env, level)
        } else if (!leftLiteral && rightLiteral) {
            left = infer(expression.left, env, level)
            markExpected(expression.right, left.type)
            right = infer(expression.right, env, level)
        } else if (leftLiteral && rightLiteral) {
            val leftDefault = integerLiteralDefaultType(expression.left)
            val rightDefault = integerLiteralDefaultType(expression.right)
            if ((leftDefault == "Long" || rightDefault == "Long") &&
                !hasIntegerLiteralOverride(expression.left) && !hasIntegerLiteralOverride(expression.right)
            ) {
                markExpected(expression.left, TConst("Long"))
                markExpected(expression.right, TConst("Long"))
            }
            left = infer(expression.left, env, level)
            right = infer(expression.right, env, level)
        } else {
            left = infer(expression.left, env, level)
            right = infer(expression.right, env, level)
        }
        val row = combineRows(listOf(left.row, right.row))
        if (isNothing(left.type) || isNothing(right.type))
            return Inferred(TConst("Nothing"), row)
        operatorSymbol(expression.operator)?.let { symbol ->
            if (!usesBuiltinOperator(expression.operator, left.type, right.type)) {
                resolveUserOperator(expression, symbol, left, right, level)?.let { return it }
            }
        }
        when (expression.operator) {
            BinaryOperator.AND,
            BinaryOperator.OR            -> {
                unifyAt(TConst("Bool"), left.type, expression.left.span)
                unifyAt(TConst("Bool"), right.type, expression.right.span)
                return Inferred(TConst("Bool"), row)
            }
            BinaryOperator.EQUAL,
            BinaryOperator.NOT_EQUAL     -> {
                if (isInlineObjectType(left.type) || isInlineObjectType(right.type)) {
                    diagnostics.error("Inline object values cannot be compared for equality", expression.span)
                }
                if (isInlineExposeTargetType(left.type) || isInlineExposeTargetType(right.type)) {
                    diagnostics.error("Inline expose targets cannot be compared for equality", expression.span)
                }
                unifyAt(left.type, right.type, expression.span)
                return Inferred(TConst("Bool"), row)
            }
            BinaryOperator.LESS,
            BinaryOperator.LESS_EQUAL,
            BinaryOperator.GREATER,
            BinaryOperator.GREATER_EQUAL -> {
                if (isInlineObjectType(left.type) || isInlineObjectType(right.type)) {
                    diagnostics.error("Inline object values cannot be compared", expression.span)
                }
                if (isInlineExposeTargetType(left.type) || isInlineExposeTargetType(right.type)) {
                    diagnostics.error("Inline expose targets cannot be compared", expression.span)
                }
                unifyAt(left.type, right.type, expression.span)
                return Inferred(TConst("Bool"), row)
            }
            BinaryOperator.ADD           -> {
                unifyAt(left.type, right.type, expression.span)
                val pruned = TypeOps.prune(left.type)
                if (pruned is TConst && pruned.name == "String") {
                    return Inferred(TConst("String"), row)
                }
                checkNumeric(pruned, expression.span)
                return Inferred(left.type, row)
            }
            BinaryOperator.SUBTRACT, BinaryOperator.MULTIPLY, BinaryOperator.DIVIDE,
            BinaryOperator.REMAINDER     -> {
                unifyAt(left.type, right.type, expression.span)
                checkNumeric(TypeOps.prune(left.type), expression.span)
                return Inferred(left.type, row)
            }
            BinaryOperator.BIT_AND,
            BinaryOperator.BIT_OR        -> {
                unifyAt(left.type, right.type, expression.span)
                val pruned = TypeOps.prune(left.type)
                if (pruned !is TConst || pruned.name !in setOf("Int", "Long", "Byte", "Short")) {
                    diagnostics.error("Bitwise operators require an integer type", expression.span)
                }
                return Inferred(left.type, row)
            }
        }
    }

    private fun inferInfix(expression: InfixExpr, env: TypeEnv, level: Int): Inferred {
        val left = infer(expression.left, env, level)
        val right = infer(expression.right, env, level)
        val row = combineRows(listOf(left.row, right.row))
        if (isNothing(left.type) || isNothing(right.type))
            return Inferred(TConst("Nothing"), row)
        val selection = resolveInfix(expression, left, right, level)
        if (selection != null) {
            infixSelectionMap[expression] = selection
            return Inferred(selection.type.result,
                            combineRows(listOf(left.row, right.row, selection.type.row)))
        }
        diagnostics.error(
            "No infix function '${expression.name}' for ${TypePrinter.print(left.type)} and ${TypePrinter.print(right.type)}",
            expression.nameSpan,
        )
        return Inferred(TConst("Nothing"), row)
    }

    private fun resolveInfix(expression: InfixExpr,
                             left: Inferred,
                             right: Inferred,
                             level: Int): OperatorSelection? {
        val member = infixMemberType(left.type, expression.name, right.type, level, expression.span)
        if (member != null) {
            val selection = OperatorSelection(OperatorCallKind.MEMBER, expression.name, null, member)
            recordInfixReference(expression, selection, left.type)
            return selection
        }
        val extensionMatches = universe.visibleExtensions(expression.name)
            .filter { it.symbol.isInfix }
            .mapNotNull { visible ->
                val functionType = instantiate(visible.scheme, level) as? TFun ?: return@mapNotNull null
                if (functionType.params.size != 2) return@mapNotNull null
                if (!unifier.tryUnifyAll(listOf(functionType.params[0] to left.type,
                                                functionType.params[1] to right.type))) {
                    return@mapNotNull null
                }
                OperatorSelection(OperatorCallKind.EXTENSION, expression.name, visible.symbol, functionType)
            }
        if (extensionMatches.isNotEmpty()) {
            if (extensionMatches.size > 1) {
                diagnostics.error(
                    "Ambiguous infix function '${expression.name}' for ${TypePrinter.print(left.type)} and ${TypePrinter.print(right.type)}",
                    expression.span,
                )
            }
            val selected = extensionMatches.first()
            recordInfixReference(expression, selected, left.type)
            return selected
        }
        val topLevelMatches = universe.visibleTopLevelInfix(expression.name)
            .mapNotNull { visible ->
                val functionType = instantiate(visible.scheme, level) as? TFun ?: return@mapNotNull null
                if (functionType.params.size != 2) return@mapNotNull null
                if (!unifier.tryUnifyAll(listOf(functionType.params[0] to left.type,
                                                functionType.params[1] to right.type))) {
                    return@mapNotNull null
                }
                OperatorSelection(OperatorCallKind.TOP_LEVEL, expression.name, visible.symbol, functionType)
            }
        if (topLevelMatches.isNotEmpty()) {
            if (topLevelMatches.size > 1) {
                diagnostics.error(
                    "Ambiguous infix function '${expression.name}' for ${TypePrinter.print(left.type)} and ${TypePrinter.print(right.type)}",
                    expression.span,
                )
            }
            val selected = topLevelMatches.first()
            recordInfixReference(expression, selected, left.type)
            return selected
        }
        return null
    }

    private fun recordInfixReference(expression: InfixExpr,
                                     selection: OperatorSelection,
                                     leftType: Type) {
        val symbol = when (selection.kind) {
            OperatorCallKind.MEMBER -> {
                val owner = when (val pruned = TypeOps.prune(leftType)) {
                    is TConst -> pruned.name
                    is TApp -> ownerName(pruned)
                    else -> null
                }
                owner?.let { universe.memberSymbol(it, expression.name) }
            }
            else -> selection.symbol
        } ?: return
        memberReferenceList.add(Reference(universe.moduleScope.file, expression.nameSpan, symbol))
    }

    private fun operatorSymbol(operator: BinaryOperator): String? = when (operator) {
        BinaryOperator.ADD       -> "+"
        BinaryOperator.SUBTRACT  -> "-"
        BinaryOperator.MULTIPLY  -> "*"
        BinaryOperator.DIVIDE    -> "/"
        BinaryOperator.REMAINDER -> "%"
        else                     -> null
    }

    private fun usesBuiltinOperator(operator: BinaryOperator, leftType: Type, rightType: Type): Boolean {
        val stringAllowed = operator == BinaryOperator.ADD
        return isBuiltinArithmeticOperand(leftType, stringAllowed) &&
            isBuiltinArithmeticOperand(rightType, stringAllowed)
    }

    private fun isBuiltinArithmeticOperand(type: Type, stringAllowed: Boolean): Boolean {
        val pruned = TypeOps.prune(type)
        if (pruned is TVar) return true
        if (pruned !is TConst) return false
        return stringAllowed && pruned.name == "String"
    }

    private fun resolveUserOperator(expression: BinaryExpr,
                                    symbol: String,
                                    left: Inferred,
                                    right: Inferred,
                                    level: Int): Inferred? {
        val member = operatorMemberType(left.type, symbol, right.type, level, expression.span)
        if (member != null) {
            operatorSelectionMap[expression] = OperatorSelection(OperatorCallKind.MEMBER, symbol, null, member)
            return Inferred(member.result, combineRows(listOf(left.row, right.row, member.row)))
        }

        val extensionMatches = universe.visibleExtensions(symbol)
            .filter { it.symbol.isOperator }
            .mapNotNull { visible ->
                val functionType = instantiate(visible.scheme, level) as? TFun ?: return@mapNotNull null
                if (functionType.params.size != 2) return@mapNotNull null
                if (!unifier.tryUnifyAll(listOf(functionType.params[0] to left.type,
                                                functionType.params[1] to right.type))) {
                    return@mapNotNull null
                }
                OperatorSelection(OperatorCallKind.EXTENSION, symbol, visible.symbol, functionType)
            }
        if (extensionMatches.isNotEmpty()) {
            if (extensionMatches.size > 1) {
                diagnostics.error(
                    "Ambiguous operator '$symbol' for ${TypePrinter.print(left.type)} and ${TypePrinter.print(right.type)}",
                    expression.span,
                )
            }
            val selected = extensionMatches.first()
            operatorSelectionMap[expression] = selected
            return Inferred(selected.type.result,
                            combineRows(listOf(left.row, right.row, selected.type.row)))
        }

        val topLevelMatches = universe.visibleTopLevelOperators(symbol)
            .mapNotNull { visible ->
                val functionType = instantiate(visible.scheme, level) as? TFun ?: return@mapNotNull null
                if (functionType.params.size != 2) return@mapNotNull null
                if (!unifier.tryUnifyAll(listOf(functionType.params[0] to left.type,
                                                functionType.params[1] to right.type))) {
                    return@mapNotNull null
                }
                OperatorSelection(OperatorCallKind.TOP_LEVEL, symbol, visible.symbol, functionType)
            }
        if (topLevelMatches.isNotEmpty()) {
            if (topLevelMatches.size > 1) {
                diagnostics.error(
                    "Ambiguous operator '$symbol' for ${TypePrinter.print(left.type)} and ${TypePrinter.print(right.type)}",
                    expression.span,
                )
            }
            val selected = topLevelMatches.first()
            operatorSelectionMap[expression] = selected
            return Inferred(selected.type.result,
                            combineRows(listOf(left.row, right.row, selected.type.row)))
        }
        return null
    }

    private fun checkNumeric(type: Type, span: Span) {
        val pruned = TypeOps.prune(type)
        if (pruned is TVar) {
            unifyAt(TConst("Int"), pruned, span)
            return
        }
        if (pruned !is TConst || pruned.name !in setOf("Byte", "Short", "Int", "Long", "Float", "Double")) {
            diagnostics.error("Expected a numeric type, found ${TypePrinter.print(pruned)}", span)
        }
    }

    private fun inferAssign(expression: AssignExpr, env: TypeEnv, level: Int): Inferred {
        val target = expression.target
        if (target is VariableExpr) {
            env.lookup(target.name)?.let { markExpected(expression.value, it.scheme.type) }
        }
        val value = infer(expression.value, env, level)
        if (target is VariableExpr) {
            val info = env.lookup(target.name)
            if (info == null) {
                diagnostics.error("Unknown value '${target.name}'", target.span)
            } else {
                if (!info.isMutable) {
                    diagnostics.error("Cannot assign to immutable binding '${target.name}'", target.span)
                }
                checkType(info.scheme.type, value.type, expression.span)
            }
        } else {
            diagnostics.error("Assignment target must be a mutable local binding", target.span)
        }
        return Inferred(TConst("Unit"), value.row)
    }

    private fun inferBlock(expression: BlockExpr, outer: TypeEnv, level: Int): Inferred {
        val blockEnv = outer.child()
        val rows = arrayListOf<Row>()
        var result: Type = TConst("Unit")
        val previousStateScope = stateScopeDepth
        val previousResumeScope = resumeScopeDepth
        expression.statements.forEachIndexed { index, statement ->
            val isLast = index == expression.statements.lastIndex
            when (statement) {
                is ExprStatement -> {
                    val value = infer(statement.expression, blockEnv, level)
                    rows.add(value.row)
                    if (!isLast) {
                        checkType(TConst("Unit"), value.type, statement.expression.span)
                    } else {
                        result = value.type
                    }
                }
                is DeclStatement -> {
                    inferLocalDeclaration(statement.declaration, blockEnv, level)?.let { rows.add(it) }
                }
            }
        }
        stateScopeDepth = previousStateScope
        resumeScopeDepth = previousResumeScope
        return Inferred(result, combineRows(rows))
    }

    private fun inferLocalDeclaration(decl: Decl, env: TypeEnv, level: Int): Row?
    {
        return when (decl) {
            is LetDecl      -> {
                if (decl.pattern != null) {
                    val initializer = decl.initializer
                    if (initializer != null) {
                        val value = infer(initializer, env, level)
                        checkIrrefutableLet(decl.pattern, decl.span)
                        bindPattern(decl.pattern, value.type, env, level)
                        return value.row
                    }
                    return null
                } else {
                    val innerLevel = level + 1
                    val annotation = decl.type?.let { universe.resolveType(it, currentTypes) }
                    val expected = annotation ?: fresh.typeVar(innerLevel)
                    val initializer = decl.initializer ?: decl.byHandler?.initial
                    if (initializer != null) {
                        if (annotation != null) markExpected(initializer, annotation)
                        val value = infer(initializer, env, innerLevel)
                        if (annotation != null) {
                            checkType(annotation, value.type, initializer.span)
                        } else {
                            unifyAt(expected, value.type, initializer.span)
                        }
                        val scheme = if (decl.type == null && decl.byHandler == null && isValue(initializer)) {
                            generalizeValue(expected, false, level)
                        } else {
                            mono(expected)
                        }
                        env.define(decl.name, ValueInfo(scheme,
                                                        isMutable = decl.byHandler != null,
                                                        isState = decl.byHandler != null,
                                                        stateDepth = lambdaDepth))
                        if (decl.byHandler != null)
                            stateScopeDepth++
                        value.row
                    } else {
                        env.define(decl.name, ValueInfo(mono(expected),
                                                        isMutable = decl.byHandler != null,
                                                        isState = decl.byHandler != null,
                                                        stateDepth = lambdaDepth))
                        if (decl.byHandler != null)
                            stateScopeDepth++
                        null
                    }
                }
            }

            is FunctionDecl -> {
                val signature = localSignature(decl, env, emptyList(), null, currentTypes, level + 1)
                localFunctionSignatureMap[decl] = signature
                val capturesStateScope = stateScopeDepth > 0
                val capturesResumeScope = resumeScopeDepth > 0
                env.define(decl.name, ValueInfo(signature.scheme,
                                                isLocalFunction = true,
                                                capturesStateScope = capturesStateScope,
                                                capturesResumeScope = capturesResumeScope))
                checkFunctionBody(signature, env, level + 1)
                env.define(decl.name, ValueInfo(generalize(signature, level),
                                                isLocalFunction = true,
                                                capturesStateScope = capturesStateScope,
                                                capturesResumeScope = capturesResumeScope))
                null
            }

            is ObjectDecl   -> {
                checkLocalObjectMembers(decl, env, level)
                null
            }

            is ExposeDecl   -> {
                checkLocalExpose(decl, env, level)
                null
            }

            else            -> null
        }
    }

    private fun typeScopeFor(params: List<TVar>): TypeScope {
        val scope = TypeScope(null)
        params.forEach { variable ->
            variable.name?.let { scope.define(it, TypeParamInfo(variable)) }
        }
        return scope
    }

    private fun localSignature(decl: FunctionDecl,
                               enclosing: TypeEnv,
                               classParams: List<TVar>,
                               owner: String?,
                               parentScope: TypeScope = TypeScope(null),
                               creationLevel: Int = level): FunctionSignature {        val typeScope = TypeScope(parentScope)
        val typeParams = decl.typeParams.map { parameter ->
            val kind = if (parameter.kindParams.isEmpty()) Star else Arrow(parameter.kindParams.size)
            val variable = fresh.typeVar(creationLevel, kind, parameter.name, rigid = true)
            typeScope.define(parameter.name, TypeParamInfo(variable))
            variable
        }
        val rows = RowScope(fresh, null)
        val paramTypes = decl.params.map { universe.resolveType(it.type, typeScope, rows) }
        val resultType = decl.returnType?.let { universe.resolveType(it, typeScope, rows) } ?: fresh.typeVar(creationLevel)
        val row = decl.effect?.let { universe.resolveEffect(it, typeScope, rows) } ?: fresh.rowVar(creationLevel)
        val type = TFun(paramTypes, resultType, row)
        val scheme = Scheme(classParams + typeParams, rows.variables(), type)
        return FunctionSignature(decl, typeParams, classParams, paramTypes, resultType, row, type, scheme, typeScope, owner, true)
    }

    private fun inferIf(expression: IfExpr, env: TypeEnv, level: Int): Inferred {
        val condition = infer(expression.condition, env, level)
        unifyAt(TConst("Bool"), condition.type, expression.condition.span)
        val thenBranch = infer(expression.thenBranch, env, level)
        val elseBranch = expression.elseBranch
        if (elseBranch == null) {
            diagnostics.error("If expressions require an else branch", expression.span)
            return Inferred(thenBranch.type, combineRows(listOf(condition.row, thenBranch.row)))
        }
        val otherwise = infer(elseBranch, env, level)
        val type = joinTypes(thenBranch.type, otherwise.type, expression.span)
        return Inferred(type, combineRows(listOf(condition.row, thenBranch.row, otherwise.row)))
    }

    private fun inferLambda(expression: LambdaExpr, env: TypeEnv, level: Int, expected: Type? = null): Inferred {
        val lambdaEnv = env.child()
        val expectedFunction = expected?.let { TypeOps.prune(it) } as? TFun
        val paramTypes = arrayListOf<Type>()
        if (expression.implicitParams) {
            val expectedParams = expectedFunction?.params
            when {
                expectedParams == null -> {
                    val type = fresh.typeVar(level)
                    paramTypes.add(type)
                    lambdaEnv.define("it", ValueInfo(mono(type)))
                }
                expectedParams.isEmpty() -> Unit
                expectedParams.size == 1 -> {
                    val type = TypeOps.prune(expectedParams[0])
                    paramTypes.add(type)
                    lambdaEnv.define("it", ValueInfo(mono(type)))
                }
                else -> {
                    diagnostics.error(
                        "Trailing lambda with ${expectedParams.size} parameters must declare parameters explicitly",
                        expression.span,
                    )
                    val type = TypeOps.prune(expectedParams[0])
                    paramTypes.add(type)
                    lambdaEnv.define("it", ValueInfo(mono(type)))
                }
            }
        } else {
            expression.params.forEachIndexed { index, parameter ->
                val type = parameter.type?.let { universe.resolveType(it, currentTypes) }
                    ?: lambdaParameterTypeMap[parameter]
                    ?: expectedFunction?.params?.getOrNull(index)?.let { TypeOps.prune(it) }
                    ?: fresh.typeVar(level)
                lambdaParameterTypeMap[parameter] = type
                lambdaEnv.define(parameter.name, ValueInfo(mono(type)))
                paramTypes.add(type)
            }
        }
        lambdaDepth++
        val body = try {
            infer(expression.body, lambdaEnv, level, expected = expectedFunction?.result)
        } finally {
            lambdaDepth--
        }
        return Inferred(TFun(paramTypes, body.type, body.row), emptyRow())
    }

    private fun inferString(expression: StringLiteralExpr, env: TypeEnv, level: Int): Inferred {
        val rows = arrayListOf<Row>()
        expression.parts.forEach { part ->
            if (part is StringInterpolationPart) {
                rows.add(infer(part.expression, env, level).row)
            }
        }
        return Inferred(TConst("String"), combineRows(rows))
    }

    private fun inferTupleIndex(expression: TupleIndexExpr, env: TypeEnv, level: Int): Inferred {
        val receiver = infer(expression.receiver, env, level)
        val pruned = TypeOps.prune(receiver.type)
        if (pruned is TTuple) {
            if (expression.index !in pruned.elements.indices) {
                diagnostics.error("Tuple index ${expression.index} is out of bounds", expression.span)
                return Inferred(fresh.typeVar(level), receiver.row)
            }
            return Inferred(pruned.elements[expression.index], receiver.row)
        }
        diagnostics.error("Expected a tuple, found ${TypePrinter.print(pruned)}", expression.span)
        return Inferred(fresh.typeVar(level), receiver.row)
    }

    private fun inferMatch(expression: MatchExpr, env: TypeEnv, level: Int): Inferred {
        val scrutinee = infer(expression.scrutinee, env, level)
        if (expression.branches.isEmpty()) {
            MatchChecker(universe, diagnostics).check(scrutinee.type, expression)
            return Inferred(fresh.typeVar(level), emptyRow())
        }
        var result: Type? = null
        val rows = arrayListOf(scrutinee.row)
        expression.branches.forEach { branch ->
            val current = result
            val branchEnv = env.child()
            branch.pattern?.let { bindPattern(it, scrutinee.type, branchEnv, level) }
            branch.guard?.let { guard ->
                val condition = infer(guard, branchEnv, level)
                unifyAt(TConst("Bool"), condition.type, guard.span)
                rows.add(condition.row)
            }
            val body = infer(branch.body, branchEnv, level)
            rows.add(body.row)
            result = if (current == null) body.type else joinTypes(current, body.type, branch.body.span)
        }
        MatchChecker(universe, diagnostics).check(scrutinee.type, expression)
        return Inferred(result ?: fresh.typeVar(level), combineRows(rows))
    }

    private fun inferHandle(expression: HandleExpr, env: TypeEnv, level: Int): Inferred {
        val action = infer(expression.action, env, level)
        val resultType = fresh.typeVar(level)
        val operations = linkedMapOf<String, OperationInfo>()
        val actionRow = TypeOps.pruneRow(action.row)
        val actionLabels = TypeOps.rowLabels(actionRow)
        val actionClosed = actionRow is ClosedRow

        expression.clauses.forEach { clause ->
            val operation = findOperation(clause.operation)
            if (operation == null) {
                diagnostics.error("Unknown effect operation '${clause.operation}'", clause.span)
            } else {
                operations[clause.operation] = operation
                universe.operationSymbol(operation.effect, clause.operation)?.let { symbol ->
                    val nameSpan = Span(clause.span.start, clause.span.start + clause.operation.length)
                    memberReferenceList.add(Reference(universe.moduleScope.file, nameSpan, symbol))
                }
                if (actionClosed && actionLabels.none { it.name == operation.effect }) {
                    diagnostics.warning("unused handler clause for operation '${clause.operation}'", clause.span)
                }
            }
        }

        val handledEffects = operations.values.map { it.effect }.toSet()
        val remaining = removeHandledRow(action.row, handledEffects, expression.span)
        val clauseRows = arrayListOf<Row>()
        val actionNothing = isNothing(action.type)
        var resultConstrained = false
        if (!actionNothing && !isNothing(resultType)) {
            unifyAt(action.type, resultType, expression.span)
        }

        expression.clauses.forEach { clause ->
            val operation = operations[clause.operation] ?: return@forEach
            val operationType = TypeOps.prune(instantiate(operation.scheme, level))
            val function = operationType as? TFun
            if (function == null) {
                diagnostics.error("Effect operation '${clause.operation}' is not a function", clause.span)
                return@forEach
            }
            bindOperationEffectArguments(function, operation.effect, actionRow, clause.span)
            if (clause.params.size != function.params.size) {
                diagnostics.error(
                    "Expected ${function.params.size} parameter(s), found ${clause.params.size}",
                    clause.span,
                )
            }
            val clauseEnv = env.child()
            clause.params.forEachIndexed { index, parameter ->
                clauseEnv.define(parameter, ValueInfo(mono(function.params.getOrElse(index) { fresh.typeVar(level) })))
            }
            val resume = TFun(listOf(function.result), resultType, remaining)
            clauseEnv.define("resume", ValueInfo(mono(resume), isResume = true, resumeDepth = lambdaDepth))
            resumeScopeDepth++
            val body = infer(clause.body, clauseEnv, level)
            resumeScopeDepth--
            clauseRows.add(body.row)
            checkType(resultType, body.type, clause.body.span)
            if (!isNothing(body.type))
                resultConstrained = true
        }

        handledEffects.forEach { effect ->
            if (actionClosed && actionLabels.none { it.name == effect })
                return@forEach
            universe.effects[effect]?.operations?.keys?.forEach { operation ->
                if (expression.clauses.none { it.operation == operation }) {
                    diagnostics.error("Missing clause for operation '$operation'", expression.span)
                }
            }
        }

        if (actionNothing) {
            if (!resultConstrained)
                unifyAt(resultType, TConst("Nothing"), expression.span)
        }
        return Inferred(resultType, combineRows(listOf(remaining) + clauseRows))
    }

    private fun bindOperationEffectArguments(function: TFun, effect: String, actionRow: Row, span: Span) {
        val operationArguments = TypeOps.rowLabels(function.row)
            .firstOrNull { it.name == effect }?.arguments ?: return
        if (operationArguments.isEmpty()) return
        val actionLabels = TypeOps.rowLabels(actionRow).filter { it.name == effect }
        actionLabels.forEach { label ->
            if (label.arguments.size != operationArguments.size) {
                diagnostics.error(
                    "Effect '$effect' expects ${operationArguments.size} type argument(s), found ${label.arguments.size}",
                    span,
                )
            } else {
                operationArguments.zip(label.arguments).forEach { (operationArg, actionArg) ->
                    unifyAt(operationArg, actionArg, span)
                }
            }
        }
    }

    private fun inferThrow(expression: ThrowExpr, env: TypeEnv, level: Int): Inferred {
        val value = infer(expression.value, env, level)
        val payload = TypeOps.prune(value.type)
        val label = RowLabel("exn", listOf(payload))
        return Inferred(TConst("Nothing"), combineRows(listOf(value.row, ClosedRow(setOf(label)))))
    }

    private fun inferCatch(expression: CatchExpr, env: TypeEnv, level: Int): Inferred {
        val action = infer(expression.action, env, level)
        val payload = exceptionPayload(action.row, expression.span)
        val remaining = removeHandledRow(action.row, setOf("exn"), expression.span)
        val handlerEnv = env.child()
        if (expression.binding != "_") {
            handlerEnv.define(expression.binding, ValueInfo(mono(payload)))
        }
        val handler = infer(expression.handler, handlerEnv, level)
        val resultType = joinTypes(action.type, handler.type, expression.span)
        return Inferred(resultType, combineRows(listOf(remaining, handler.row)))
    }

    private fun exceptionPayload(row: Row, span: Span): Type {
        val payload = fresh.typeVar(level)
        TypeOps.rowLabels(TypeOps.pruneRow(row))
            .filter { it.name == "exn" }
            .sortedBy { TypePrinter.printLabel(it) }
            .forEach { label ->
                label.arguments.forEach { type -> unifyAt(payload, type, span) }
            }
        return payload
    }

    private fun labelText(label: RowLabel): String = TypePrinter.printLabel(label)

    private fun removeHandledRow(row: Row, handled: Set<String>, span: Span): Row {
        val pruned = TypeOps.pruneRow(row)
        val present = TypeOps.rowLabels(pruned).map { it.name }.toSet()
        return when (pruned) {
            is ClosedRow -> ClosedRow(pruned.labels.filterNot { it.name in handled }.toSet())
            is OpenRow   -> {
                val missing = handled - present
                if (missing.isNotEmpty() && pruned.tail is RowVar) {
                    diagnostics.error("ambiguous effect row; add an effect annotation", span)
                }
                OpenRow(pruned.labels.filterNot { it.name in handled }.toSet(), pruned.tail)
            }
            is RowVar    -> {
                if (handled.isNotEmpty()) {
                    diagnostics.error("ambiguous effect row; add an effect annotation", span)
                }
                pruned
            }
        }
    }

    private fun checkIrrefutableLet(pattern: Pattern, span: Span) {
        if (!isIrrefutable(pattern)) {
            diagnostics.error("refutable pattern in let", span)
        }
    }

    private fun isIrrefutable(pattern: Pattern): Boolean = when (pattern) {
        is WildcardPattern    -> true
        is VariablePattern    -> true
        is TuplePattern       -> pattern.elements.all { isIrrefutable(it) }
        is ConstructorPattern -> {
            val simple = pattern.name.substringAfterLast('.')
            val enum = universe.enums.values.firstOrNull { info ->
                info.cases.any { case -> case.name == simple }
            }
            enum != null && enum.cases.size == 1 && pattern.arguments.all { isIrrefutable(it) }
        }
        else                  -> false
    }

    private fun bindPattern(pattern: Pattern, expected: Type, env: TypeEnv, level: Int) {
        patternBindings(pattern, expected, level).forEach { (name, type) ->
            env.define(name, ValueInfo(mono(type)))
        }
    }

    private fun patternBindings(pattern: Pattern, expected: Type, level: Int): Map<String, Type> {
        when (pattern) {
            is WildcardPattern  -> return emptyMap()
            is VariablePattern  -> return mapOf(pattern.name to expected)
            is LiteralPattern   -> {
                markExpected(pattern.expression, expected)
                val literal = infer(pattern.expression, env, level)
                unifyAt(expected, literal.type, pattern.span)
                return emptyMap()
            }
            is TuplePattern     -> {
                val elements = if (TypeOps.prune(expected) is TTuple) {
                    (TypeOps.prune(expected) as TTuple).elements
                } else {
                    List(pattern.elements.size) { fresh.typeVar(level) }
                }
                val tuple = TTuple(elements)
                unifyAt(expected, tuple, pattern.span)
                if (pattern.elements.size != elements.size) {
                    diagnostics.error("Expected a tuple of ${elements.size} elements, found ${pattern.elements.size}", pattern.span)
                }
                return pattern.elements.flatMapIndexed { index, element ->
                    patternBindings(element, elements.getOrElse(index) { fresh.typeVar(level) }, level).toList()
                }.toMap()
            }
            is ConstructorPattern -> {
                val qualified = universe.moduleScope.qualifiedConstructors[pattern]
                val scheme = if (qualified != null) {
                    universe.moduleValue(qualified.namespace, qualified.name)
                } else {
                    universe.constructorScheme(pattern.name)
                }
                if (scheme == null) {
                    diagnostics.error("Unknown constructor '${pattern.name}'", pattern.span)
                    return emptyMap()
                }
                val constructor = TypeOps.prune(instantiate(scheme, level))
                if (constructor is TFun) {
                    if (pattern.arguments.size != constructor.params.size) {
                        diagnostics.error("Expected ${constructor.params.size} pattern argument(s), found ${pattern.arguments.size}", pattern.span)
                    }
                    unifyAt(expected, constructor.result, pattern.span)
                    return pattern.arguments.flatMapIndexed { index, argument ->
                        patternBindings(argument, constructor.params.getOrElse(index) { fresh.typeVar(level) }, level).toList()
                    }.toMap()
                }
                if (pattern.arguments.isNotEmpty()) {
                    diagnostics.error("Constructor '${pattern.name}' does not take arguments", pattern.span)
                }
                unifyAt(expected, constructor, pattern.span)
                return emptyMap()
            }
            is OrPattern        -> {
                if (pattern.alternatives.isEmpty())
                    return emptyMap()
                val first = patternBindings(pattern.alternatives.first(), expected, level)
                pattern.alternatives.drop(1).forEach { alternative ->
                    val bindings = patternBindings(alternative, expected, level)
                    if (bindings.keys != first.keys) {
                        diagnostics.error("Or-pattern alternatives must bind the same names", alternative.span)
                    }
                    bindings.forEach { (name, type) ->
                        first[name]?.let { unifyAt(it, type, alternative.span) }
                    }
                }
                return first
            }
        }
    }

    private fun superMethodVararg(traitName: String?, name: String): Boolean {
        val owner = currentClass ?: return false
        val parents = localObjectInfos[owner]?.parents
            ?: universe.classes[owner]?.parents
            ?: universe.objects[owner]?.parents
            ?: universe.enums[owner]?.parents
            ?: return false
        val parent = if (traitName == null) parents.firstOrNull()
                     else parents.firstOrNull { ownerName(it) == traitName }
        return parent?.let { methodVarargForType(it, name) == true } ?: false
    }

    private fun objectMethodVararg(info: ObjectInfo, name: String): Boolean {
        if (info.fields.containsKey(name)) return false
        info.methods[name]?.let { return it.vararg }
        for (parent in info.parents) {
            val found = methodVarargForType(parent, name)
            if (found != null) return found
        }
        return false
    }

    private fun methodVarargForType(type: Type, name: String): Boolean? {
        val pruned = TypeOps.prune(type)
        val owner = when (pruned) {
            is TConst -> pruned.name
            is TApp   -> ownerName(pruned) ?: return null
            else      -> return null
        }
        universe.classes[owner]?.let { info ->
            if (info.fields.containsKey(name)) return false
            info.methods[name]?.let { return it.vararg }
            for (parent in info.parents) {
                val found = methodVarargForType(parent, name)
                if (found != null) return found
            }
            return null
        }
        universe.enums[owner]?.let { info ->
            info.methods[name]?.let { return it.vararg }
            for (parent in info.parents) {
                val found = methodVarargForType(parent, name)
                if (found != null) return found
            }
            return null
        }
        universe.traits[owner]?.let { info ->
            info.methods[name]?.let { return it.vararg }
            for (parent in info.parents) {
                val found = methodVarargForType(parent, name)
                if (found != null) return found
            }
            return null
        }
        universe.objects[owner]?.let { info ->
            if (info.fields.containsKey(name)) return false
            info.methods[name]?.let { return it.vararg }
            for (parent in info.parents) {
                val found = methodVarargForType(parent, name)
                if (found != null) return found
            }
            return null
        }
        return null
    }

    private fun memberType(type: Type, name: String, level: Int, span: Span): Type? {
        val pruned = TypeOps.prune(type)
        return when (pruned) {
            is TConst -> memberOf(pruned.name, emptyList(), name, level, span)
            is TApp -> {
                val con = TypeOps.prune(pruned.const)
                if (con is TConst) memberOf(con.name, pruned.args, name, level, span) else null
            }
            else    -> null
        }
    }

    private fun operatorMemberType(type: Type,
                                   name: String,
                                   argumentType: Type,
                                   level: Int,
                                   span: Span): TFun? =
        callableMemberType(type, name, argumentType, level, span) { it.isOperator }

    private fun infixMemberType(type: Type,
                                name: String,
                                argumentType: Type,
                                level: Int,
                                span: Span): TFun? =
        callableMemberType(type, name, argumentType, level, span) { it.isInfix }

    private fun callableMemberType(type: Type,
                                   name: String,
                                   argumentType: Type,
                                   level: Int,
                                   span: Span,
                                   accept: (MethodInfo) -> Boolean): TFun? {
        val pruned = TypeOps.prune(type)
        val owner = when (pruned) {
            is TConst -> pruned.name
            is TApp   -> ownerName(pruned) ?: return null
            else      -> return null
        }
        val arguments = argumentsOf(pruned)

        fun match(method: MethodInfo, ownerName: String, args: List<Type>): TFun? {
            if (!accept(method)) return null
            val methodType = instantiateMethod(method, args, level) as? TFun ?: return null
            if (methodType.params.size != 1) return null
            if (!unifier.tryUnifyAll(listOf(methodType.params[0] to argumentType))) return null
            checkMemberVisibility(method.visibility, ownerName, name, span)
            return methodType
        }

        universe.classes[owner]?.let { info ->
            info.methods[name]?.let { method -> match(method, info.name, arguments)?.let { return it } }
            info.parents.forEach { parent ->
                val substituted = TypeOps.substitute(parent, parameterMap(info.typeParams, arguments), emptyMap())
                callableMemberType(substituted, name, argumentType, level, span, accept)?.let { return it }
            }
        }
        universe.enums[owner]?.let { info ->
            info.methods[name]?.let { method -> match(method, info.name, arguments)?.let { return it } }
            info.parents.forEach { parent ->
                val substituted = TypeOps.substitute(parent, parameterMap(info.typeParams, arguments), emptyMap())
                callableMemberType(substituted, name, argumentType, level, span, accept)?.let { return it }
            }
        }
        universe.traits[owner]?.let { info ->
            info.methods[name]?.let { method -> match(method, info.name, arguments)?.let { return it } }
            info.parents.forEach { parent ->
                val substituted = TypeOps.substitute(parent, parameterMap(info.typeParams, arguments), emptyMap())
                callableMemberType(substituted, name, argumentType, level, span, accept)?.let { return it }
            }
        }
        universe.objects[owner]?.let { info ->
            info.methods[name]?.let { method -> match(method, info.name, emptyList())?.let { return it } }
            info.parents.forEach { parent ->
                callableMemberType(parent, name, argumentType, level, span, accept)?.let { return it }
            }
        }
        return null
    }

    private fun memberOf(owner: String,
                         arguments: List<Type>,
                         name: String,
                         level: Int,
                         span: Span): Type? {
        universe.classes[owner]?.let { info ->
            info.fields[name]?.let { field ->
                checkMemberVisibility(field.visibility, info.name, name, span)
                return TypeOps.substitute(field.type, parameterMap(info.typeParams, arguments), emptyMap())
            }
            info.methods[name]?.let { method ->
                checkMemberVisibility(method.visibility, info.name, name, span)
                return instantiateMethod(method, arguments, level)
            }
            info.parents.forEach { parent ->
                val substituted = TypeOps.substitute(parent, parameterMap(info.typeParams, arguments), emptyMap())
                memberType(substituted, name, level, span)?.let { return it }
            }
        }
        universe.enums[owner]?.let { info ->
            info.methods[name]?.let { method ->
                checkMemberVisibility(method.visibility, info.name, name, span)
                return instantiateMethod(method, arguments, level)
            }
            info.parents.forEach { parent ->
                val substituted = TypeOps.substitute(parent, parameterMap(info.typeParams, arguments), emptyMap())
                memberType(substituted, name, level, span)?.let { return it }
            }
        }
        universe.traits[owner]?.let { info ->
            info.methods[name]?.let { method ->
                checkMemberVisibility(method.visibility, info.name, name, span)
                return instantiateMethod(method, arguments, level)
            }
            info.parents.forEach { parent ->
                val substituted = TypeOps.substitute(parent, parameterMap(info.typeParams, arguments), emptyMap())
                memberType(substituted, name, level, span)?.let { return it }
            }
        }
        universe.objects[owner]?.let { info ->
            info.fields[name]?.let { field ->
                checkMemberVisibility(field.visibility, info.name, name, span)
                return field.type
            }
            info.methods[name]?.let { method ->
                checkMemberVisibility(method.visibility, info.name, name, span)
                return instantiateMethod(method, emptyList(), level)
            }
            info.parents.forEach { parent ->
                memberType(parent, name, level, span)?.let { return it }
            }
        }
        return null
    }

    private fun parameterMap(parameters: List<TVar>, arguments: List<Type>): Map<TVar, Type>
        = if (parameters.size == arguments.size) parameters.zip(arguments).toMap() else emptyMap()

    private fun instantiateMethod(info: MethodInfo, arguments: List<Type>, level: Int): Type {
        val substituted = TypeOps.substitute(info.scheme.type, parameterMap(info.classParams, arguments), emptyMap())
        val variables = info.scheme.typeVars - info.classParams.toSet()
        return instantiate(Scheme(variables, info.scheme.rowVars, substituted), level)
    }

    private fun superMemberType(traitName: String?, name: String, span: Span): Type {
        val owner = currentClass
        if (owner == null) {
            diagnostics.error("Super is only valid inside a class, object or enum", span)
            return fresh.typeVar(level)
        }
        val parents = localObjectInfos[owner]?.parents
            ?: universe.classes[owner]?.parents
            ?: universe.objects[owner]?.parents
            ?: universe.enums[owner]?.parents
            ?: emptyList()
        val parent = if (traitName == null) {
            parents.firstOrNull()
        } else {
            parents.firstOrNull { ownerName(it) == traitName }
        }
        if (parent == null) {
            diagnostics.error("Unknown supertype '${traitName ?: ""}'", span)
            return fresh.typeVar(level)
        }
        val member = memberType(parent, name, level, span)
        if (member == null) {
            val memberName = memberSpan(span, name)
            diagnostics.error(
                "Supertype has no member '$name'",
                memberName,
                code = "unknown-member",
                fixes = memberFixes(ownerName(parent), name, memberName),
            )
            return fresh.typeVar(level)
        }
        return member
    }

    private fun memberSpan(span: Span, name: String): Span {
        val start = (span.end - name.length).coerceAtLeast(span.start)
        return Span(start, span.end)
    }

    private fun memberFixes(owner: String?, name: String, span: Span): List<DiagnosticFix> {
        if (owner == null) return emptyList()
        return Suggestions.nearest(name, universe.memberNames(owner)).map { candidate ->
            DiagnosticFix(
                "Replace '$name' with '$candidate'",
                listOf(DiagnosticEdit(span, candidate)),
            )
        }
    }

    private fun ownerName(type: Type): String? = when (val pruned = TypeOps.prune(type)) {
        is TConst -> pruned.name
        is TApp -> (TypeOps.prune(pruned.const) as? TConst)?.name
        else    -> null
    }

    private fun checkMemberVisibility(visibility: Visibility, owner: String, name: String, span: Span) {
        when (visibility) {
            Visibility.PUBLIC,
            Visibility.INTERNAL  -> Unit
            Visibility.PRIVATE   -> {
                if (currentClass != owner) {
                    diagnostics.error("private member '$name' is not accessible here", span)
                }
            }
            Visibility.PROTECTED -> {
                val current = currentClass
                if (current == null || (current != owner && owner !in supertypesOf(current))) {
                    diagnostics.error("protected member '$name' is not accessible here", span)
                }
            }
            Visibility.PACKAGE   -> Unit
        }
    }

    private fun supertypesOf(name: String): Set<String> {
        val result = linkedSetOf<String>()
        val visiting = hashSetOf<String>()

        fun visit(current: String) {
            if (!visiting.add(current))
                return
            val parents = localObjectInfos[current]?.parents
                ?: universe.classes[current]?.parents
                ?: universe.objects[current]?.parents
                ?: universe.enums[current]?.parents
                ?: universe.traits[current]?.parents
                ?: emptyList()
            parents.forEach { parent ->
                val parentName = ownerName(parent) ?: return@forEach
                result.add(parentName)
                visit(parentName)
            }
        }

        visit(name)
        return result
    }

    private fun findOperation(name: String): OperationInfo? {
        universe.effects.values.forEach { effect ->
            effect.operations[name]?.let { return it }
        }
        return null
    }

    private fun instantiate(scheme: Scheme, level: Int): Type {
        val typeMap = scheme.typeVars.associateWith { variable ->
            fresh.typeVar(level, variable.kind, variable.name)
        }
        val rowMap = scheme.rowVars.associateWith { it.binding ?: fresh.rowVar(level, it.name) }
        return TypeOps.substitute(scheme.type, typeMap, rowMap)
    }

    private fun mono(type: Type): Scheme = Scheme(emptyList(), emptyList(), type)

    private fun emptyRow(): Row = ClosedRow(emptySet())

    private fun combineRows(rows: List<Row>): Row
        = rows.fold(ClosedRow(emptySet()) as Row) { accumulated, row -> unifier.unionRow(accumulated, row) }

    private fun unifyAt(expected: Type, actual: Type, span: Span) {
        try {
            unifier.unify(expected, actual)
        } catch (error: TypeMismatchException) {
            diagnostics.error("Expected ${TypePrinter.print(error.expected)}, found ${TypePrinter.print(error.actual)}", span)
        } catch (_: RowMismatchException) {
            diagnostics.error("Effect row mismatch", span)
        }
    }

    private fun joinTypes(first: Type, second: Type, span: Span): Type {
        val left = TypeOps.prune(first)
        val right = TypeOps.prune(second)
        if (isNothing(left))
            return right
        if (isNothing(right))
            return left
        unifyAt(left, right, span)
        return left
    }

    private fun isNothing(type: Type): Boolean = (TypeOps.prune(type) as? TConst)?.name == "Nothing"

    private fun isSubtype(actual: Type, expected: Type): Boolean
        = isSubtype(actual, expected, hashSetOf())

    private fun isSubtype(actual: Type, expected: Type, visited: MutableSet<String>): Boolean {
        val actualType = TypeOps.prune(actual)
        val expectedType = TypeOps.prune(expected)
        val actualName = typeNameOf(actualType) ?: return false
        val expectedName = typeNameOf(expectedType) ?: return false
        if (actualName == expectedName)
            return sameTypeArguments(actualType, expectedType)
        if (!visited.add(actualName))
            return false
        val arguments = argumentsOf(actualType)
        val parameters = typeParametersOf(actualName)
        parentsOf(actualName).forEach { parent ->
            val substituted = TypeOps.substitute(parent, parameterMap(parameters, arguments), emptyMap())
            val parentName = typeNameOf(substituted) ?: return@forEach
            if (parentName == expectedName) {
                if (sameTypeArguments(substituted, expectedType))
                    return true
            } else if (isSubtype(substituted, expectedType, visited)) {
                return true
            }
        }
        return false
    }

    private fun parentInstantiation(actual: Type, expectedName: String): Type? =
        parentInstantiation(actual, expectedName, hashSetOf())

    private fun parentInstantiation(actual: Type, expectedName: String, visited: MutableSet<String>): Type? {
        val actualType = TypeOps.prune(actual)
        val actualName = typeNameOf(actualType) ?: return null
        if (actualName == expectedName)
            return actualType
        if (!visited.add(actualName))
            return null
        val arguments = argumentsOf(actualType)
        val parameters = typeParametersOf(actualName)
        parentsOf(actualName).forEach { parent ->
            val substituted = TypeOps.substitute(parent, parameterMap(parameters, arguments), emptyMap())
            parentInstantiation(substituted, expectedName, visited)?.let { return it }
        }
        return null
    }

    // [X] =>> Box[X] and Box are the same constructor.
    private fun etaReduce(type: Type): Type = when (val pruned = TypeOps.prune(type)) {
        is TLambda -> {
            val body = TypeOps.prune(pruned.body)
            if (body is TApp && body.args.size == pruned.params.size &&
                body.args.zip(pruned.params).all { (arg, parameter) -> TypeOps.prune(arg) === parameter }) {
                etaReduce(body.const)
            } else {
                pruned
            }
        }
        else       -> pruned
    }

    private fun sameTypeArguments(left: Type, right: Type): Boolean {
        val leftType = etaReduce(left)
        val rightType = etaReduce(right)
        if (leftType === rightType)
            return true
        if (leftType is TVar || rightType is TVar)
            return true
        return when {
            leftType is TConst && rightType is TConst -> leftType.name == rightType.name
            leftType is TApp && rightType is TApp     -> sameTypeArguments(leftType.const, rightType.const) &&
                leftType.args.size == rightType.args.size &&
                leftType.args.zip(rightType.args).all { (leftArg, rightArg) -> sameTypeArguments(leftArg, rightArg) }
            leftType is TTuple && rightType is TTuple -> leftType.elements.size == rightType.elements.size &&
                leftType.elements.zip(rightType.elements).all { (leftElement, rightElement) ->
                    sameTypeArguments(leftElement, rightElement)
                }
            leftType is TFun && rightType is TFun     -> leftType.params.size == rightType.params.size &&
                leftType.params.zip(rightType.params).all { (leftParam, rightParam) ->
                    sameTypeArguments(leftParam, rightParam)
                } &&
                sameTypeArguments(leftType.result, rightType.result)
            leftType is TLambda && rightType is TLambda -> leftType.params.size == rightType.params.size &&
                sameTypeArguments(leftType.body, rightType.body)
            else                                      -> false
        }
    }

    private fun checkType(expected: Type, actual: Type, span: Span) {
        val expectedType = TypeOps.prune(expected)
        val actualType = TypeOps.prune(actual)
        if (isNothing(actualType))
            return
        when {
            expectedType is TFun && actualType is TFun -> {
                if (expectedType.params.size != actualType.params.size) {
                    diagnostics.error("Expected a function of ${expectedType.params.size} parameter(s), found ${actualType.params.size}", span)
                    return
                }
                expectedType.params.zip(actualType.params).forEach { (expectedParam, actualParam) ->
                    unifyAt(expectedParam, actualParam, span)
                }
                checkType(expectedType.result, actualType.result, span)
                subsumeRow(actualType.row, expectedType.row, span, defer = true)
            }
            expectedType is TTuple && actualType is TTuple && expectedType.elements.size == actualType.elements.size -> {
                expectedType.elements.zip(actualType.elements).forEach { (expectedElement, actualElement) ->
                    checkType(expectedElement, actualElement, span)
                }
            }
            else -> {
                val actualName = typeNameOf(actualType)
                val expectedName = typeNameOf(expectedType)
                if (actualName != null && expectedName != null &&
                    actualName != expectedName && isSubtype(actualType, expectedType)) {
                    // Bind type variables from the matching supertype, e.g. Functor[F] <- Monad[[X] =>> Result[X, E]].
                    parentInstantiation(actualType, expectedName)?.let { instantiation ->
                        unifyAt(expectedType, instantiation, span)
                    }
                    return
                }
                unifyAt(expectedType, actualType, span)
            }
        }
    }

    private fun typeNameOf(type: Type): String? = when (val pruned = TypeOps.prune(type)) {
        is TConst -> pruned.name
        is TApp   -> (TypeOps.prune(pruned.const) as? TConst)?.name
        else      -> null
    }

    private fun subsumeRow(actual: Row, expected: Row, span: Span, defer: Boolean = false) {
        val actualRow = TypeOps.pruneRow(actual)
        val expectedRow = TypeOps.pruneRow(expected)
        if (expectedRow is RowVar) {
            try {
                unifier.unifyRow(actualRow, expectedRow)
            } catch (_: RowMismatchException) {
                diagnostics.error("Effect row mismatch", span)
            }
            return
        }
        if (defer && expectedRow is ClosedRow) {
            val labels = TypeOps.rowLabels(actualRow)
            val extra = labels.filter { label -> expectedRow.labels.none { it.name == label.name && it.arguments.size == label.arguments.size } }.toSet()
            if (extra.isEmpty() && (actualRow is RowVar || (actualRow is OpenRow && hasUnboundTail(actualRow.tail)))) {
                pendingRows.add(PendingRow(actual, expected, span))
                return
            }
        }
        if (actualRow is RowVar) {
            diagnostics.error("Ambiguous effect row; add an effect annotation", span)
            return
        }

        val actualLabels = TypeOps.rowLabels(actualRow)
        val expectedLabels = TypeOps.rowLabels(expectedRow)
        val extra = subtractLabels(actualLabels, expectedLabels)
        if (expectedRow is ClosedRow) {
            if (extra.isNotEmpty()) {
                diagnostics.error("Unhandled effect '${labelText(extra.first())}'", span)
                return
            }
            if (actualRow is OpenRow) {
                diagnostics.error("Effect row is too open for the annotation; add an effect row variable", span)
            }
            return
        }

        val expectedOpen = expectedRow as? OpenRow ?: return
        if (actualRow is ClosedRow) {
            val tail = expectedOpen.tail
            if (extra.isNotEmpty()) {
                if (tail is RowVar && tail.rigid) {
                    diagnostics.error("Unhandled effect '${labelText(extra.first())}'", span)
                    return
                }
                try {
                    unifier.unifyRow(tail, ClosedRow(extra))
                } catch (_: RowMismatchException) {
                    diagnostics.error("Effect row mismatch", span)
                }
            } else if (tail is RowVar && !tail.rigid) {
                try {
                    unifier.unifyRow(tail, ClosedRow(emptySet()))
                } catch (_: RowMismatchException) {
                    diagnostics.error("Effect row mismatch", span)
                }
            }
            return
        }

        if (extra.isNotEmpty()) {
            val tail = expectedOpen.tail
            if (tail is RowVar && tail.rigid) {
                diagnostics.error("Unhandled effect '${labelText(extra.first())}'", span)
                return
            }
            val freshTail = fresh.rowVar(level)
            try {
                unifier.unifyRow(tail, OpenRow(extra, freshTail))
            } catch (_: RowMismatchException) {
                diagnostics.error("Effect row mismatch", span)
                return
            }
            if (actualRow is OpenRow) {
                try {
                    unifier.unifyRow(actualRow.tail, freshTail)
                } catch (_: RowMismatchException) {
                    diagnostics.error("Effect row mismatch", span)
                }
            }
            return
        }

        if (actualRow is OpenRow) {
            if (actualRow.tail !== expectedOpen.tail) {
                try {
                    unifier.unifyRow(actualRow.tail, expectedOpen.tail)
                } catch (_: RowMismatchException) {
                    diagnostics.error("Effect row mismatch", span)
                }
            }
        }
    }

    private fun subtractLabels(actual: Set<RowLabel>, expected: Set<RowLabel>): Set<RowLabel> {
        val remaining = expected.toMutableList()
        val extra = linkedSetOf<RowLabel>()
        actual.forEach { actualLabel ->
            val index = remaining.indexOfFirst { expectedLabel ->
                expectedLabel.name == actualLabel.name &&
                    unifier.tryUnifyLabels(expectedLabel, actualLabel)
            }
            if (index < 0) {
                extra.add(actualLabel)
            } else {
                remaining.removeAt(index)
            }
        }
        return extra
    }

    private fun hasAmbiguousRow(row: Row, signature: FunctionSignature): Boolean {
        val pruned = TypeOps.pruneRow(row)
        val tail = when (pruned) {
            is OpenRow -> pruned.tail
            is RowVar  -> pruned
            else       -> return false
        }
        if (tail !is RowVar)
            return false
        val allowed = linkedSetOf<RowVar>()
        signature.paramTypes.forEach { allowed.addAll(freeRowVars(it)) }
        return tail !in allowed
    }

    private fun generalize(signature: FunctionSignature, threshold: Int): Scheme {
        val typeVars = (signature.scheme.typeVars
                + TypeOps.freeTypeVars(signature.type).filter { !it.rigid && it.level > threshold }).distinct()
        val rowVars = (signature.scheme.rowVars
                + freeRowVars(signature.type).filter { !it.rigid && it.level > threshold }).distinct()
        return Scheme(typeVars, rowVars, signature.type)
    }

    private fun freeRowVars(type: Type): Set<RowVar> = when (val pruned = TypeOps.prune(type)) {
        is TFun    -> {
            val result = linkedSetOf<RowVar>()
            TypeOps.freeRowVars(pruned.row, result)
            pruned.params.forEach { result.addAll(freeRowVars(it)) }
            result.addAll(freeRowVars(pruned.result))
            result
        }
        is TApp    -> {
            val result = linkedSetOf<RowVar>()
            result.addAll(freeRowVars(pruned.const))
            pruned.args.forEach { result.addAll(freeRowVars(it)) }
            result
        }
        is TTuple  -> {
            val result = linkedSetOf<RowVar>()
            pruned.elements.forEach { result.addAll(freeRowVars(it)) }
            result
        }
        is TLambda -> freeRowVars(pruned.body)
        else       -> emptySet()
    }

    private fun isValue(expression: Expr): Boolean = when (expression) {
        is IntLiteralExpr,
        is FloatLiteralExpr,
        is BoolLiteralExpr,
        is CharLiteralExpr,
        is StringLiteralExpr,
        is UnitLiteralExpr,
        is VariableExpr,
        is LambdaExpr         -> true
        is TupleExpr          -> expression.elements.all { isValue(it) }
        is CallExpr           -> {
            val callee = expression.callee
            callee is VariableExpr && universe.constructorScheme(callee.name) != null
                    && expression.arguments.all { isValue(it.value) }
        }
        else                  -> false
    }

    private fun collectReferences(expression: Expr, target: MutableSet<String>) {
        when (expression) {
            is VariableExpr      -> target.add(expression.name)
            is FieldAccessExpr   -> collectReferences(expression.receiver, target)
            is CallExpr          -> {
                collectReferences(expression.callee, target)
                expression.arguments.forEach { collectReferences(it.value, target) }
            }
            is UnaryExpr         -> collectReferences(expression.operand, target)
            is BinaryExpr        -> {
                collectReferences(expression.left, target)
                collectReferences(expression.right, target)
            }
            is InfixExpr         -> {
                collectReferences(expression.left, target)
                collectReferences(expression.right, target)
            }
            is AssignExpr        -> {
                collectReferences(expression.target, target)
                collectReferences(expression.value, target)
            }
            is BlockExpr         -> expression.statements.forEach { statement ->
                when (statement) {
                    is ExprStatement -> collectReferences(statement.expression, target)
                    is DeclStatement -> {
                        val decl = statement.declaration
                        if (decl is LetDecl) {
                            decl.initializer?.let { collectReferences(it, target) }
                        }
                        if (decl is FunctionDecl) {
                            decl.body?.let { collectReferences(it, target) }
                        }
                    }
                }
            }
            is IfExpr            -> {
                collectReferences(expression.condition, target)
                collectReferences(expression.thenBranch, target)
                expression.elseBranch?.let { collectReferences(it, target) }
            }
            is LambdaExpr        -> collectReferences(expression.body, target)
            is HandleExpr        -> {
                collectReferences(expression.action, target)
                expression.clauses.forEach { collectReferences(it.body, target) }
            }
            is ThrowExpr         -> collectReferences(expression.value, target)
            is CatchExpr         -> {
                collectReferences(expression.action, target)
                collectReferences(expression.handler, target)
            }
            is MatchExpr         -> {
                collectReferences(expression.scrutinee, target)
                expression.branches.forEach { branch ->
                    branch.guard?.let { collectReferences(it, target) }
                    collectReferences(branch.body, target)
                }
            }
            is TupleExpr         -> expression.elements.forEach { collectReferences(it, target) }
            is TupleIndexExpr    -> collectReferences(expression.receiver, target)
            is StringLiteralExpr -> expression.parts.forEach { part ->
                if (part is StringInterpolationPart)
                    collectReferences(part.expression, target)
            }
            else                 -> Unit
        }
    }

    private fun stronglyConnected(nodes: List<FunctionDecl>,
                                  graph: Map<FunctionDecl, Set<FunctionDecl>>): List<List<FunctionDecl>> {
        var index = 0
        val indexes = IdentityHashMap<FunctionDecl, Int>()
        val lowLinks = IdentityHashMap<FunctionDecl, Int>()
        val stack = arrayListOf<FunctionDecl>()
        val onStack = hashSetOf<FunctionDecl>()
        val result = arrayListOf<List<FunctionDecl>>()

        fun visit(node: FunctionDecl) {
            indexes[node] = index
            lowLinks[node] = index
            index++
            stack.add(node)
            onStack.add(node)

            graph[node].orEmpty().forEach { next ->
                if (!indexes.containsKey(next)) {
                    visit(next)
                    lowLinks[node] = minOf(lowLinks[node] ?: 0, lowLinks[next] ?: 0)
                } else if (next in onStack) {
                    lowLinks[node] = minOf(lowLinks[node] ?: 0, indexes[next] ?: 0)
                }
            }

            if (lowLinks[node] == indexes[node]) {
                val component = arrayListOf<FunctionDecl>()
                while (true) {
                    val member = stack.removeAt(stack.lastIndex)
                    onStack.remove(member)
                    component.add(member)
                    if (member === node)
                        break
                }
                result.add(component)
            }
        }

        nodes.forEach { node ->
            if (!indexes.containsKey(node)) {
                visit(node)
            }
        }
        return result
    }
}