package dev.natsu.backend

import dev.natsu.backend.ir.Abi
import dev.natsu.backend.ir.Atom
import dev.natsu.backend.ir.BinaryOperatorPrim
import dev.natsu.backend.ir.BoolAtom
import dev.natsu.backend.ir.BranchTerm
import dev.natsu.backend.ir.BuiltinCall
import dev.natsu.backend.ir.CallTarget
import dev.natsu.backend.ir.CallTerm
import dev.natsu.backend.ir.CharAtom
import dev.natsu.backend.ir.ClassConstruction
import dev.natsu.backend.ir.ConstructorPatternTerm
import dev.natsu.backend.ir.ContLam
import dev.natsu.backend.ir.CpsClass
import dev.natsu.backend.ir.CpsEnum
import dev.natsu.backend.ir.CpsEnumCase
import dev.natsu.backend.ir.CpsField
import dev.natsu.backend.ir.CpsFunction
import dev.natsu.backend.ir.CpsMethod
import dev.natsu.backend.ir.CpsMethodSignature
import dev.natsu.backend.ir.CpsObject
import dev.natsu.backend.ir.CpsObjectLiteral
import dev.natsu.backend.ir.CpsExpose
import dev.natsu.backend.ir.CpsExposeLiteral
import dev.natsu.backend.ir.CpsParam
import dev.natsu.backend.ir.CpsParent
import dev.natsu.backend.ir.CpsProgram
import dev.natsu.backend.ir.CpsTrait
import dev.natsu.backend.ir.CpsValue
import dev.natsu.backend.ir.ClosureAtom
import dev.natsu.backend.ir.CpsClosure
import dev.natsu.backend.ir.DoubleAtom
import dev.natsu.backend.ir.EnumAtom
import dev.natsu.backend.ir.EnumConstruction
import dev.natsu.backend.ir.ExposeAtom
import dev.natsu.backend.ir.ExposeCall
import dev.natsu.backend.ir.ExposeLiteralAtom
import dev.natsu.backend.ir.ExposeLiteralCall
import dev.natsu.backend.ir.FieldAtom
import dev.natsu.backend.ir.ForceAtom
import dev.natsu.backend.ir.FunctionCall
import dev.natsu.backend.ir.GlobalAtom
import dev.natsu.backend.ir.HandleTerm
import dev.natsu.backend.ir.IfTerm
import dev.natsu.backend.ir.IndexAtom
import dev.natsu.backend.ir.IntAtom
import dev.natsu.backend.ir.InterpolationPart
import dev.natsu.backend.ir.LetTerm
import dev.natsu.backend.ir.LazyAtom
import dev.natsu.backend.ir.LiteralPatternTerm
import dev.natsu.backend.ir.MatchTerm
import dev.natsu.backend.ir.MethodCall
import dev.natsu.backend.ir.ObjectAtom
import dev.natsu.backend.ir.ObjectLiteralAtom
import dev.natsu.backend.ir.OrPatternTerm
import dev.natsu.backend.ir.PatternTerm
import dev.natsu.backend.ir.PerformTerm
import dev.natsu.backend.ir.PrimAtom
import dev.natsu.backend.ir.ResumeTerm
import dev.natsu.backend.ir.ReturnTerm
import dev.natsu.backend.ir.SelfAtom
import dev.natsu.backend.ir.StateGetAtom
import dev.natsu.backend.ir.StateLetTerm
import dev.natsu.backend.ir.StateSetTerm
import dev.natsu.backend.ir.StaticCall
import dev.natsu.backend.ir.StringAtom
import dev.natsu.backend.ir.SuperCall
import dev.natsu.backend.ir.Term
import dev.natsu.backend.ir.TextPart
import dev.natsu.backend.ir.ThrowTerm
import dev.natsu.backend.ir.ClauseTerm
import dev.natsu.backend.ir.TupleAtom
import dev.natsu.backend.ir.TuplePatternTerm
import dev.natsu.backend.ir.UnaryOperatorPrim
import dev.natsu.backend.ir.UnitAtom
import dev.natsu.backend.ir.VarAtom
import dev.natsu.backend.ir.VariablePatternTerm
import dev.natsu.backend.ir.WildcardPatternTerm
import dev.natsu.builtin.Builtins
import dev.natsu.core.CApply
import dev.natsu.core.CArgument
import dev.natsu.core.CAtom
import dev.natsu.core.CAtomExpr
import dev.natsu.core.CBinary
import dev.natsu.core.CBoolAtom
import dev.natsu.core.CCatch
import dev.natsu.core.CCharAtom
import dev.natsu.core.CClass
import dev.natsu.core.CDeferredArgument
import dev.natsu.core.CDoubleAtom
import dev.natsu.core.CEnum
import dev.natsu.core.CEnumCase
import dev.natsu.core.CExpose
import dev.natsu.core.CExpr
import dev.natsu.core.CExposeLiteral
import dev.natsu.core.CForce
import dev.natsu.core.CFunction
import dev.natsu.core.CHandle
import dev.natsu.core.CIf
import dev.natsu.core.CIndex
import dev.natsu.core.CIntAtom
import dev.natsu.core.CLambdaAtom
import dev.natsu.core.CLazyLet
import dev.natsu.core.CLet
import dev.natsu.core.CLetFun
import dev.natsu.core.CLetPattern
import dev.natsu.core.CMatch
import dev.natsu.core.CInterpolationPart
import dev.natsu.core.CMethod
import dev.natsu.core.CObjectLiteral
import dev.natsu.core.CPattern
import dev.natsu.core.CSeq
import dev.natsu.core.CSelect
import dev.natsu.core.CSelfAtom
import dev.natsu.core.CStateGet
import dev.natsu.core.CStateLet
import dev.natsu.core.CStateSet
import dev.natsu.core.CStrictArgument
import dev.natsu.core.CStringAtom
import dev.natsu.core.CSuperAtom
import dev.natsu.core.CTextPart
import dev.natsu.core.CThrow
import dev.natsu.core.CTrait
import dev.natsu.core.CTuple
import dev.natsu.core.CTuplePattern
import dev.natsu.core.CUnary
import dev.natsu.core.CUnitAtom
import dev.natsu.core.CValue
import dev.natsu.core.CVarAtom
import dev.natsu.core.CVarPattern
import dev.natsu.core.CWildcardPattern
import dev.natsu.core.COrPattern
import dev.natsu.core.CCtorPattern
import dev.natsu.core.CLiteralPattern
import dev.natsu.core.CoreProgram
import dev.natsu.syntax.Span
import dev.natsu.type.TApp
import dev.natsu.type.TConst
import dev.natsu.type.Type
import dev.natsu.type.TypeOps

class CpsLowering(private val program: CoreProgram) {
    private data class CaseInfo(val enumName: String, val tag: Int, val case: CEnumCase)

    private val classes: Map<String, CClass> = program.classes.associateBy { it.name }
    private val traits: Map<String, CTrait> = program.traits.associateBy { it.name }
    private val enums: Map<String, CEnum> = program.enums.associateBy { it.name }
    private val functions: Map<String, CFunction> = program.functions.associateBy { it.name }
    private val callGraph: Map<String, Set<String>> = program.functions.associate { function ->
        function.name to program.functions
            .filter { other -> mentions(function.body, other.name) }
            .map { it.name }
            .toSet()
    }
    private val functionAbis: Map<String, Abi> = program.functions.associate { function ->
        function.name to if (AbiAnalysis.of(function.row) == Abi.CPS || function.tailrec) {
            AbiAnalysis.of(function.row)
        } else if (isRecursive(function.name, callGraph)) {
            Abi.CPS
        } else {
            Abi.DIRECT
        }
    }

