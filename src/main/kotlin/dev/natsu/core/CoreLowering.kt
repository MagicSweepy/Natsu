package dev.natsu.core

import dev.natsu.scope.ResolveResult
import dev.natsu.syntax.ASTNode
import dev.natsu.syntax.AssignExpr
import dev.natsu.syntax.BinaryExpr
import dev.natsu.syntax.BlockExpr
import dev.natsu.syntax.BlockStatement
import dev.natsu.syntax.BoolLiteralExpr
import dev.natsu.syntax.ByNeedTypeAST
import dev.natsu.syntax.CallExpr
import dev.natsu.syntax.CatchExpr
import dev.natsu.syntax.CharLiteralExpr
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.ConstructorPattern
import dev.natsu.syntax.Decl
import dev.natsu.syntax.DeclStatement
import dev.natsu.syntax.EffectDecl
import dev.natsu.syntax.EnumDecl
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.Expr
import dev.natsu.syntax.ExprStatement
import dev.natsu.syntax.FieldAccessExpr
import dev.natsu.syntax.FloatLiteralExpr
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.HandleExpr
import dev.natsu.syntax.IfExpr
import dev.natsu.syntax.IntLiteralExpr
import dev.natsu.syntax.LambdaExpr
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.LiteralPattern
import dev.natsu.syntax.MatchExpr
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.Parameter
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.StringInterpolationPart
import dev.natsu.syntax.StringLiteralExpr
import dev.natsu.syntax.StringTextPart
import dev.natsu.syntax.SuperExpr
import dev.natsu.syntax.ThrowExpr
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.TupleExpr
import dev.natsu.syntax.TupleIndexExpr
import dev.natsu.syntax.TuplePattern
import dev.natsu.syntax.UnaryExpr
import dev.natsu.syntax.UnitLiteralExpr
import dev.natsu.syntax.VariableExpr
import dev.natsu.syntax.VariablePattern
import dev.natsu.syntax.WildcardPattern
import dev.natsu.type.OperatorCallKind
import dev.natsu.type.OperatorSelection
import dev.natsu.type.TApp
import dev.natsu.type.TConst
import dev.natsu.type.TFun
import dev.natsu.type.Type
import dev.natsu.type.TypeCheckResult
import dev.natsu.type.TypeOps

class CoreLowering(private val resolved: ResolveResult, private val checked: TypeCheckResult) {
    private val module = resolved.moduleScope.module
    private val universe = checked.universe
    private var fresh = 0

    private val moduleFunctions: Map<String, List<Boolean>> = module.declarations
        .filterIsInstance<FunctionDecl>()
        .associate { it.name to byNameFlags(it) }

    private val namespace = resolved.moduleScope.namespace
    private val imports = resolved.moduleScope.imports
    private val ownValueNames: Set<String> = linkedSetOf<String>().also { names ->
        module.declarations.forEach { declaration ->
            when (declaration) {
                is FunctionDecl -> names.add(declaration.name)
                is LetDecl      -> {
                    val pattern = declaration.pattern
                    if (pattern == null) names.add(declaration.name) else names.addAll(patternNames(pattern))
                }
                is ClassDecl    -> names.add(declaration.name)
                is ObjectDecl   -> names.add(declaration.name)
                is ExposeDecl   -> names.add(declaration.name)
                is EnumDecl     -> declaration.cases.forEach { names.add(it.name) }
                is EffectDecl   -> declaration.operations.forEach { names.add(it.name) }
                else            -> Unit
            }
        }
    }
    private val ownTypeNames: Set<String> = module.declarations.mapNotNull { declaration ->
        when (declaration) {
            is ClassDecl  -> declaration.name
            is TraitDecl  -> declaration.name
            is EnumDecl   -> declaration.name
            is EffectDecl -> declaration.name
            else          -> null
        }
    }.toSet()

    private fun qualify(targetNamespace: String, name: String): String
        = if (targetNamespace.isEmpty()) name else "$targetNamespace#$name"

    private fun globalValue(name: String): String {
        if (name in ownValueNames)
            return qualify(namespace, name)
        val imported = imports.values(name).firstOrNull()
        return if (imported != null && imported.namespace.isNotEmpty()) qualify(imported.namespace, name) else name
    }

    private fun globalType(name: String): String {
        if (name in ownTypeNames)
            return qualify(namespace, name)
        val imported = imports.types(name).firstOrNull()
        return if (imported != null && imported.namespace.isNotEmpty()) qualify(imported.namespace, name) else name
    }

    private sealed interface Local {
        data class Plain(val name: String, val byName: Boolean = false) : Local
        data class State(val name: String) : Local
        data class Function(val name: String, val byName: List<Boolean>) : Local
        data class Method(val receiver: Type) : Local
    }

    fun lower(): CoreProgram = lower(module.declarations)