    private fun isRecursive(name: String, graph: Map<String, Set<String>>): Boolean {
        val seen = linkedSetOf<String>()
        val pending = ArrayDeque(graph[name].orEmpty())
        while (pending.isNotEmpty()) {
            val next = pending.removeFirst()
            if (next == name) return true
            if (seen.add(next)) pending.addAll(graph[next].orEmpty())
        }
        return false
    }
    private val objects: Map<String, dev.natsu.core.CObject> = program.objects.associateBy { it.name }
    private val localObjectMethods = linkedMapOf<String, List<dev.natsu.core.CMethod>>()
    private val exposes: Map<String, CExpose> = program.exposes.associateBy { it.name }
    private val values: Map<String, CValue> = program.values.associateBy { it.name }
    private val valueNames: Set<String> = linkedSetOf<String>().also { names ->
        program.values.forEach { value ->
            names.add(value.name)
            value.pattern?.let { pattern -> names.addAll(patternNames(pattern)) }
        }
    }
    private val enumCases: Map<String, CaseInfo> = linkedMapOf<String, CaseInfo>().also { cases ->
        program.enums.forEach { declaration ->
            declaration.cases.forEachIndexed { tag, case ->
                cases[case.name] = CaseInfo(declaration.name, tag, case)
            }
        }
    }

    private val builtins = Builtins.byName.keys
    private val effectOperations: Set<String> = linkedSetOf<String>().also { operations ->
        program.effects.forEach { effect -> effect.operations.forEach { operations.add(it.name) } }
    }
    private var fresh = 0

    private sealed interface Binding {
        data class Local(val name: String, val byName: Boolean = false) : Binding
        data class Field(val owner: String, val name: String, val lazy: Boolean = false) : Binding
        data class Lazy(val name: String) : Binding
        data class ObjectValue(val name: String, val literal: CpsObjectLiteral) : Binding
        data class Method(val receiver: Atom?,
                          val owner: String,
                          val traitOwner: String?,
                          val name: String,
                          val superCall: Boolean,
                          val enclosing: String?,
                          val type: Type? = null) : Binding
        data class State(val key: String) : Binding
        data object Resume : Binding
    }

    private class Context(val bindings: Map<String, Binding>, val self: String?) {
        fun with(entries: Map<String, Binding>): Context = Context(bindings + entries, self)

        fun withLocals(names: Iterable<String>): Context {
            if (names.none()) return this
            return Context(bindings + names.associateWith { Binding.Local(it) }, self)
        }
    }

    fun lower(): CpsProgram = CpsProgram(
        functions = program.functions.map { lowerFunction(it) },
        classes = program.classes.map { lowerClass(it) },
        traits = program.traits.map { lowerTrait(it) },
        enums = program.enums.map { lowerEnum(it) },
        objects = program.objects.map { lowerObject(it) },
        exposes = program.exposes.map { lowerExpose(it) },
        values = program.values.map { lowerValue(it) },
    )

    private fun lowerFunction(function: CFunction): CpsFunction = CpsFunction(
        function.name,
        functionAbis.getValue(function.name),
        function.params.map { CpsParam(it.name, it.type, it.byName) },
        function.resultType,
        lowerExpr(function.body, Context(paramBindings(function.params), null)),
        function.span,
        function.tailrec,
    )

    private fun mentions(expression: CExpr, name: String): Boolean = when (expression) {
        is CAtomExpr        -> mentions(expression.atom, name)
        is CLet             -> mentions(expression.value, name) || mentions(expression.body, name)
        is CLazyLet         -> mentions(expression.value, name) || mentions(expression.body, name)
        is CLetPattern      -> mentions(expression.value, name) || mentions(expression.body, name)
        is CLetFun          -> mentions(expression.rest, name)
        is CSeq             -> mentions(expression.head, name) || mentions(expression.tail, name)
        is CIf              -> mentions(expression.condition, name) ||
            mentions(expression.thenBranch, name) || mentions(expression.elseBranch, name)
        is CApply           -> (expression.callee is CVarAtom && expression.callee.name == name) ||
            mentions(expression.callee, name) || expression.arguments.any { argument -> mentions(argument, name) }
        is CTuple           -> expression.elements.any { mentions(it, name) }
        is CSelect          -> (expression.receiver is CSelfAtom && expression.name == name) ||
            mentions(expression.receiver, name)
        is CIndex           -> mentions(expression.receiver, name)
        is CUnary           -> mentions(expression.operand, name)
        is CBinary          -> mentions(expression.left, name) || mentions(expression.right, name)
        is CMatch           -> mentions(expression.scrutinee, name) ||
            expression.branches.any { branch -> branch.guard?.let { mentions(it, name) } == true || mentions(branch.body, name) }
        is CHandle          -> mentions(expression.action, name) || expression.clauses.any { mentions(it.body, name) }
        is CThrow           -> mentions(expression.value, name)
        is CCatch           -> mentions(expression.action, name) || mentions(expression.handler, name)
        is CStateGet        -> false
        is CStateSet        -> mentions(expression.value, name)
        is CStateLet        -> mentions(expression.initial, name) || mentions(expression.body, name)
        is CForce           -> mentions(expression.target, name)
        is CObjectLiteral   -> expression.fields.any { mentions(it.initializer, name) } ||
            expression.methods.any { mentions(it.body, name) }
        is CExposeLiteral   -> expression.members.any { mentions(it.body, name) }
    }

    private fun mentions(atom: CAtom, name: String): Boolean = when (atom) {
        is CLambdaAtom  -> mentions(atom.body, name)
        is CStringAtom  -> atom.parts.any { part ->
            when (part) {
                is CInterpolationPart -> mentions(part.atom, name)
                is CTextPart          -> false
            }
        }
        else            -> false
    }

    private fun mentions(argument: CArgument, name: String): Boolean = when (argument) {
        is CStrictArgument   -> mentions(argument.atom, name)
        is CDeferredArgument -> mentions(argument.expression, name)
    }

    private fun lowerValue(value: CValue): CpsValue {
        if (value.lazy && value.pattern != null) throw unsupported(value.span, "lazy destructuring values")
        val names = value.pattern?.let { patternNames(it) }.orEmpty()
        val pattern = value.pattern?.let { lowerPattern(it) ?: throw unsupported(value.span, "top-level pattern") }
        val bindings = names
        val name = if (value.pattern != null) names.firstOrNull() ?: value.name else value.name
        val initializer = if (value.lazy) {
            ReturnTerm(lazyClosure(lowerExpr(value.value, Context(emptyMap(), null)), value.type))
        } else {
            lowerExpr(value.value, Context(emptyMap(), null))
        }
        return CpsValue(name,
                        value.type,
                        initializer,
                        value.span,
                        pattern,
                        bindings,
                        value.lazy)
    }

    private fun lowerClass(declaration: CClass): CpsClass {
        val params = declaration.params.map { CpsParam(it.name, it.type, it.byName) }
        val constructorFields = declaration.params.filter { it.isField }.map { CpsParam(it.name, it.type, it.byName) }
        val parameters = Context(declaration.params.associate { it.name to Binding.Local(it.name, it.byName) }, declaration.name)
        var fieldContext = parameters
        declaration.params.filter { it.isField }.forEach { parameter ->
            fieldContext = fieldContext.with(mapOf(parameter.name to Binding.Field(declaration.name, parameter.name, parameter.byName)))
        }
        val fields = declaration.fields.map { field ->
            val lowered = if (field.lazy) {
                CpsField(field.name,
                         field.type,
                         ReturnTerm(lazyClosure(lowerExpr(field.initializer, fieldContext), field.type)),
                         field.span,
                         true)
            } else {
                CpsField(field.name, field.type, lowerExpr(field.initializer, fieldContext), field.span)
            }
            fieldContext = fieldContext.with(mapOf(field.name to Binding.Field(declaration.name, field.name, field.lazy)))
            lowered
        }
        val methodContext = Context(
            declaration.params.filter { it.isField }.associate { it.name to Binding.Field(declaration.name, it.name, it.byName) } +
                declaration.fields.associate { it.name to Binding.Field(declaration.name, it.name, it.lazy) },
            declaration.name,
        )
        val parent = declaration.parent?.let { parent ->
            CpsParent(parent.name, parent.arguments.map { lowerExpr(it, parameters) }, parent.span)
        }
        return CpsClass(declaration.name,
                        params,
                        constructorFields,
                        parent,
                        declaration.traits,
                        fields,
                        declaration.methods.map { lowerMethod(it, methodContext) },
                        declaration.span,
                        declaration.abstractMethods.map { lowerSignature(it) })
    }

    private fun lowerTrait(declaration: CTrait): CpsTrait = CpsTrait(
        declaration.name,
        declaration.methods.map { lowerMethod(it, Context(emptyMap(), declaration.name)) },
        declaration.span,
        declaration.abstractMethods.map { lowerSignature(it) },
        declaration.parents,
    )

    private fun lowerObject(declaration: dev.natsu.core.CObject): CpsObject {
        val owner = objectOwner(declaration.name)
        var fieldContext = Context(emptyMap(), owner)
        val fields = declaration.fields.map { field ->
            val initializer = if (field.lazy) {
                ReturnTerm(lazyClosure(lowerExpr(field.initializer, fieldContext), field.type))
            } else {
                lowerExpr(field.initializer, fieldContext)
            }
            val lowered = CpsField(field.name, field.type, initializer, field.span, field.lazy)
            fieldContext = fieldContext.with(mapOf(field.name to Binding.Field(owner, field.name, field.lazy)))
            lowered
        }
        val methodContext = Context(declaration.fields.associate { it.name to Binding.Field(owner, it.name, it.lazy) }, owner)
        val parent = declaration.parent?.let { parent ->
            CpsParent(parent.name, parent.arguments.map { lowerExpr(it, Context(emptyMap(), null)) }, parent.span)
        }
        return CpsObject(declaration.name,
                         parent,
                         declaration.traits,
                         fields,
                         declaration.methods.map { lowerMethod(it, methodContext) },
                         declaration.span)
    }

    private fun objectOwner(name: String): String = "$name\$Object"

    private fun fieldBindings(owner: String): Map<String, Binding> {
        val bindings = linkedMapOf<String, Binding>()
        var current = classes[owner]
        while (current != null) {
            current.params.filter { it.isField }.forEach { parameter ->
                bindings.putIfAbsent(parameter.name, Binding.Field(current.name, parameter.name))
            }
            current.fields.forEach { field ->
                bindings.putIfAbsent(field.name, Binding.Field(current.name, field.name, field.lazy))
            }
            current = current.parent?.let { classes[it.name] }
        }
        return bindings
    }

    private fun lowerExpose(declaration: CExpose): CpsExpose {
        val params = declaration.params.map { CpsParam(it.name, it.type, it.byName) }
        val context = Context(params.associate { it.name to Binding.Field(declaration.name, it.name) }, declaration.name)
        val target = nominal(declaration.targetType)
            ?: throw unsupported(declaration.span, "expose target is not nominal")
        return CpsExpose(declaration.name,
                         params,
                         declaration.hasParameterList,
                         declaration.members.map { lowerMethod(it, context) },
                         target,
                         declaration.span)
    }

    private fun lowerSignature(signature: dev.natsu.core.CMethodSignature): CpsMethodSignature =
        CpsMethodSignature(signature.name,
                           AbiAnalysis.of(signature.row),
                           signature.params.map { CpsParam(it.name, it.type) },
                           signature.resultType,
                           signature.span)

    private fun lowerEnum(declaration: CEnum): CpsEnum = CpsEnum(
        declaration.name,
        declaration.traits,
        declaration.cases.mapIndexed { tag, case -> CpsEnumCase(case.name, tag, case.fields.map { CpsParam(it.name, it.type) }, case.span) },
        declaration.methods.map { lowerMethod(it, Context(emptyMap(), declaration.name)) },
        declaration.span,
    )

    private fun lowerMethod(method: CMethod, outer: Context): CpsMethod {
        var context = method.params.fold(outer) { current, parameter ->
            current.with(mapOf(parameter.name to Binding.Local(parameter.name, parameter.byName)))
        }
        val owner = context.self
        if (owner != null && context.bindings[method.name] == null) {
            context = context.with(mapOf(method.name to Binding.Method(
                SelfAtom(TConst(owner)),
                owner,
                if (owner in traits) owner else null,
                method.name,
                superCall = false,
                enclosing = null,
            )))
        }
        return CpsMethod(method.name,
                         methodAbi(method, owner),
                         method.params.map { CpsParam(it.name, it.type, it.byName) },
                         method.resultType,
                         lowerExpr(method.body, context),
                         method.span,
                         method.tailrec)
    }

    private fun methodAbi(method: CMethod, owner: String?): Abi {
        val base = AbiAnalysis.of(method.row)
        if (base == Abi.CPS || method.tailrec) return base
        return if (mentions(method.body, method.name)) Abi.CPS else base
    }

    private fun paramBindings(params: List<dev.natsu.core.CParam>): Map<String, Binding>
        = params.associate { it.name to Binding.Local(it.name, it.byName) }

    private fun lowerExpr(expression: CExpr, context: Context): Term = lower(expression, context) { ReturnTerm(it) }