    fun lower(declarations: List<Decl>): CoreProgram {
        val functions = arrayListOf<CFunction>()
        val classes = arrayListOf<CClass>()
        val traits = arrayListOf<CTrait>()
        val enums = arrayListOf<CEnum>()
        val effects = arrayListOf<CEffect>()
        val objects = arrayListOf<CObject>()
        val exposes = arrayListOf<CExpose>()
        val values = arrayListOf<CValue>()
        declarations.forEach { declaration ->
            when (declaration) {
                is FunctionDecl -> declaration.body?.let { functions.add(lowerFunction(declaration)) }
                is ClassDecl    -> classes.add(lowerClass(declaration))
                is TraitDecl    -> traits.add(lowerTrait(declaration))
                is EnumDecl     -> enums.add(lowerEnum(declaration))
                is EffectDecl   -> effects.add(lowerEffect(declaration))
                is ObjectDecl   -> objects.add(lowerObject(declaration))
                is ExposeDecl   -> exposes.add(lowerExpose(declaration))
                is LetDecl      -> values.add(lowerValue(declaration))
                else            -> Unit
            }
        }
        return CoreProgram(functions, classes, traits, enums, effects, objects, exposes, values)
    }

    private fun lowerFunction(declaration: FunctionDecl): CFunction {
        val body = declaration.body ?: throw unsupported(declaration, "function without body in core lowering")
        val signature = universe.signatureOf(declaration)
            ?: throw unsupported(declaration, "missing function signature in core lowering")
        val receiverType = declaration.receiverType?.let {
            signature.receiverType ?: throw unsupported(declaration, "missing receiver type in core lowering")
        }
        val params = listOfNotNull(receiverType?.let { CParam("self", it, false) }) +
            parameters(declaration.params, signature.paramTypes)
        val bodyEnv = (if (receiverType != null) mapOf("self" to Local.Plain("self")) else emptyMap()) +
            parametersEnv(declaration.params)
        return CFunction(globalValue(declaration.name),
                         signature.typeParams,
                         signature.scheme.rowVars,
                         params,
                         signature.resultType,
                         signature.row,
                         lower(body, bodyEnv),
                         declaration.span,
                         declaration.modifiers.isTailrec)
    }

    private fun lowerClass(declaration: ClassDecl): CClass {
        val info = universe.classes[declaration.name]
        val constructorTypes = (info?.constructor?.type as? TFun)?.params.orEmpty()
        val parameters = declaration.params.mapIndexed { index, parameter ->
            CClassParam(parameter.name,
                        constructorTypes.getOrNull(index) ?: TConst("Unit"),
                        parameter.type is ByNeedTypeAST,
                        parameter.isField)
        }
        val parameterEnv = parameters.associate { parameter ->
            parameter.name to Local.Plain(parameter.name, parameter.byName)
        }
        var parent: CParentClass? = null
        val traitNames = arrayListOf<String>()
        declaration.parents.forEach { reference ->
            val name = reference.name.text.substringAfterLast('.')
            if (universe.classes.containsKey(name)) {
                parent = CParentClass(globalType(name), reference.arguments.map { lower(it.value, parameterEnv) }, reference.span)
            } else {
                traitNames.add(globalType(name))
            }
        }
        val fields = arrayListOf<CField>()
        var fieldEnv = parameterEnv
        declaration.members.forEach { member ->
            if (member is LetDecl && member.pattern == null && member.byHandler == null) {
                val initializer = member.initializer ?: return@forEach
                val type = info?.fields?.get(member.name)?.type ?: typeOf(initializer)
                fields.add(CField(member.name, lower(initializer, fieldEnv), member.modifiers.isLazy, type, member.span))
                fieldEnv = fieldEnv + (member.name to Local.Plain(member.name))
            }
        }
        val methods = declaration.members.mapNotNull { member ->
            if (member is FunctionDecl && member.body != null) lowerMethod(member, withSelfAlias(declaration, withMembers(declaration, fieldEnv))) else null
        }
        val abstractMethods = declaration.members.mapNotNull { member ->
            if (member is FunctionDecl && member.body == null) lowerSignature(member) else null
        }
        return CClass(globalValue(declaration.name),
                      info?.typeParams.orEmpty(),
                      parameters,
                      parent,
                      traitNames,
                      fields,
                      methods,
                      declaration.span,
                      abstractMethods)
    }

    private fun lowerTrait(declaration: TraitDecl): CTrait {
        val info = universe.traits[declaration.name]
        val memberEnv = withSelfAlias(declaration, withMembers(declaration, emptyMap()))
        val methods = declaration.members.mapNotNull { member ->
            if (member is FunctionDecl && member.body != null) lowerMethod(member, memberEnv) else null
        }
        val abstractMethods = declaration.members.mapNotNull { member ->
            if (member is FunctionDecl && member.body == null) lowerSignature(member) else null
        }
        return CTrait(globalType(declaration.name), info?.typeParams.orEmpty(), methods, declaration.span, abstractMethods, declaration.parents.map { globalType(it.name.text) })
    }