    private fun lower(expression: CExpr, context: Context, cont: (Atom) -> Term): Term = when (expression) {
        is CAtomExpr    -> cont(lowerAtom(expression.atom, context))
        is CLet         -> {
            val method = lowerMethodLet(expression, context, cont)
            method ?: lower(expression.value, context) { value ->
                val binding = if (value is ObjectLiteralAtom) {
                    Binding.ObjectValue(expression.name, value.literal)
                } else {
                    Binding.Local(expression.name)
                }
                LetTerm(expression.name, value, lower(expression.body, context.with(mapOf(expression.name to binding)), cont))
            }
        }
        is CLetPattern  -> lower(expression.value, context) { value ->
            val scrutinee = freshName()
            val inner = context.withLocals(patternNames(expression.pattern))
            val branch = BranchTerm(lowerPattern(expression.pattern), null, lower(expression.body, inner, cont), expression.span)
            LetTerm(scrutinee,
                    value,
                    MatchTerm(VarAtom(scrutinee, expression.value.type), listOf(branch), expression.span))
        }
        is CSeq         -> lower(expression.head, context) { _ -> lower(expression.tail, context, cont) }
        is CIf          -> IfTerm(lowerAtom(expression.condition, context),
                                  lower(expression.thenBranch, context, cont),
                                  lower(expression.elseBranch, context, cont))
        is CApply       -> lowerCall(expression, context, cont)
        is CTuple       -> cont(TupleAtom(expression.elements.map { lowerAtom(it, context) }, expression.type))
        is CSelect      -> cont(field(expression, context))
        is CIndex       -> cont(IndexAtom(lowerAtom(expression.receiver, context), expression.index, expression.type))
        is CUnary       -> cont(PrimAtom(UnaryOperatorPrim(expression.operator),
                                         listOf(lowerAtom(expression.operand, context)),
                                         expression.type))
        is CBinary      -> cont(PrimAtom(BinaryOperatorPrim(expression.operator),
                                         listOf(lowerAtom(expression.left, context), lowerAtom(expression.right, context)),
                                         expression.type))
        is CMatch       -> {
            val scrutinee = lowerAtom(expression.scrutinee, context)
            val branches = expression.branches.map { branch ->
                val inner = context.withLocals(patternNames(branch.pattern))
                BranchTerm(lowerPattern(branch.pattern),
                           branch.guard?.let { lower(it, inner) { atom -> ReturnTerm(atom) } },
                           lower(branch.body, inner, cont),
                           branch.span)
            }
            MatchTerm(scrutinee, branches, expression.span)
        }
        is CHandle      -> {
            val action = lowerExpr(expression.action, context)
            val clauses = expression.clauses.map { clause ->
                val inner = context.withLocals(clause.params + "resume").with(mapOf("resume" to Binding.Resume))
                ClauseTerm(clause.operation, clause.params, lowerExpr(clause.body, inner), clause.span)
            }
            val result = freshName()
            HandleTerm(action,
                       clauses,
                       result,
                       cont(VarAtom(result, expression.type)),
                       expression.span,
                       singleShotHandler(clauses))
        }
        is CThrow       -> ThrowTerm(lowerAtom(expression.value, context), expression.span)
        is CCatch       -> {
            val action = lowerExpr(expression.action, context)
            val binding = if (expression.binding == "_") freshName() else expression.binding
            val handlerContext = context.withLocals(listOf(binding))
            val handler = lowerExpr(expression.handler, handlerContext)
            val result = freshName()
            val clauses = listOf(ClauseTerm("\$throw", listOf(binding), handler, expression.span))
            HandleTerm(action,
                       clauses,
                       result,
                       cont(VarAtom(result, expression.type)),
                       expression.span,
                       singleShotHandler(clauses))
        }
        is CStateGet    -> {
            val binding = context.bindings[expression.name] as? Binding.State
                ?: throw unsupported(expression.span, "state bindings")
            cont(StateGetAtom(binding.key, expression.type, expression.span))
        }
        is CStateSet    -> {
            val binding = context.bindings[expression.name] as? Binding.State
                ?: throw unsupported(expression.span, "state bindings")
            StateSetTerm(binding.key,
                         lowerAtom(expression.value, context),
                         cont(UnitAtom(expression.type)),
                         expression.span)
        }
        is CStateLet    -> {
            val key = freshName()
            StateLetTerm(key,
                         lowerExpr(expression.initial, context),
                         lower(expression.body,
                               context.with(mapOf(expression.name to Binding.State(key))),
                               cont),
                         expression.span)
        }
        is CForce       -> {
            val target = lowerAtom(expression.target, context)
            if (target is ForceAtom) {
                cont(target)
            } else {
                val result = freshName()
                CallTerm(FunctionCall(target, Abi.CPS, expression.type),
                         emptyList(),
                         ContLam(result, cont(VarAtom(result, expression.type))),
                         expression.span)
            }
        }
        is CLazyLet     -> {
            val body = lowerExpr(expression.value, context)
            LetTerm(expression.name,
                    lazyClosure(body, expression.value.type),
                    lower(expression.body,
                          context.with(mapOf(expression.name to Binding.Lazy(expression.name))),
                          cont))
        }
        is CLetFun      -> {
            val functionType = dev.natsu.type.TFun(expression.params.map { it.type },
                                                   expression.resultType,
                                                   expression.row)
            val abi = AbiAnalysis.of(expression.row)
            val params = expression.params.map { CpsParam(it.name, it.type) }
            val inner = context.withLocals(expression.params.map { it.name } + expression.name)
            val closure = CpsClosure(freshName(),
                                     abi,
                                     params,
                                     lowerExpr(expression.body, inner),
                                     functionType,
                                     expression.name,
                                     expression.tailrec)
            LetTerm(expression.name,
                    ClosureAtom(closure, functionType),
                    lower(expression.rest, context.withLocals(listOf(expression.name)), cont))
        }
        is CObjectLiteral -> lowerObjectLiteral(expression, context, cont)
        is CExposeLiteral -> lowerExposeLiteral(expression, context, cont)
    }

    private fun singleShotHandler(clauses: List<ClauseTerm>): Boolean
        = clauses.all { resumeCount(it.body, nested = false) <= 1 }

    private fun resumeCount(term: Term, nested: Boolean): Int = when (term) {
        is ReturnTerm   -> 0
        is LetTerm      -> resumeCount(term.body, nested)
        is IfTerm       -> resumeCount(term.thenTerm, nested) + resumeCount(term.elseTerm, nested)
        is MatchTerm    -> term.branches.sumOf { branch ->
            (branch.guard?.let { resumeCount(it, nested) } ?: 0) + resumeCount(branch.body, nested)
        }
        is CallTerm     -> (term.continuation as? ContLam)?.let { resumeCount(it.body, nested) } ?: 0
        is PerformTerm  -> (term.continuation as? ContLam)?.let { resumeCount(it.body, nested) } ?: 0
        is ResumeTerm   -> (if (nested) 2 else 1) +
            ((term.continuation as? ContLam)?.let { resumeCount(it.body, nested) } ?: 0)
        is HandleTerm   -> resumeCount(term.action, nested = true) + resumeCount(term.body, nested)
        is ThrowTerm    -> 0
        is StateLetTerm -> resumeCount(term.initial, nested) + resumeCount(term.body, nested)
        is StateSetTerm -> resumeCount(term.continuation, nested)
    }

    private fun lowerObjectLiteral(expression: CObjectLiteral, context: Context, cont: (Atom) -> Term): Term {
        val owner = freshName()
        val captures = arrayListOf<Atom>()
        val captureBindings = linkedMapOf<String, Binding>()
        context.bindings.forEach { (name, binding) ->
            when (binding) {
                is Binding.Local     -> {
                    captureBindings[name] = Binding.Field(owner, "c${captures.size}")
                    captures.add(VarAtom(name, TConst("Object")))
                }
                is Binding.Lazy      -> {
                    captureBindings[name] = Binding.Field(owner, "c${captures.size}")
                    captures.add(ForceAtom(VarAtom(name, TConst("Object")), TConst("Object")))
                }
                is Binding.Field     -> {
                    captureBindings[name] = Binding.Field(owner, "c${captures.size}")
                    val field = FieldAtom(SelfAtom(TConst(binding.owner)), binding.owner, binding.name, TConst("Object"))
                    captures.add(if (binding.lazy) ForceAtom(field, TConst("Object")) else field)
                }
                else                 -> captureBindings[name] = binding
            }
        }
        val captured = context.with(captureBindings)
        var fieldContext = captured
        val fields = expression.fields.map { field ->
            val initializer = if (field.lazy) {
                ReturnTerm(lazyClosure(lowerExpr(field.initializer, fieldContext), field.type))
            } else {
                lowerExpr(field.initializer, fieldContext)
            }
            val lowered = CpsField(field.name, field.type, initializer, field.span, field.lazy)
            fieldContext = fieldContext.with(mapOf(field.name to Binding.Field(owner, field.name, field.lazy)))
            lowered
        }
        val methodContext = Context(fieldContext.bindings +
                                    (expression.parent?.let { fieldBindings(it.name) } ?: emptyMap()), owner)
        localObjectMethods[owner] = expression.methods
        val methods = expression.methods.map { lowerMethod(it, methodContext) }
        val parent = expression.parent
        val parentArguments = parent?.arguments?.map { argument ->
            val atom = argument as? CAtomExpr
                ?: throw unsupported(expression.span, "complex local object parent arguments")
            lowerAtom(atom.atom, context)
        }.orEmpty()
        val literal = CpsObjectLiteral(owner,
                                       parent?.name,
                                       parentArguments,
                                       fields,
                                       methods,
                                       captures,
                                       expression.type,
                                       expression.span)
        return cont(ObjectLiteralAtom(literal, expression.type))
    }