    private fun lowerEnum(declaration: EnumDecl): CEnum {
        val info = universe.enums[declaration.name]
        val cases = declaration.cases.mapIndexed { index, case ->
            val fieldTypes = info?.cases?.getOrNull(index)?.fieldTypes.orEmpty()
            CEnumCase(globalValue(case.name),
                      case.fields.mapIndexed { fieldIndex, field ->
                          CParam(field.name ?: "", fieldTypes.getOrNull(fieldIndex) ?: TConst("Unit"))
                      },
                      case.span)
        }
        val traits = declaration.parents.mapNotNull { reference ->
            reference.name.text.substringAfterLast('.').takeIf { universe.traits.containsKey(it) }?.let { globalType(it) }
        }
        val methods = declaration.members.mapNotNull { member ->
            if (member is FunctionDecl && member.body != null) lowerMethod(member, withSelfAlias(declaration, withMembers(declaration, emptyMap()))) else null
        }
        return CEnum(qualify(namespace, declaration.name), info?.typeParams.orEmpty(), traits, cases, methods, declaration.span)
    }

    private fun lowerEffect(declaration: EffectDecl): CEffect {
        val info = universe.effects[declaration.name]
        val operations = declaration.operations.map { operation ->
            COperation(globalValue(operation.name), operation.params.size, operation.span)
        }
        return CEffect(qualify(namespace, declaration.name), info?.typeParams.orEmpty(), operations, declaration.span)
    }

    private fun lowerObject(declaration: ObjectDecl): CObject {
        val (fields, fieldEnv) = lowerFields(declaration.members, emptyMap())
        val methods = lowerMethods(declaration, fieldEnv)
        var parent: CParentClass? = null
        val traits = arrayListOf<String>()
        declaration.parents.forEach { reference ->
            val name = reference.name.text.substringAfterLast('.')
            if (universe.classes.containsKey(name)) {
                parent = CParentClass(globalType(name), reference.arguments.map { lower(it.value, emptyMap()) }, reference.span)
            } else if (universe.traits.containsKey(name)) {
                traits.add(globalType(name))
            }
        }
        return CObject(globalValue(declaration.name), parent, traits, fields, methods, declaration.span)
    }

    private fun lowerExpose(declaration: ExposeDecl): CExpose {
        val info = universe.exposes[declaration.name]
        val parameters = exposeParameters(declaration)
        val parameterEnv = parameters.associate { it.name to Local.Plain(it.name, it.byName) }
        val members = declaration.members.mapNotNull { member ->
            if (member is FunctionDecl && member.body != null) lowerMethod(member, withSelfAlias(declaration, parameterEnv)) else null
        }
        return CExpose(globalValue(declaration.name),
                       info?.typeParams.orEmpty(),
                       parameters,
                       declaration.hasParameterList,
                       members,
                       info?.target ?: TConst(declaration.name),
                       declaration.span)
    }

    private fun lowerValue(declaration: LetDecl): CValue {
        if (declaration.byHandler != null)
            throw unsupported(declaration, "top-level state binding in core lowering")
        val initializer = declaration.initializer
            ?: throw unsupported(declaration, "top-level value without initializer in core lowering")
        val pattern = declaration.pattern?.let { qualifyBoundVariables(lowerPattern(it, emptyMap())) }
        return CValue(globalValue(declaration.name),
                      pattern,
                      lower(initializer, emptyMap()),
                      declaration.modifiers.isLazy,
                      typeOf(initializer),
                      declaration.span)
    }


    private fun withSelfAlias(declaration: Decl, env: Map<String, Local>): Map<String, Local> {
        val alias = when (declaration) {
            is ClassDecl  -> declaration.selfAlias
            is ObjectDecl -> declaration.selfAlias
            is EnumDecl   -> declaration.selfAlias
            is TraitDecl  -> declaration.selfAlias
            else          -> null
        } ?: return env
        return env + (alias to Local.Plain("\$self"))
    }

    // Unqualified calls to sibling members become self method calls so every backend dispatches them.
    private fun withMembers(declaration: Decl, env: Map<String, Local>): Map<String, Local> {
        val owner: String
        val params: List<Type>
        val members: List<Decl>
        when (declaration) {
            is ClassDecl  -> {
                owner = declaration.name
                params = universe.classes[owner]?.typeParams.orEmpty()
                members = declaration.members
            }
            is TraitDecl  -> {
                owner = declaration.name
                params = universe.traits[owner]?.typeParams.orEmpty()
                members = declaration.members
            }
            is EnumDecl   -> {
                owner = declaration.name
                params = universe.enums[owner]?.typeParams.orEmpty()
                members = declaration.members
            }
            is ObjectDecl -> {
                owner = declaration.name
                params = emptyList()
                members = declaration.members
            }
            else          -> return env
        }
        val names = linkedSetOf<String>()
        members.filterIsInstance<FunctionDecl>().forEach { names.add(it.name) }
        inheritedMethodNames(owner, names, hashSetOf())
        if (names.isEmpty()) return env
        val nominal = TConst(globalType(owner))
        val receiver = if (params.isEmpty()) nominal else TApp(nominal, params)
        return env + names.associateWith { Local.Method(receiver) }
    }

    private fun inheritedMethodNames(owner: String, names: MutableSet<String>, visited: MutableSet<String>) {
        if (!visited.add(owner)) return
        val parents = universe.traits[owner]?.parents
            ?: universe.classes[owner]?.parents
            ?: universe.enums[owner]?.parents
            ?: universe.objects[owner]?.parents
            ?: emptyList()
        parents.forEach { parent ->
            val name = nominalName(parent) ?: return@forEach
            universe.traits[name]?.methods?.keys?.let { names.addAll(it) }
            universe.classes[name]?.methods?.keys?.let { names.addAll(it) }
            inheritedMethodNames(name, names, visited)
        }
    }

    private fun nominalName(type: Type): String? = when (val pruned = TypeOps.prune(type)) {
        is TConst -> pruned.name
        is TApp   -> nominalName(pruned.const)
        else      -> null
    }

    private fun lowerMethod(declaration: FunctionDecl, outer: Map<String, Local>): CMethod {
        val body = declaration.body ?: throw unsupported(declaration, "method without body in core lowering")
        val signature = universe.signatureOf(declaration)
            ?: checked.localFunctionSignatures[declaration]
            ?: throw unsupported(declaration, "missing method signature in core lowering")
        val parameters = parameters(declaration.params, signature.paramTypes)
        val env = outer + parametersEnv(declaration.params)
        return CMethod(declaration.name,
                       signature.typeParams,
                       signature.scheme.rowVars,
                       parameters,
                       signature.resultType,
                       signature.row,
                       lower(body, env),
                       declaration.span,
                       declaration.modifiers.isTailrec)
    }

    private fun lowerSignature(declaration: FunctionDecl): CMethodSignature {
        val signature = universe.signatureOf(declaration)
            ?: throw unsupported(declaration, "missing abstract method signature in core lowering")
        return CMethodSignature(declaration.name,
                                signature.typeParams,
                                signature.scheme.rowVars,
                                parameters(declaration.params, signature.paramTypes),
                                signature.resultType,
                                signature.row,
                                declaration.span)
    }

    private fun lowerFields(members: List<Decl>, outer: Map<String, Local>): Pair<List<CField>, Map<String, Local>> {
        val fields = arrayListOf<CField>()
        var env = outer
        members.forEach { member ->
            if (member is LetDecl && member.pattern == null && member.byHandler == null) {
                val initializer = member.initializer ?: return@forEach
                fields.add(CField(member.name, lower(initializer, env), member.modifiers.isLazy, typeOf(initializer), member.span))
                env = env + (member.name to Local.Plain(member.name))
            }
        }
        return fields to env
    }

    private fun lowerMethods(declaration: ObjectDecl, outer: Map<String, Local>): List<CMethod> {
        val env = withMembers(declaration, outer)
        return declaration.members.mapNotNull { member ->
            if (member is FunctionDecl && member.body != null) lowerMethod(member, env) else null
        }
    }

    private fun lower(expression: Expr, env: Map<String, Local>): CExpr = when (expression) {
        is IntLiteralExpr    -> CAtomExpr(CIntAtom(expression.value ?: 0L, typeOf(expression), expression.span))
        is FloatLiteralExpr  -> CAtomExpr(CDoubleAtom(expression.value ?: 0.0, typeOf(expression), expression.span))
        is BoolLiteralExpr   -> CAtomExpr(CBoolAtom(expression.value, typeOf(expression), expression.span))
        is CharLiteralExpr   -> CAtomExpr(CCharAtom(expression.value, typeOf(expression), expression.span))
        is UnitLiteralExpr   -> CAtomExpr(CUnitAtom(TConst("Unit"), expression.span))
        is StringLiteralExpr -> lowerString(expression, env)
        is VariableExpr      -> variable(expression, env)
        is SuperExpr         -> CAtomExpr(CSuperAtom(expression.traitName?.let { globalType(it) }, TConst("Nothing"), expression.span))
        is FieldAccessExpr   -> {
            val qualified = resolved.moduleScope.qualifiedAccess[expression]
            if (qualified != null) {
                CAtomExpr(CVarAtom(qualify(qualified.namespace, qualified.name), typeOf(expression), expression.span))
            } else {
                val builder = Builder(env)
                val receiver = builder.atom(expression.receiver)
                builder.finish(CSelect(receiver, expression.name, typeOf(expression), expression.span))
            }
        }
        is CallExpr          -> lowerCall(expression, env)
        is UnaryExpr         -> {
            val builder = Builder(env)
            val operand = builder.atom(expression.operand)
            builder.finish(CUnary(expression.operator, operand, typeOf(expression), expression.span))
        }
        is BinaryExpr        -> {
            val selection = checked.operatorSelections[expression]
            if (selection != null) {
                lowerOperator(expression, selection, env)
            } else {
                val builder = Builder(env)
                val left = builder.atom(expression.left)
                val right = builder.atom(expression.right)
                builder.finish(CBinary(expression.operator, left, right, typeOf(expression), expression.span))
            }
        }
        is AssignExpr        -> lowerAssign(expression, env)
        is BlockExpr         -> lowerBlock(expression, env)
        is IfExpr            -> lowerIf(expression, env)
        is LambdaExpr        -> CAtomExpr(lowerLambda(expression, env))
        is HandleExpr        -> lowerHandle(expression, env)
        is ThrowExpr         -> {
            val builder = Builder(env)
            val value = builder.atom(expression.value)
            builder.finish(CThrow(value, typeOf(expression), expression.span))
        }
        is CatchExpr         -> lowerCatch(expression, env)
        is MatchExpr         -> lowerMatch(expression, env)
        is TupleExpr         -> {
            val builder = Builder(env)
            val elements = expression.elements.map { builder.atom(it) }
            builder.finish(CTuple(elements, typeOf(expression), expression.span))
        }
        is TupleIndexExpr    -> {
            val builder = Builder(env)
            val receiver = builder.atom(expression.receiver)
            builder.finish(CIndex(receiver, expression.index, typeOf(expression), expression.span))
        }
    }