    private fun lowerExposeLiteral(expression: CExposeLiteral, context: Context, cont: (Atom) -> Term): Term {
        val owner = freshName()
        val target = nominal(expression.targetType)
            ?: throw unsupported(expression.span, "expose target is not nominal")
        val caps = arrayListOf<Atom>()
        val bindings = linkedMapOf<String, Binding>()
        context.bindings.forEach { (name, binding) ->
            when (binding) {
                is Binding.Local     -> {
                    bindings[name] = Binding.Field(owner, "c${caps.size}")
                    caps.add(VarAtom(name, TConst("Object")))
                }
                is Binding.Lazy      -> {
                    bindings[name] = Binding.Field(owner, "c${caps.size}")
                    caps.add(ForceAtom(VarAtom(name, TConst("Object")), TConst("Object")))
                }
                is Binding.Field     -> {
                    bindings[name] = Binding.Field(owner, "c${caps.size}")
                    val field = FieldAtom(SelfAtom(TConst(binding.owner)), binding.owner, binding.name, TConst("Object"))
                    caps.add(if (binding.lazy) ForceAtom(field, TConst("Object")) else field)
                }
                else                 -> bindings[name] = binding
            }
        }
        val params = expression.params.map { CpsParam(it.name, it.type) }
        params.forEach { parameter -> bindings[parameter.name] = Binding.Field(owner, parameter.name) }
        val memberContext = Context(bindings, owner)
        val members = expression.members.map { lowerMethod(it, memberContext) }
        val literal = CpsExposeLiteral(owner,
                                       params,
                                       expression.hasParameterList,
                                       members,
                                       target,
                                       caps,
                                       expression.type,
                                       expression.span)
        val factory = params.isNotEmpty() || expression.hasParameterList
        if (!factory) return cont(ExposeLiteralAtom(literal, expression.type))
        val functionType = dev.natsu.type.TFun(params.map { it.type },
                                               expression.targetType,
                                               dev.natsu.type.ClosedRow(emptySet()))
        val result = freshName()
        val body = CallTerm(ExposeLiteralCall(literal, expression.targetType),
                            params.map { VarAtom(it.name, it.type) },
                            ContLam(result, ReturnTerm(VarAtom(result, expression.targetType))))
        return cont(ClosureAtom(CpsClosure(freshName(), Abi.DIRECT, params, body, functionType), functionType))
    }

    private fun lowerCall(expression: CApply, context: Context, cont: (Atom) -> Term): Term {
        val operation = (expression.callee as? CVarAtom)?.name
        val resume = operation != null && context.bindings[operation] is Binding.Resume
        if (resume) {
            return lowerArguments(expression.arguments, null, 0, context, emptyList()) { arguments ->
                val result = freshName()
                ResumeTerm(arguments.firstOrNull() ?: UnitAtom(TConst("Unit")),
                           ContLam(result, cont(VarAtom(result, expression.type))))
            }
        }
        if (operation != null && operation in effectOperations) {
            return lowerArguments(expression.arguments, null, 0, context, emptyList()) { arguments ->
                val result = freshName()
                PerformTerm(operation,
                            arguments,
                            ContLam(result, cont(VarAtom(result, expression.type))),
                            expression.span)
            }
        }
        val target = callTarget(expression.callee, expression.type, context, expression.span)
        val parameters = targetParameters(target)
        return lowerArguments(expression.arguments, parameters, 0, context, emptyList()) { arguments ->
            val result = freshName()
            val declaredResult = (target as? StaticCall)?.let { functions[it.name]?.resultType }
            val value = coerceResult(VarAtom(result, expression.type), expression.type, declaredResult)
            CallTerm(target, arguments, ContLam(result, cont(value)), expression.span)
        }
    }

    private fun targetParameters(target: CallTarget): List<CpsParam>? = when (target) {
        is StaticCall        -> functions[target.name]?.params?.map { CpsParam(it.name, it.type, it.byName) }
        is MethodCall        -> methodParameters(target.owner, target.name)?.map { CpsParam(it.name, it.type, it.byName) }
        is SuperCall         -> {
            val traitParams = target.traitOwner?.let { owner ->
                traits[owner]?.methods?.firstOrNull { it.name == target.name }?.params
            }
            traitParams?.map { CpsParam(it.name, it.type, it.byName) }
                ?: methodParameters(target.enclosing, target.name)?.map { CpsParam(it.name, it.type, it.byName) }
        }
        is ClassConstruction -> classes[target.name]?.params?.map { CpsParam(it.name, it.type, it.byName) }
        is ExposeCall        -> exposes[target.name]?.params?.map { CpsParam(it.name, it.type, it.byName) }
        is ExposeLiteralCall -> target.literal.params.map { CpsParam(it.name, it.type, it.byName) }
        is EnumConstruction  -> enumCases.values
            .firstOrNull { it.enumName == target.enumName && it.tag == target.tag }
            ?.case?.fields?.map { CpsParam(it.name, it.type, it.byName) }
        is FunctionCall      -> (TypeOps.prune(target.callee.type) as? dev.natsu.type.TFun)
            ?.params?.mapIndexed { index, type -> CpsParam("p$index", type) }
        is BuiltinCall       -> null
    }

    private fun lowerArguments(arguments: List<CArgument>,
                               parameters: List<CpsParam>?,
                               index: Int,
                               context: Context,
                               values: List<Atom>,
                               cont: (List<Atom>) -> Term): Term {
        if (index == arguments.size) return cont(values)
        val next = index + 1
        val parameter = parameters?.getOrNull(index)
        val deferred = parameter?.byName == true
        return when (val argument = arguments[index]) {
            is CStrictArgument   -> {
                val atom = lowerAtom(argument.atom, context)
                val value = if (deferred) thunk(ReturnTerm(atom), argument.atom.type, context)
                            else coerceArgument(atom, parameter?.type)
                lowerArguments(arguments, parameters, next, context, values + value, cont)
            }
            is CDeferredArgument -> {
                if (deferred) {
                    val value = thunk(lowerExpr(argument.expression, context), argument.expression.type, context)
                    lowerArguments(arguments, parameters, next, context, values + value, cont)
                } else {
                    lower(argument.expression, context) { atom ->
                        coerceArgument(atom, parameter?.type).let { coerced ->
                            lowerArguments(arguments, parameters, next, context, values + coerced, cont)
                        }
                    }
                }
            }
        }
    }

    private fun coerceResult(atom: Atom, expected: Type, expectedSource: Type?): Atom {
        val expectedFunction = TypeOps.prune(expected) as? dev.natsu.type.TFun ?: return atom
        val actualFunction = expectedSource?.let { TypeOps.prune(it) } as? dev.natsu.type.TFun ?: return atom
        val expectedAbi = AbiAnalysis.of(expectedFunction.row)
        val actualAbi = AbiAnalysis.of(actualFunction.row)
        if (expectedAbi == actualAbi) return atom
        return wrapFunctionAbi(atom, expectedFunction, expectedAbi, actualAbi)
    }

    private fun wrapFunctionAbi(atom: Atom, expected: dev.natsu.type.TFun, expectedAbi: Abi, actualAbi: Abi): Atom {
        val parameters = expected.params.mapIndexed { index, type -> CpsParam("c$index", type) }
        val result = freshName()
        val call = CallTerm(FunctionCall(atom, actualAbi, expected.result),
                            parameters.map { VarAtom(it.name, it.type) },
                            ContLam(result, ReturnTerm(VarAtom(result, expected.result))))
        return ClosureAtom(CpsClosure(freshName(), expectedAbi, parameters, call, expected), expected)
    }

    // Generic effect-polymorphic parameters compile as CPS; lift a direct function argument at the call site.
    private fun coerceArgument(atom: Atom, expected: Type?): Atom {
        val expectedType = expected?.let { TypeOps.prune(it) } as? dev.natsu.type.TFun ?: return atom
        if (AbiAnalysis.of(expectedType.row) != Abi.CPS) return atom
        val actualType = TypeOps.prune(atom.type) as? dev.natsu.type.TFun ?: return atom
        if (AbiAnalysis.of(actualType.row) != Abi.DIRECT) return atom
        val parameters = actualType.params.mapIndexed { index, type -> CpsParam("c$index", type) }
        val result = freshName()
        val body = CallTerm(FunctionCall(atom, Abi.DIRECT, actualType.result),
                            parameters.map { VarAtom(it.name, it.type) },
                            ContLam(result, ReturnTerm(VarAtom(result, actualType.result))))
        return ClosureAtom(CpsClosure(freshName(), Abi.CPS, parameters, body, expectedType), expectedType)
    }

    private fun thunk(body: Term, type: Type, context: Context): Atom {
        val functionType = dev.natsu.type.TFun(emptyList(), type, dev.natsu.type.ClosedRow(emptySet()))
        return ClosureAtom(CpsClosure(freshName(), Abi.CPS, emptyList(), body, functionType), functionType)
    }

    private fun lazyClosure(body: Term, type: Type): Atom {
        val functionType = dev.natsu.type.TFun(emptyList(), type, dev.natsu.type.ClosedRow(emptySet()))
        return LazyAtom(CpsClosure(freshName(), Abi.CPS, emptyList(), body, functionType))
    }

    private fun exposeFunctionValue(expose: CExpose, type: Type): Atom {
        val functionType = TypeOps.prune(type) as? dev.natsu.type.TFun
            ?: throw unsupported(null, "non-function expose factory types")
        val result = freshName()
        val params = expose.params.map { CpsParam(it.name, it.type, it.byName) }
        val body = CallTerm(ExposeCall(expose.name, expose.targetType),
                            params.map { VarAtom(it.name, it.type) },
                            ContLam(result, ReturnTerm(VarAtom(result, expose.targetType))))
        return ClosureAtom(CpsClosure(freshName(), Abi.DIRECT, params, body, functionType), functionType)
    }

    private fun classConstructorValue(declaration: dev.natsu.core.CClass, type: Type): Atom {
        val functionType = TypeOps.prune(type) as? dev.natsu.type.TFun
            ?: dev.natsu.type.TFun(declaration.params.map { it.type },
                                   TConst(declaration.name),
                                   dev.natsu.type.ClosedRow(emptySet()))
        val params = declaration.params.map { CpsParam(it.name, it.type, it.byName) }
        val result = freshName()
        val body = CallTerm(ClassConstruction(declaration.name, functionType.result),
                            params.map { VarAtom(it.name, it.type) },
                            ContLam(result, ReturnTerm(VarAtom(result, functionType.result))))
        return ClosureAtom(CpsClosure(freshName(), Abi.DIRECT, params, body, functionType), functionType)
    }

    private fun methodParameters(owner: String, name: String): List<dev.natsu.core.CParam>? {
        localObjectMethods[owner]?.firstOrNull { it.name == name }?.let { return it.params }
        if (owner.endsWith("\$Object")) {
            val declaration = objects[owner.removeSuffix("\$Object")]
            declaration?.methods?.firstOrNull { it.name == name }?.let { return it.params }
            declaration?.traits?.forEach { trait ->
                traits[trait]?.methods?.firstOrNull { it.name == name }?.let { return it.params }
            }
        }
        var current = classes[owner]
        while (current != null) {
            current.methods.firstOrNull { it.name == name }?.let { return it.params }
            current.abstractMethods.firstOrNull { it.name == name }?.let { return it.params }
            current = current.parent?.let { classes[it.name] }
        }
        traits[owner]?.methods?.firstOrNull { it.name == name }?.let { return it.params }
        traits[owner]?.abstractMethods?.firstOrNull { it.name == name }?.let { return it.params }
        enums[owner]?.methods?.firstOrNull { it.name == name }?.let { return it.params }
        return null
    }

    private fun callTarget(callee: CAtom, resultType: Type, context: Context, span: Span): CallTarget
    {
        return when (callee) {
            is CVarAtom     -> {
                if (callee.name in exposes) {
                    val expose = exposes.getValue(callee.name)
                    if (expose.params.isNotEmpty() || expose.hasParameterList) {
                        return ExposeCall(callee.name, resultType)
                    }
                }
                when (val binding = context.bindings[callee.name]) {
                    is Binding.Method -> if (binding.superCall) {
                        SuperCall(binding.enclosing ?: throw unsupported(span, "super outside a class or trait"),
                                  binding.traitOwner,
                                  binding.name,
                                  resultType)
                    } else {
                        MethodCall(binding.receiver ?: throw unsupported(span, "method values"),
                                   binding.owner,
                                   binding.traitOwner,
                                   binding.name,
                                   resultType)
                    }

                    is Binding.Field  -> throw unsupported(span, "calls to field values")
                    is Binding.Lazy   -> {
                        val type = TypeOps.prune(callee.type)
                        if (type is dev.natsu.type.TFun) {
                            FunctionCall(ForceAtom(VarAtom(callee.name, callee.type), callee.type),
                                         AbiAnalysis.of(type.row),
                                         resultType)
                        } else {
                            throw unsupported(span, "calls to lazy values")
                        }
                    }

                    is Binding.State  -> throw unsupported(span, "calls to state values")
                    is Binding.Resume -> throw unsupported(span, "resume used indirectly")
                is Binding.ObjectValue -> throw unsupported(span, "calls to object values")
                    is Binding.Local  -> {
                        val type = TypeOps.prune(callee.type)
                        if (type is dev.natsu.type.TFun) {
                            FunctionCall(VarAtom(callee.name, callee.type), AbiAnalysis.of(type.row), resultType)
                        } else {
                            throw unsupported(span, "calls to local values")
                        }
                    }

                    null              -> globalCallTarget(callee.name, resultType, span)
                }
            }

            is CLambdaAtom  -> {
                val closure = lowerLambda(callee, context) as ClosureAtom
                FunctionCall(closure, closure.closure.abi, resultType)
            }

            is CSuperAtom   -> throw unsupported(span, "super used as a value")
        is CSelfAtom    -> throw unsupported(span, "self used as a value")
            is CUnitAtom    -> throw unsupported(span, "calls to unit literals")
            is CIntAtom     -> throw unsupported(span, "calls to literals")
            is CDoubleAtom  -> throw unsupported(span, "calls to literals")
            is CBoolAtom    -> throw unsupported(span, "calls to literals")
            is CCharAtom    -> throw unsupported(span, "calls to literals")
            is CStringAtom  -> throw unsupported(span, "calls to literals")
        }
    }