    private fun lowerOperator(expression: BinaryExpr,
                              selection: OperatorSelection,
                              env: Map<String, Local>): CExpr {
        val builder = Builder(env)
        return when (selection.kind) {
            OperatorCallKind.MEMBER -> {
                val receiver = builder.atom(expression.left)
                val target = builder.atom(CSelect(receiver, selection.name, selection.type, expression.span))
                builder.finish(CApply(target,
                                     listOf(CDeferredArgument(lower(expression.right, env))),
                                     typeOf(expression),
                                     expression.span))
            }
            OperatorCallKind.EXTENSION -> {
                val symbol = selection.symbol ?: error("Missing operator symbol")
                val targetName = qualify(symbol.namespace, symbol.name)
                val target = CVarAtom(targetName, selection.type, expression.span)
                val flags = universe.byNameParameters[targetName] ?: listOf(false, false)
                val arguments = arrayListOf<CArgument>(CStrictArgument(builder.atom(expression.left)))
                if (flags.getOrNull(1) == true) {
                    arguments.add(CDeferredArgument(lower(expression.right, env)))
                } else {
                    arguments.add(CStrictArgument(builder.atom(expression.right)))
                }
                builder.finish(CApply(target, arguments, typeOf(expression), expression.span))
            }
            OperatorCallKind.TOP_LEVEL -> {
                val symbol = selection.symbol ?: error("Missing operator symbol")
                val targetName = qualify(symbol.namespace, symbol.name)
                val target = CVarAtom(targetName, selection.type, expression.span)
                val flags = universe.byNameParameters[targetName] ?: listOf(false, false)
                val arguments = arrayListOf<CArgument>()
                listOf(expression.left, expression.right).forEachIndexed { index, argument ->
                    if (flags.getOrNull(index) == true) {
                        arguments.add(CDeferredArgument(lower(argument, env)))
                    } else {
                        arguments.add(CStrictArgument(builder.atom(argument)))
                    }
                }
                builder.finish(CApply(target, arguments, typeOf(expression), expression.span))
            }
        }
    }

    private fun lowerCall(expression: CallExpr, env: Map<String, Local>): CExpr {
        val builder = Builder(env)
        val callee = expression.callee
        val extensionField = callee as? FieldAccessExpr
        val extension = extensionField?.let { checked.extensionSelections[it] }
        if (extension != null) {
            val receiver = extensionField.receiver
            val targetName = qualify(extension.symbol.namespace, extension.symbol.name)
            val target = CVarAtom(targetName, extension.type, callee.span)
            val flags = universe.byNameParameters[targetName]
                ?: (listOf(false) + List(expression.arguments.size) { false })
            val arguments = arrayListOf<CArgument>(CStrictArgument(builder.atom(receiver)))
            expression.arguments.forEachIndexed { index, argument ->
                if (flags.getOrNull(index + 1) == true) {
                    arguments.add(CDeferredArgument(lower(argument.value, env)))
                } else {
                    arguments.add(CStrictArgument(builder.atom(argument.value)))
                }
            }
            return builder.finish(CApply(target, arguments, typeOf(expression), expression.span))
        }
        val method = (callee as? VariableExpr)?.let { env[it.name] as? Local.Method }
        val target = if (callee is VariableExpr && method != null) {
            builder.atom(CSelect(CSelfAtom(method.receiver, callee.span),
                                 callee.name,
                                 typeOf(callee),
                                 callee.span))
        } else {
            builder.atom(callee)
        }
        val flags = byNameFlags(expression.callee, env)
        val arguments = expression.arguments.mapIndexed { index, argument ->
            if (flags == null || flags.getOrNull(index) == true) {
                CDeferredArgument(lower(argument.value, env))
            } else {
                CStrictArgument(builder.atom(argument.value))
            }
        }
        return builder.finish(CApply(target, arguments, typeOf(expression), expression.span))
    }

    private fun lowerString(expression: StringLiteralExpr, env: Map<String, Local>): CExpr {
        val builder = Builder(env)
        val parts = expression.parts.map { part ->
            when (part) {
                is StringTextPart          -> CTextPart(part.text)
                is StringInterpolationPart -> CInterpolationPart(builder.atom(part.expression))
            }
        }
        return builder.finish(CAtomExpr(CStringAtom(parts, typeOf(expression), expression.span)))
    }

    private fun lowerIf(expression: IfExpr, env: Map<String, Local>): CExpr {
        val builder = Builder(env)
        val condition = builder.atom(expression.condition)
        val elseBranch = expression.elseBranch ?: throw unsupported(expression, "if without else in core lowering")
        return builder.finish(CIf(condition, lower(expression.thenBranch, env), lower(elseBranch, env), typeOf(expression), expression.span))
    }

    private fun lowerLambda(expression: LambdaExpr, env: Map<String, Local>): CLambdaAtom {
        val functionType = TypeOps.prune(typeOf(expression)) as? TFun
        val parameters = if (expression.implicitParams) {
            val params = functionType?.params.orEmpty()
            when (params.size) {
                0    -> emptyList()
                1    -> listOf(CParam("it", params[0]))
                else -> throw unsupported(expression.span, "trailing lambda with multiple implicit parameters")
            }
        } else {
            expression.params.map { parameter ->
                val type = checked.lambdaParameterTypes[parameter]
                    ?: throw unsupported(parameter.span, "missing lambda parameter type in core lowering")
                CParam(parameter.name, type)
            }
        }
        val inner = env + parameters.map { it.name to Local.Plain(it.name) }
        return CLambdaAtom(parameters, lower(expression.body, inner), typeOf(expression), expression.span)
    }

    private fun lowerHandle(expression: HandleExpr, env: Map<String, Local>): CExpr {
        val clauses = expression.clauses.map { clause ->
            val inner = env + clause.params.map { it to Local.Plain(it) } + ("resume" to Local.Plain("resume"))
            CHandlerClause(globalValue(clause.operation), clause.params, lower(clause.body, inner), clause.span)
        }
        return CHandle(lower(expression.action, env), clauses, typeOf(expression), expression.span)
    }

    private fun lowerCatch(expression: CatchExpr, env: Map<String, Local>): CExpr {
        val inner = if (expression.binding == "_") env else env + (expression.binding to Local.Plain(expression.binding))
        return CCatch(lower(expression.action, env),
                      expression.binding,
                      lower(expression.handler, inner),
                      typeOf(expression),
                      expression.span)
    }

    private fun lowerMatch(expression: MatchExpr, env: Map<String, Local>): CExpr {
        val builder = Builder(env)
        val scrutinee = builder.atom(expression.scrutinee)
        val branches = expression.branches.map { branch ->
            val pattern = branch.pattern?.let { lowerPattern(it, env) }
            val names = branch.pattern?.let { patternNames(it) }.orEmpty()
            val inner = env + names.map { it to Local.Plain(it) }
            CMatchBranch(pattern,
                         branch.guard?.let { lower(it, inner) },
                         lower(branch.body, inner),
                         branch.span)
        }
        return builder.finish(CMatch(scrutinee, branches, typeOf(expression), expression.span))
    }

    private fun variable(expression: VariableExpr, env: Map<String, Local>): CExpr {
        val type = typeOf(expression)
        return when (val local = env[expression.name]) {
            is Local.State    -> CStateGet(local.name, type, expression.span)
            is Local.Plain    -> if (local.byName) {
                CForce(CVarAtom(local.name, type, expression.span), type, expression.span)
            } else if (local.name == "\$self") {
                CAtomExpr(CSelfAtom(type, expression.span))
            } else {
                CAtomExpr(CVarAtom(local.name, type, expression.span))
            }
            is Local.Function -> CAtomExpr(CVarAtom(local.name, type, expression.span))
            is Local.Method   -> throw unsupported(expression, "method used as a value")
            null              -> CAtomExpr(CVarAtom(globalValue(expression.name), type, expression.span))
        }
    }

    private fun lowerAssign(expression: AssignExpr, env: Map<String, Local>): CExpr {
        val target = expression.target as? VariableExpr
            ?: throw unsupported(expression, "assignment target in core lowering")
        val local = env[target.name]
            ?: throw unsupported(expression, "assignment to non-local in core lowering")
        val state = local as? Local.State
            ?: throw unsupported(expression, "assignment to non-state binding in core lowering")
        val builder = Builder(env)
        val value = builder.atom(expression.value)
        return builder.finish(CStateSet(state.name, value, TConst("Unit"), expression.span))
    }

    private fun lowerBlock(block: BlockExpr, env: Map<String, Local>): CExpr {
        if (block.statements.isEmpty())
            return CAtomExpr(CUnitAtom(TConst("Unit"), block.span))
        return lowerStatements(block.statements, 0, env)
    }

    private fun lowerStatements(statements: List<BlockStatement>, index: Int, env: Map<String, Local>): CExpr {
        val statement = statements[index]
        val last = index == statements.lastIndex
        return when (statement) {
            is ExprStatement -> {
                val value = lower(statement.expression, env)
                if (last) value else CSeq(value, lowerStatements(statements, index + 1, env), statement.span)
            }
            is DeclStatement -> lowerDeclaration(statement.declaration, statements, index, env)
        }
    }