    private fun lowerMethodLet(expression: CLet, context: Context, cont: (Atom) -> Term): Term? {
        val select = tailSelect(expression.value) ?: return null
        if (TypeOps.prune(select.type) !is dev.natsu.type.TFun) return null
        return lowerMethodChain(expression.value, expression.name, expression.body, context, cont)
    }

    private fun lowerMethodChain(value: CExpr,
                                 target: String,
                                 body: CExpr,
                                 context: Context,
                                 cont: (Atom) -> Term): Term?
    {
        return when (value) {
            is CSelect -> {
                val binding = methodBinding(value, context) ?: return null
                lower(body, context.with(mapOf(target to binding)), cont)
            }

            is CLet     -> {
                val select = tailSelect(value.body) ?: return null
                if (TypeOps.prune(select.type) !is dev.natsu.type.TFun) return null
                val nested = lowerMethodChain(value.body, target, body, context.withLocals(listOf(value.name)), cont) ?: return null
                lower(value.value, context) { atom -> LetTerm(value.name, atom, nested) }
            }

            else        -> null
        }
    }

    private fun tailSelect(expression: CExpr): CSelect? = when (expression) {
        is CSelect -> expression
        is CLet     -> tailSelect(expression.body)
        else        -> null
    }

    private fun methodBinding(expression: CSelect, context: Context): Binding.Method? {
        val superReceiver = expression.receiver as? CSuperAtom
        if (superReceiver != null) {
            return Binding.Method(null,
                                  "",
                                  superReceiver.traitName,
                                  expression.name,
                                  superCall = true,
                                  enclosing = context.self ?: throw unsupported(expression.span, "super outside a class or trait"))
        }
        val receiver = lowerAtom(expression.receiver, context)
        val objectValue = (expression.receiver as? CVarAtom)?.let { context.bindings[it.name] as? Binding.ObjectValue }
        if (objectValue != null) {
            if (objectValue.literal.methods.none { it.name == expression.name }) return null
            return Binding.Method(receiver,
                                  objectValue.literal.owner,
                                  null,
                                  expression.name,
                                  superCall = false,
                                  enclosing = null,
                                  type = expression.type)
        }
        if (receiver is ObjectAtom) {
            val objectDeclaration = objects[receiver.objectName] ?: return null
            val member = objectDeclaration.methods.any { it.name == expression.name } ||
                objectDeclaration.traits.any { trait -> traits[trait]?.methods?.any { it.name == expression.name } == true }
            if (!member) return null
            return Binding.Method(receiver,
                                  objectOwner(receiver.objectName),
                                  null,
                                  expression.name,
                                  superCall = false,
                                  enclosing = null,
                                  type = expression.type)
        }
        val owner = nominal(expression.receiver.type) ?: return null
        if (!isMethod(owner, expression.name)) return null
        return Binding.Method(receiver,
                              owner,
                              if (owner in traits) owner else null,
                              expression.name,
                              superCall = false,
                              enclosing = null,
                              type = expression.type)
    }

    private fun isMethod(owner: String, name: String): Boolean {
        var current = classes[owner]
        while (current != null) {
            if (current.methods.any { it.name == name } || current.abstractMethods.any { it.name == name }) return true
            current.traits.forEach { trait ->
                if (traits[trait]?.methods?.any { it.name == name } == true ||
                    traits[trait]?.abstractMethods?.any { it.name == name } == true) return true
            }
            current = current.parent?.let { classes[it.name] }
        }
        if (traits[owner]?.methods?.any { it.name == name } == true) return true
        if (traits[owner]?.abstractMethods?.any { it.name == name } == true) return true
        return enums[owner]?.methods?.any { it.name == name } == true
    }

    private fun globalCallTarget(name: String, resultType: Type, span: Span): CallTarget {
        enumCases[name]?.let { case ->
            return EnumConstruction(case.enumName, case.tag, resultType)
        }
        return when {
            name in builtins -> BuiltinCall(name, resultType)
            name in classes  -> ClassConstruction(name, resultType)
            name in functions -> StaticCall(name, functionAbis.getValue(name), resultType)
            name in values   -> {
                val value = values.getValue(name)
                val functionType = TypeOps.prune(value.type) as? dev.natsu.type.TFun
                    ?: throw unsupported(span, "calls to non-function top-level values")
                val global = GlobalAtom(name, value.type)
                val callee = if (value.lazy) ForceAtom(global, value.type) else global
                FunctionCall(callee, AbiAnalysis.of(functionType.row), resultType)
            }
            else             -> throw JvmBackendException("Unknown function '$name'", span)
        }
    }

    private fun field(expression: CSelect, context: Context): Atom {
        val receiver = lowerAtom(expression.receiver, context)
        val objectValue = (expression.receiver as? CVarAtom)?.let { context.bindings[it.name] as? Binding.ObjectValue }
        if (objectValue != null) {
            val field = objectValue.literal.fields.firstOrNull { it.name == expression.name }
            if (field != null) {
                return fieldAccess(receiver, objectValue.literal.owner, expression.name, expression.type, field.lazy)
            }
            val inherited = objectValue.literal.parent?.let { findField(it, expression.name) }
                ?: throw JvmBackendException("Local object '${objectValue.name}' has no field '${expression.name}'", expression.span)
            return fieldAccess(receiver, inherited.first, expression.name, expression.type, inherited.second)
        }
        if (receiver is ObjectAtom) {
            val objectDeclaration = objects[receiver.objectName]
                ?: throw unsupported(expression.span, "unknown object '${receiver.objectName}'")
            val ownField = objectDeclaration.fields.firstOrNull { it.name == expression.name }
            if (ownField != null) {
                return fieldAccess(receiver, objectOwner(receiver.objectName), expression.name, expression.type, ownField.lazy)
            }
            val inherited = objectDeclaration.parent?.let { findField(it.name, expression.name) }
                ?: throw JvmBackendException("Object '${receiver.objectName}' has no field '${expression.name}'", expression.span)
            return fieldAccess(receiver, inherited.first, expression.name, expression.type, inherited.second)
        }
        val owner = nominal(expression.receiver.type)
            ?: throw unsupported(expression.span, "field access on non-nominal receivers")
        val found = findField(owner, expression.name)
            ?: throw JvmBackendException("Dispatching '${expression.name}' through '$owner' needs abstract method support (TODO)",
                                         expression.span)
        return fieldAccess(receiver, found.first, expression.name, expression.type, found.second)
    }

    private fun fieldAccess(receiver: Atom, owner: String, name: String, type: Type, lazy: Boolean): Atom {
        val atom = FieldAtom(receiver, owner, name, if (lazy) TConst("Object") else type)
        return if (lazy) ForceAtom(atom, type) else atom
    }

    private fun nominal(type: Type): String? {
        val name = typeName(type) ?: return null
        return classKey(name) ?: traitKey(name) ?: enumKey(name)
    }

    private fun classKey(name: String): String? = when {
        name in classes -> name
        else            -> classes.keys.firstOrNull { JvmNames.split(it).second == name }
    }

    private fun traitKey(name: String): String? = when {
        name in traits -> name
        else           -> traits.keys.firstOrNull { JvmNames.split(it).second == name }
    }

    private fun enumKey(name: String): String? = when {
        name in enums -> name
        else          -> enums.keys.firstOrNull { JvmNames.split(it).second == name }
    }

    private fun findField(owner: String, name: String): Pair<String, Boolean>? {
        var current = classes[owner]
        while (current != null) {
            current.fields.firstOrNull { it.name == name }?.let { return current.name to it.lazy }
            val parameter = current.params.firstOrNull { it.isField && it.name == name }
            if (parameter != null) return current.name to parameter.byName
            current = current.parent?.let { classes[it.name] }
        }
        return null
    }

    private fun lowerAtom(atom: CAtom, context: Context): Atom = when (atom) {
        is CUnitAtom   -> UnitAtom(atom.type)
        is CIntAtom    -> IntAtom(atom.value, atom.type)
        is CDoubleAtom -> DoubleAtom(atom.value, atom.type)
        is CBoolAtom   -> BoolAtom(atom.value, atom.type)
        is CCharAtom   -> CharAtom(atom.value, atom.type)
        is CStringAtom -> StringAtom(atom.parts.map { part ->
            when (part) {
                is CTextPart          -> TextPart(part.text)
                is CInterpolationPart -> InterpolationPart(lowerAtom(part.atom, context))
            }
        }, atom.type)
        is CVarAtom    -> resolve(atom, context)
        is CLambdaAtom -> lowerLambda(atom, context)
        is CSuperAtom  -> throw unsupported(atom.span, "super outside a method call")
        is CSelfAtom   -> SelfAtom(atom.type)
    }

    private fun lowerLambda(atom: CLambdaAtom, context: Context): Atom {
        val functionType = TypeOps.prune(atom.type) as? dev.natsu.type.TFun
            ?: throw unsupported(atom.span, "non-function lambda types")
        val params = atom.params.map { CpsParam(it.name, it.type, it.byName) }
        val inner = context.withLocals(atom.params.map { it.name })
        val closure = CpsClosure(freshName(),
                                 AbiAnalysis.of(functionType.row),
                                 params,
                                 lowerExpr(atom.body, inner),
                                 atom.type)
        return ClosureAtom(closure, atom.type)
    }

    private fun resolve(atom: CVarAtom, context: Context): Atom = when (val binding = context.bindings[atom.name]) {
        is Binding.Local  -> VarAtom(atom.name, atom.type)
        is Binding.Field  -> fieldAccess(SelfAtom(TConst(binding.owner)), binding.owner, binding.name, atom.type, binding.lazy)
        is Binding.Lazy   -> ForceAtom(VarAtom(atom.name, atom.type), atom.type)
        is Binding.ObjectValue -> VarAtom(atom.name, atom.type)
        is Binding.Method -> {
            val binding = binding
            val receiver = binding.receiver ?: throw unsupported(atom.span, "method values without receivers")
            val functionType = binding.type?.let { TypeOps.prune(it) } as? dev.natsu.type.TFun
                ?: throw unsupported(atom.span, "method values without function types")
            val params = functionType.params.mapIndexed { index, type -> CpsParam("m$index", type) }
            val result = freshName()
            val body = CallTerm(MethodCall(receiver, binding.owner, binding.traitOwner, binding.name, functionType.result),
                                params.map { VarAtom(it.name, it.type) },
                                ContLam(result, ReturnTerm(VarAtom(result, functionType.result))))
            ClosureAtom(CpsClosure(freshName(), AbiAnalysis.of(functionType.row), params, body, functionType), functionType)
        }
        is Binding.State  -> throw unsupported(atom.span, "state values")
        is Binding.Resume -> throw unsupported(atom.span, "resume values")
        null              -> global(atom)
    }

    private fun global(atom: CVarAtom): Atom {
        enumCases[atom.name]?.let { case ->
            if (case.case.fields.isNotEmpty())
                throw unsupported(atom.span, "constructors used as values")
            return EnumAtom(case.enumName, case.tag, emptyList(), atom.type)
        }
        return when {
            atom.name in exposes  -> {
                val expose = exposes.getValue(atom.name)
                if (expose.params.isNotEmpty() || expose.hasParameterList) {
                    exposeFunctionValue(expose, atom.type)
                } else {
                    ExposeAtom(atom.name, atom.type)
                }
            }
            atom.name in objects   -> ObjectAtom(atom.name, atom.type)
            atom.name in valueNames -> {
                val value = values[atom.name]
                val global = GlobalAtom(atom.name, if (value?.lazy == true) TConst("Object") else atom.type)
                if (value?.lazy == true) ForceAtom(global, atom.type) else global
            }
            atom.name in functions -> functionValue(functions.getValue(atom.name), atom.type)
            atom.name in classes   -> classConstructorValue(classes.getValue(atom.name), atom.type)
            atom.name in traits    -> throw unsupported(atom.span, "trait values")
            else                   -> throw JvmBackendException("Unknown global '${atom.name}'", atom.span)
        }
    }

    private fun functionValue(function: CFunction, type: Type): Atom {
        val expected = TypeOps.prune(type) as? dev.natsu.type.TFun
        val compiledAbi = functionAbis.getValue(function.name)
        val expectedAbi = expected?.let { AbiAnalysis.of(it.row) } ?: compiledAbi
        val params = (expected?.params ?: function.params.map { it.type }).mapIndexed { index, paramType ->
            CpsParam("p$index", paramType)
        }
        val arguments = params.mapIndexed { index, parameter ->
            coerceArgument(VarAtom(parameter.name, parameter.type), function.params.getOrNull(index)?.type)
        }
        val result = freshName()
        val expectedResult = expected?.result ?: function.resultType
        val resultAtom = coerceResult(VarAtom(result, function.resultType), expectedResult, function.resultType)
        val body = CallTerm(StaticCall(function.name, compiledAbi, function.resultType),
                            arguments,
                            ContLam(result, ReturnTerm(resultAtom)),
                            function.span)
        return ClosureAtom(CpsClosure(freshName(),
                                     expectedAbi,
                                     params,
                                     body,
                                     type),
                           type)
    }

    private fun lowerPattern(pattern: CPattern?): PatternTerm? = when (pattern) {
        null                     -> null
        CWildcardPattern         -> WildcardPatternTerm
        is CVarPattern           -> VariablePatternTerm(pattern.name)
        is CLiteralPattern       -> LiteralPatternTerm(lowerAtom(pattern.atom, Context(emptyMap(), null)))
        is CCtorPattern          -> {
            val info = enumCases[pattern.name]
                ?: throw JvmBackendException("Unknown constructor '${pattern.name}'", pattern.span)
            ConstructorPatternTerm(info.enumName, info.tag, pattern.arguments.map { lowerPattern(it)!! })
        }
        is CTuplePattern         -> TuplePatternTerm(pattern.elements.map { lowerPattern(it)!! })
        is COrPattern            -> OrPatternTerm(pattern.alternatives.map { lowerPattern(it)!! })
    }

    private fun typeName(type: Type): String? = when (val pruned = TypeOps.prune(type)) {
        is TConst -> pruned.name
        is TApp   -> (pruned.const as? TConst)?.name
        else      -> null
    }

    private fun patternNames(pattern: CPattern?): List<String> {
        if (pattern == null) return emptyList()
        val names = linkedSetOf<String>()
        collectPatternNames(pattern, names)
        return names.toList()
    }

    private fun collectPatternNames(pattern: CPattern, target: MutableSet<String>) {
        when (pattern) {
            is CWildcardPattern    -> Unit
            is CVarPattern         -> target.add(pattern.name)
            is CLiteralPattern     -> Unit
            is CTuplePattern       -> pattern.elements.forEach { collectPatternNames(it, target) }
            is CCtorPattern        -> pattern.arguments.forEach { collectPatternNames(it, target) }
            is COrPattern          -> pattern.alternatives.firstOrNull()?.let { collectPatternNames(it, target) }
        }
    }

    private fun freshName(): String = "\$cps${fresh++}"

    private fun unsupported(span: Span?, feature: String): JvmBackendException =
        JvmBackendException("The JVM backend does not support $feature yet (TODO)", span)
}