    private fun lowerDeclaration(declaration: Decl,
                                 statements: List<BlockStatement>,
                                 index: Int,
                                 env: Map<String, Local>): CExpr = when (declaration) {
        is LetDecl      -> lowerLocalLet(declaration, statements, index, env)
        is FunctionDecl -> lowerLocalFunction(declaration, statements, index, env)
        is ObjectDecl   -> {
            val name = freshName(declaration.name)
            val (fields, fieldEnv) = lowerFields(declaration.members, env)
            val methods = lowerMethods(declaration, fieldEnv)
            var parent: CParentClass? = null
            declaration.parents.forEach { reference ->
                val parentName = reference.name.text.substringAfterLast('.')
                if (universe.classes.containsKey(parentName)) {
                    parent = CParentClass(globalType(parentName), reference.arguments.map { lower(it.value, env) }, reference.span)
                }
            }
            val literal = CObjectLiteral(declaration.name, parent, fields, methods, TConst(declaration.name), declaration.span)
            val inner = env + (declaration.name to Local.Plain(name))
            CLet(name, literal, rest(statements, index, inner, declaration.span), declaration.span)
        }
        is ExposeDecl   -> {
            val name = freshName(declaration.name)
            val parameters = exposeParameters(declaration)
            val parameterEnv = env + parameters.associate { it.name to Local.Plain(it.name, it.byName) }
            val members = declaration.members.mapNotNull { member ->
                if (member is FunctionDecl && member.body != null) lowerMethod(member, parameterEnv) else null
            }
            val target = universe.exposes[declaration.name]?.target
                ?: (declaration.type as? dev.natsu.syntax.NamedTypeAST)
                    ?.let { TConst(globalType(it.name.text.substringAfterLast('.'))) }
                ?: TConst("Unit")
            val literal = CExposeLiteral(declaration.name, parameters, declaration.hasParameterList, members, target, target, declaration.span)
            val inner = env + (declaration.name to Local.Plain(name))
            CLet(name, literal, rest(statements, index, inner, declaration.span), declaration.span)
        }
        else            -> throw unsupported(declaration, "local declaration in core lowering")
    }

    private fun lowerLocalLet(let: LetDecl,
                              statements: List<BlockStatement>,
                              index: Int,
                              env: Map<String, Local>): CExpr {
        if (let.byHandler == null && let.initializer == null)
            throw unsupported(let, "local let without initializer in core lowering")
        if (let.pattern != null) {
            val initializer = let.initializer ?: throw unsupported(let, "destructuring let without initializer in core lowering")
            val pattern = lowerPattern(let.pattern, env)
            val inner = env + patternNames(let.pattern).map { it to Local.Plain(it) }
            return CLetPattern(pattern, lower(initializer, env), rest(statements, index, inner, let.span), let.span)
        }
        val name = freshName(let.name)
        val state = let.byHandler != null
        val inner = env + (let.name to if (state) Local.State(name) else Local.Plain(name))
        val body = rest(statements, index, inner, let.span)
        return when {
            state           -> CStateLet(name, lower(let.byHandler!!.initial, env), body, let.span)
            let.modifiers.isLazy -> CLazyLet(name, lower(let.initializer!!, env), body, let.span)
            else            -> CLet(name, lower(let.initializer!!, env), body, let.span)
        }
    }

    private fun lowerLocalFunction(function: FunctionDecl,
                                   statements: List<BlockStatement>,
                                   index: Int,
                                   env: Map<String, Local>): CExpr {
        val body = function.body
            ?: throw unsupported(function, "local function without body in core lowering")
        val signature = checked.localFunctionSignatures[function]
            ?: throw unsupported(function, "local function without signature in core lowering")
        val name = freshName(function.name)
        val parameters = parameters(function.params, signature.paramTypes)
        val bodyEnv = env + (function.name to Local.Function(name, byNameFlags(function))) +
                parametersEnv(function.params)
        val restEnv = env + (function.name to Local.Function(name, byNameFlags(function)))
        return CLetFun(name,
                       signature.typeParams,
                       signature.scheme.rowVars,
                       parameters,
                       signature.resultType,
                       signature.row,
                       lower(body, bodyEnv),
                       rest(statements, index, restEnv, function.span),
                       function.modifiers.isTailrec,
                       function.span)
    }

    private fun rest(statements: List<BlockStatement>,
                     index: Int,
                     env: Map<String, Local>,
                     span: dev.natsu.syntax.Span): CExpr
        = if (index == statements.lastIndex) {
            CAtomExpr(CUnitAtom(TConst("Unit"), span))
        } else {
            lowerStatements(statements, index + 1, env)
        }

    private fun lowerPattern(pattern: Pattern, env: Map<String, Local>): CPattern = when (pattern) {
        is WildcardPattern    -> CWildcardPattern
        is VariablePattern    -> CVarPattern(pattern.name, pattern.span)
        is LiteralPattern     -> CLiteralPattern(literalAtom(pattern.expression, env), pattern.span)
        is TuplePattern       -> CTuplePattern(pattern.elements.map { lowerPattern(it, env) }, pattern.span)
        is ConstructorPattern -> {
            val qualified = resolved.moduleScope.qualifiedConstructors[pattern]
            val name = if (qualified != null) qualify(qualified.namespace, qualified.name) else globalValue(pattern.name)
            CCtorPattern(name, pattern.arguments.map { lowerPattern(it, env) }, pattern.span)
        }
        is OrPattern          -> COrPattern(pattern.alternatives.map { lowerPattern(it, env) }, pattern.span)
    }

    private fun qualifyBoundVariables(pattern: CPattern): CPattern = when (pattern) {
        is CVarPattern    -> CVarPattern(globalValue(pattern.name), pattern.span)
        is CCtorPattern   -> CCtorPattern(pattern.name, pattern.arguments.map { qualifyBoundVariables(it) }, pattern.span)
        is CTuplePattern  -> CTuplePattern(pattern.elements.map { qualifyBoundVariables(it) }, pattern.span)
        is COrPattern     -> COrPattern(pattern.alternatives.map { qualifyBoundVariables(it) }, pattern.span)
        is CLiteralPattern, is CWildcardPattern -> pattern
    }

    private fun literalAtom(expression: Expr, env: Map<String, Local>): CAtom = when (expression) {
        is IntLiteralExpr    -> CIntAtom(expression.value ?: 0L, typeOf(expression), expression.span)
        is FloatLiteralExpr  -> CDoubleAtom(expression.value ?: 0.0, TConst("Double"), expression.span)
        is BoolLiteralExpr   -> CBoolAtom(expression.value, TConst("Bool"), expression.span)
        is CharLiteralExpr   -> CCharAtom(expression.value, TConst("Char"), expression.span)
        is UnitLiteralExpr   -> CUnitAtom(TConst("Unit"), expression.span)
        is StringLiteralExpr -> {
            val parts = expression.parts.map { part ->
                when (part) {
                    is StringTextPart          -> CTextPart(part.text)
                    is StringInterpolationPart -> {
                        val lowered = lower(part.expression, env)
                        val atom = (lowered as? CAtomExpr)?.atom
                            ?: throw unsupported(part.expression, "non-atomic string interpolation in pattern")
                        CInterpolationPart(atom)
                    }
                }
            }
            CStringAtom(parts, TConst("String"), expression.span)
        }
        else                 -> throw unsupported(expression, "unsupported pattern literal in core lowering")
    }

    private fun patternNames(pattern: Pattern): List<String> {
        val names = linkedSetOf<String>()
        collectPatternNames(pattern, names)
        return names.toList()
    }

    private fun collectPatternNames(pattern: Pattern, target: MutableSet<String>) {
        when (pattern) {
            is WildcardPattern    -> Unit
            is VariablePattern    -> target.add(pattern.name)
            is LiteralPattern     -> Unit
            is TuplePattern       -> pattern.elements.forEach { collectPatternNames(it, target) }
            is ConstructorPattern -> pattern.arguments.forEach { collectPatternNames(it, target) }
            is OrPattern          -> pattern.alternatives.firstOrNull()?.let { collectPatternNames(it, target) }
        }
    }

    private fun byNameFlags(declaration: FunctionDecl): List<Boolean>
        = declaration.params.map { it.type is ByNeedTypeAST }

    private fun parameters(params: List<Parameter>, types: List<Type>): List<CParam>
        = params.mapIndexed { index, parameter ->
            CParam(parameter.name, types.getOrElse(index) { TConst("Unit") }, parameter.type is ByNeedTypeAST)
        }

    private fun parametersEnv(params: List<Parameter>): Map<String, Local>
        = params.associate { it.name to Local.Plain(it.name, it.type is ByNeedTypeAST) }

    private fun byNameFlags(expression: Expr, env: Map<String, Local>): List<Boolean>? = when (expression) {
        is VariableExpr -> when (val local = env[expression.name]) {
            is Local.Function -> local.byName
            is Local.Plain    -> null
            is Local.State    -> null
            is Local.Method   -> null
            null              -> moduleFunctions[expression.name] ?: universe.byNameParameters[globalValue(expression.name)]
        }
        is FieldAccessExpr -> resolved.moduleScope.qualifiedAccess[expression]?.let { qualified ->
            universe.byNameParameters[qualify(qualified.namespace, qualified.name)]
        }
        else            -> null
    }

    private fun exposeParameters(declaration: ExposeDecl): List<CParam> {
        val types = universe.exposes[declaration.name]?.paramTypes
            ?: checked.localExposeParameters[declaration]
        return declaration.params.mapIndexed { index, parameter ->
            CParam(parameter.name, types?.getOrNull(index) ?: TConst("Unit"), parameter.type is ByNeedTypeAST)
        }
    }

    private fun typeOf(expression: Expr): Type
        = checked.expressionTypes[expression]
            ?: throw unsupported(expression.span, "missing inferred type for core lowering")

    private fun freshName(source: String): String = "$source#${fresh++}"

    private fun unsupported(node: ASTNode, feature: String): CoreLoweringException
        = unsupported(node.span, feature)

    private fun unsupported(span: dev.natsu.syntax.Span?, feature: String): CoreLoweringException
        = CoreLoweringException("$feature (TODO)", span)

    private inner class Builder(private val env: Map<String, Local>) {
        private val bindings = arrayListOf<CBinding>()

        fun atom(expression: Expr): CAtom = atom(lower(expression, env))

        fun atom(expression: CExpr): CAtom {
            if (expression is CAtomExpr)
                return expression.atom
            val name = freshName("tmp")
            bindings.add(CBinding(name, expression))
            return CVarAtom(name, expression.type, expression.span)
        }

        fun finish(expression: CExpr): CExpr = bindings.foldRight(expression) { binding, body ->
            CLet(binding.name, binding.value, body, body.span)
        }
    }
}