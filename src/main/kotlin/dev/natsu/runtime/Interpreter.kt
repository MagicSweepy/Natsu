package dev.natsu.runtime

import dev.natsu.builtin.Builtins
import dev.natsu.core.CSelfAtom
import dev.natsu.core.CArgument
import dev.natsu.core.CApply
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
import dev.natsu.core.CExpr
import dev.natsu.core.CExposeLiteral
import dev.natsu.core.CField
import dev.natsu.core.CForce
import dev.natsu.core.CHandle
import dev.natsu.core.CHandlerClause
import dev.natsu.core.CIf
import dev.natsu.core.CIndex
import dev.natsu.core.CIntAtom
import dev.natsu.core.CLambdaAtom
import dev.natsu.core.CLazyLet
import dev.natsu.core.CLet
import dev.natsu.core.CLetFun
import dev.natsu.core.CLetPattern
import dev.natsu.core.CMatch
import dev.natsu.core.CMethod
import dev.natsu.core.CObject
import dev.natsu.core.CObjectLiteral
import dev.natsu.core.CPattern
import dev.natsu.core.CSelect
import dev.natsu.core.CSeq
import dev.natsu.core.CStateGet
import dev.natsu.core.CStateLet
import dev.natsu.core.CStateSet
import dev.natsu.core.CStrictArgument
import dev.natsu.core.CStringAtom
import dev.natsu.core.CSuperAtom
import dev.natsu.core.CTextPart
import dev.natsu.core.CThrow
import dev.natsu.core.CTuple
import dev.natsu.core.CUnitAtom
import dev.natsu.core.CUnary
import dev.natsu.core.CVarAtom
import dev.natsu.core.CWildcardPattern
import dev.natsu.compiler.StdlibPrelude
import dev.natsu.core.CCtorPattern
import dev.natsu.core.CInterpolationPart
import dev.natsu.core.CLiteralPattern
import dev.natsu.core.COrPattern
import dev.natsu.core.CStringPart
import dev.natsu.core.CTuplePattern
import dev.natsu.core.CVarPattern
import dev.natsu.core.CoreInliner
import dev.natsu.core.CoreLowering
import dev.natsu.core.CoreProgram
import dev.natsu.core.CTrait
import dev.natsu.scope.ModuleTable
import dev.natsu.scope.Resolve
import dev.natsu.scope.ResolveResult
import dev.natsu.source.SourceFile
import dev.natsu.syntax.BinaryOperator
import dev.natsu.syntax.ModuleAST
import dev.natsu.syntax.Span
import dev.natsu.syntax.UnaryOperator
import dev.natsu.type.TApp
import dev.natsu.type.TConst
import dev.natsu.type.Type
import dev.natsu.type.TypeCheck
import dev.natsu.type.TypeCheckResult
import dev.natsu.type.TypeOps
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintStream

class Interpreter(private var program: CoreProgram,
                  private val out: PrintStream = System.out,
                  private val input: BufferedReader = BufferedReader(InputStreamReader(System.`in`))) {
    constructor(module: ModuleAST,
                out: PrintStream = System.out,
                input: BufferedReader = BufferedReader(InputStreamReader(System.`in`))) : this(lower(module), out, input)

    constructor(resolved: ResolveResult,
                checked: TypeCheckResult,
                out: PrintStream = System.out,
                input: BufferedReader = BufferedReader(InputStreamReader(System.`in`))) : this(CoreLowering(resolved, checked).lower(), out, input)

    private val globals = linkedMapOf<String, Value>()
    private val root = Env(globals, null)
    private val constructors = linkedMapOf<String, CtorRuntime>()
    private val constructorNames = linkedMapOf<Int, String>()
    private val classDeclarations = linkedMapOf<String, CClass>()
    private val traitDeclarations = linkedMapOf<String, CTrait>()
    private val classRuntimes = linkedMapOf<String, ClassRuntime>()
    private val traitRuntimes = linkedMapOf<String, TraitRuntime>()
    private val enumRuntimes = linkedMapOf<Int, EnumRuntime>()
    private val objectValues = linkedMapOf<String, Value>()
    private val effectOperations = linkedSetOf<String>()
    private val emptyHandlers: HandlerStack = emptyList()
    private val done: Cont = { value, _ -> Done(value) }
    private val selfKey = "\$self"
    private val ownerKey = "\$owner"
    private val throwOperation = "\$throw"
    private var stateCounter = 0
    private var valueCount = 0
    private var builtinsReady = false

    private companion object {
        val INT_RESULT_BUILTINS = setOf(
            "stringLength", "stringIndexOf", "stringCompare", "charCode",
            "intAbs", "intMin", "intMax", "doubleToInt",
        )

        fun lower(module: ModuleAST): CoreProgram {
            val scopes = StdlibPrelude.resolved.associate { it.moduleScope.namespace to it.moduleScope }
            val table = if (scopes.isEmpty()) ModuleTable.EMPTY else ModuleTable(scopes)
            val resolved = Resolve.resolve(SourceFile("<memory>", ""), module, table,
                                           preludeNamespaces = StdlibPrelude.namespaces)
            val checked = TypeCheck.check(resolved, table)
            return CoreInliner(StdlibPrelude.program.append(CoreLowering(resolved, checked).lower())).run()
        }
    }

    fun execute(mainName: String? = null): Value {
        initialize()
        val key = when {
            mainName != null                 -> mainName
            globals.containsKey("main")      -> "main"
            else                             -> {
                val candidates = globals.keys.filter { it.endsWith("#main") }
                when (candidates.size) {
                    0    -> null
                    1    -> candidates.single()
                    else -> throw RuntimeError("Ambiguous main function")
                }
            }
        }
        val main = key?.let { globals[it] } ?: throw RuntimeError("No main function")
        return run(apply(main, emptyList(), emptyHandlers, done))
    }

    fun initialize() {
        initializeIncremental()
    }

    fun initializeIncremental() {
        prepareBuiltins()
        prepareEffects()
        prepareClasses()
        prepareEnums()
        prepareFunctions()
        prepareObjects()
        prepareExposes()
        prepareValues()
    }

    fun load(program: CoreProgram) {
        this.program = program
    }

    val initializedValueCount: Int
        get() = valueCount

    fun rewindValues(count: Int) {
        valueCount = count
    }

    fun discardValue(name: String) {
        val key = if (globals.containsKey(name)) name else globals.keys.firstOrNull { it.endsWith("#$name") }
        if (key != null && globals.remove(key) != null && valueCount > 0)
            valueCount--
    }

    fun topLevel(name: String): Value?
        = globals[name] ?: globals.entries.firstOrNull { it.key.endsWith("#$name") }?.value

    fun display(value: Value): String = render(value)

    private fun prepareBuiltins() {
        if (builtinsReady)
            return
        builtinsReady = true
        Builtins.all.forEach { builtin ->
            val implementation = builtinImplementation(builtin.name)
            val body: (List<Value>) -> Value = if (builtin.name in INT_RESULT_BUILTINS) {
                { values -> normalizeValue(TConst("Int"), implementation(values)) }
            } else {
                implementation
            }
            globals[builtin.name] = VBuiltin(builtin.name, builtin.arity, body)
        }
    }

    private fun builtinImplementation(name: String): (List<Value>) -> Value = when (name) {
        "println"          -> { values -> out.println(render(values.first())); VUnit }
        "print"            -> { values -> out.print(render(values.first())); VUnit }
        "readln"           -> { _ -> VString(input.readLine() ?: "") }
        "panic"            -> { values -> throw RuntimeError("panic: ${render(values.first())}") }
        "show"             -> { values -> VString(render(values.first())) }
        "stringLength"     -> { values -> VInt(string(values[0]).length.toLong()) }
        "stringCharAt"     -> { values -> VChar(string(values[0])[index(values[1], string(values[0]).length)]) }
        "stringSubstring"  -> { values ->
            val text = string(values[0])
            VString(text.substring(index(values[1], text.length), index(values[2], text.length)))
        }
        "stringIndexOf"    -> { values -> VInt(string(values[0]).indexOf(string(values[1])).toLong()) }
        "stringStartsWith" -> { values -> VBool(string(values[0]).startsWith(string(values[1]))) }
        "stringEndsWith"   -> { values -> VBool(string(values[0]).endsWith(string(values[1]))) }
        "stringUpperCase"  -> { values -> VString(string(values[0]).uppercase()) }
        "stringLowerCase"  -> { values -> VString(string(values[0]).lowercase()) }
        "stringTrim"       -> { values -> VString(string(values[0]).trim()) }
        "stringCompare"    -> { values -> VInt(string(values[0]).compareTo(string(values[1])).toLong()) }
        "charCode"         -> { values -> VInt((values[0] as VChar).value.code.toLong()) }
        "charFromCode"     -> { values -> VChar(((values[0] as VInt).value.toInt()).toChar()) }
        "intAbs"           -> { values -> VInt(Math.abs(asLong(values[0], Span.NONE))) }
        "intMin"           -> { values -> VInt(minOf(asLong(values[0], Span.NONE), asLong(values[1], Span.NONE))) }
        "intMax"           -> { values -> VInt(maxOf(asLong(values[0], Span.NONE), asLong(values[1], Span.NONE))) }
        "doubleAbs"        -> { values -> VDouble(Math.abs(asDouble(values[0], Span.NONE))) }
        "doubleMin"        -> { values -> VDouble(Math.min(asDouble(values[0], Span.NONE), asDouble(values[1], Span.NONE))) }
        "doubleMax"        -> { values -> VDouble(Math.max(asDouble(values[0], Span.NONE), asDouble(values[1], Span.NONE))) }
        "intToDouble"      -> { values -> VDouble(asLong(values[0], Span.NONE).toDouble()) }
        "doubleToInt"      -> { values -> VInt(asDouble(values[0], Span.NONE).toInt().toLong()) }
        "intToString"      -> { values ->
            val radix = asLong(values[1], Span.NONE).toInt()
            if (radix < 2 || radix > 36) {
                throw RuntimeError("Radix must be between 2 and 36, got $radix")
            }
            VString(java.lang.Long.toString(asLong(values[0], Span.NONE), radix))
        }
        "__numericAdd"     -> { values -> numericBinary(BinaryOperator.ADD, values[0], values[1], Span.NONE) }
        "__numericSubtract" -> { values -> numericBinary(BinaryOperator.SUBTRACT, values[0], values[1], Span.NONE) }
        "__numericMultiply" -> { values -> numericBinary(BinaryOperator.MULTIPLY, values[0], values[1], Span.NONE) }
        "__numericDivide"  -> { values -> numericBinary(BinaryOperator.DIVIDE, values[0], values[1], Span.NONE) }
        "__numericRemainder" -> { values -> numericBinary(BinaryOperator.REMAINDER, values[0], values[1], Span.NONE) }
        "__numericToByte"  -> { values ->
            val value = values[0]
            VInt(if (value is VDouble) value.value.toInt().toByte().toLong() else asLong(value, Span.NONE).toByte().toLong())
        }
        "__numericToShort" -> { values ->
            val value = values[0]
            VInt(if (value is VDouble) value.value.toInt().toShort().toLong() else asLong(value, Span.NONE).toShort().toLong())
        }
        "__numericToInt"   -> { values ->
            val value = values[0]
            VInt(if (value is VDouble) value.value.toInt().toLong() else asLong(value, Span.NONE).toInt().toLong())
        }
        "__numericToLong"  -> { values ->
            val value = values[0]
            VInt(if (value is VDouble) value.value.toLong() else asLong(value, Span.NONE))
        }
        "__numericToFloat",
        "__numericToDouble" -> { values -> VDouble(if (values[0] is VDouble) (values[0] as VDouble).value else asLong(values[0], Span.NONE).toDouble()) }
        else               -> throw IllegalStateException("Builtin '$name' has no interpreter implementation")
    }

    private fun string(value: Value): String = (value as? VString)?.value
        ?: throw RuntimeError("Expected a string, found ${render(value)}")

    private fun index(value: Value, length: Int): Int {
        val index = (value as VInt).value.toInt()
        if (index < 0 || index > length) {
            throw RuntimeError("String index $index is out of bounds (length $length)")
        }
        return index
    }

    private fun prepareEffects() {
        program.effects.forEach { effect ->
            effect.operations.forEach { operation ->
                effectOperations.add(operation.name)
                globals[operation.name] = VOperation(operation.name, operation.arity)
            }
        }
    }

    private fun prepareEnums() {
        var nextTag = 0
        program.enums.forEach { declaration ->
            val traits = declaration.traits.mapNotNull { traitRuntimes[it] }
            val enumRuntime = EnumRuntime(declaration.name,
                                          declaration.methods.associate { it.name to MethodRuntime(it) },
                                          traits)
            declaration.cases.forEach { case ->
                val tag = nextTag++
                val runtime = CtorRuntime(case.name, tag, case.fields.size)
                constructors[case.name] = runtime
                constructorNames[tag] = displayName(case.name)
                enumRuntimes[tag] = enumRuntime
                if (case.fields.isEmpty()) {
                    globals[case.name] = VCtor(tag, emptyList())
                } else {
                    globals[case.name] = VConstructor(case.name, tag, case.fields.size) { values ->
                        VCtor(tag, values)
                    }
                }
            }
        }
    }

    private fun prepareFunctions() {
        program.functions.forEach { function ->
            globals[function.name] = VClosure(function.params.map { RuntimeParameter(it.name, it.byName) },
                function.body, root, function.name,)
        }
    }

    private fun prepareClasses() {
        program.classes.forEach { classDeclarations[it.name] = it }
        program.traits.forEach { traitDeclarations[it.name] = it }
        traitDeclarations.values.forEach { buildTraitRuntime(it) }
        classDeclarations.values.forEach { buildClassRuntime(it, linkedSetOf()) }
        classRuntimes.values.forEach { runtime ->
            if (runtime.name !in globals)
                globals[runtime.name] = VClass(runtime, emptyMap())
        }
    }

    private fun buildClassRuntime(declaration: CClass, visiting: MutableSet<String>): ClassRuntime {
        classRuntimes[declaration.name]?.let { return it }
        if (!visiting.add(declaration.name)) {
            throw RuntimeError("Cyclic class inheritance involving '${declaration.name}'", declaration.span)
        }

        var parent: ClassRuntime? = null
        var parentArguments: List<CExpr> = emptyList()
        declaration.parent?.let { reference ->
            val parentDeclaration = classDeclarations[reference.name]
                ?: throw RuntimeError("Unknown parent '${reference.name}' for class '${declaration.name}'", reference.span)
            parent = buildClassRuntime(parentDeclaration, visiting)
            parentArguments = reference.arguments
        }
        val traits = declaration.traits.map { name ->
            val traitDeclaration = traitDeclarations[name]
                ?: throw RuntimeError("Unknown parent '$name' for class '${declaration.name}'", declaration.span)
            buildTraitRuntime(traitDeclaration)
        }

        val runtime = ClassRuntime(declaration.name,
                                   declaration.params.map { RuntimeParameter(it.name, it.byName) },
                                   declaration.params.filter { it.isField }.map { it.name }.toSet(),
                                   parent,
                                   parentArguments,
                                   traits,
                                   declaration.fields.map { FieldRuntime(it.name, it.initializer, it.lazy) },
                                   declaration.methods.associate { it.name to MethodRuntime(it) })
        classRuntimes[declaration.name] = runtime
        visiting.remove(declaration.name)
        return runtime
    }

    private fun buildTraitRuntime(declaration: CTrait): TraitRuntime {
        traitRuntimes[declaration.name]?.let { return it }
        val runtime = TraitRuntime(declaration.name, declaration.methods.associate { it.name to MethodRuntime(it) })
        traitRuntimes[declaration.name] = runtime
        return runtime
    }

    private fun prepareObjects() {
        program.objects.forEach { declaration ->
            if (objectValues.containsKey(declaration.name))
                return@forEach
            val value = objectValue(declaration)
            objectValues[declaration.name] = value
            val classValue = globals[declaration.name]
            if (classValue is VClass && value is VObject) {
                globals[declaration.name] = VClass(classValue.runtime, value.fields)
            } else {
                globals[declaration.name] = value
            }
        }
    }

    private fun prepareExposes() {
        program.exposes.forEach { declaration ->
            val members = declaration.members.associate { it.name to exposeMember(it) }
            val params = declaration.params.map { RuntimeParameter(it.name, it.byName) }
            globals[declaration.name] = if (params.isEmpty() && !declaration.hasParameterList) {
                VDict(members.mapValues { (name, member) -> memberClosure(name, member, root) })
            } else {
                VExposeFactory(params, members, root)
            }
        }
    }

    private fun prepareValues() {
        while (valueCount < program.values.size) {
            val value = program.values[valueCount]
            val pattern = value.pattern
            if (pattern != null) {
                val result = run(eval(value.value, root, emptyHandlers, done))
                bindTopLevel(pattern, result)
            } else if (value.lazy) {
                globals[value.name] = VThunk(value.value, root)
            } else {
                globals[value.name] = run(eval(value.value, root, emptyHandlers, done))
            }
            valueCount++
        }
    }

    private fun objectValue(declaration: CObject): Value {
        val traits = declaration.traits.mapNotNull { traitRuntimes[it] }
        declaration.parent?.let { parent ->
            val parentRuntime = classRuntimes[parent.name]
                ?: throw RuntimeError("Unknown parent '${parent.name}' for object '${declaration.name}'", parent.span)
            val runtime = ClassRuntime(declaration.name, emptyList(), emptySet(), parentRuntime, parent.arguments, traits,
                                       declaration.fields.map { FieldRuntime(it.name, it.initializer, it.lazy) },
                                       declaration.methods.associate { it.name to MethodRuntime(it) })
            return run(instantiateClass(runtime, emptyList(), emptyHandlers, done))
        }
        val fields = linkedMapOf<String, Value>()
        var fieldEnv = root
        declaration.fields.forEach { field ->
            val value = if (field.lazy) {
                VThunk(field.initializer, fieldEnv)
            } else {
                run(eval(field.initializer, fieldEnv, emptyHandlers, done))
            }
            fields[field.name] = value
            fieldEnv = fieldEnv.define(field.name, value)
        }
        val methods = declaration.methods
        val value = VObject(fields, methods.map { it.name }.toSet(), traits, root)
        val methodEnv = objectMethodEnv(value)
        methods.forEach { method -> fields[method.name] = closure(method, methodEnv) }
        return value
    }

    private fun objectMethodEnv(value: VObject): Env {
        var env = value.baseEnv
        value.fields.forEach { (name, fieldValue) ->
            if (name !in value.methodNames)
                env = env.define(name, fieldValue)
        }
        val names = linkedSetOf<String>()
        names.addAll(value.methodNames)
        value.traits.forEach { names.addAll(it.methods.keys) }
        names.forEach { name -> env = env.define(name, VObjectMethodRef(value, name)) }
        env = env.define(selfKey, value)
        env = env.define(ownerKey, VOwner(ObjectOwner))
        return env
    }

    private fun objectTraitMember(receiver: VObject, name: String, span: Span): Value {
        receiver.traits.forEach { trait ->
            trait.methods[name]?.let { method ->
                val env = objectMethodEnv(receiver).define(ownerKey, VOwner(trait))
                return VClosure(method.params, method.body, env, method.name)
            }
        }
        throw RuntimeError("Object has no member '$name'", span)
    }

    private fun enumMember(receiver: VCtor, name: String, span: Span): Value {
        val runtime = enumRuntimes[receiver.tag]
            ?: throw RuntimeError("Unknown enum value", span)
        runtime.methods[name]?.let { method ->
            return enumMethodClosure(receiver, runtime, method)
        }
        runtime.traits.forEach { trait ->
            trait.methods[name]?.let { method ->
                return enumMethodClosure(receiver, trait, method)
            }
        }
        throw RuntimeError("Enum '${runtime.name}' has no member '$name'", span)
    }

    private fun enumMethodClosure(receiver: VCtor, owner: MethodOwner, method: MethodRuntime): VClosure {
        var env = root
        val names = linkedSetOf<String>()
        val runtime = enumRuntimes[receiver.tag]
        runtime?.methods?.keys?.let { names.addAll(it) }
        runtime?.traits?.forEach { names.addAll(it.methods.keys) }
        names.forEach { name -> env = env.define(name, VEnumMethodRef(receiver, name)) }
        env = env.define(selfKey, receiver)
        env = env.define(ownerKey, VOwner(owner))
        return VClosure(method.params, method.body, env, method.name)
    }

    private fun bindTopLevel(pattern: CPattern, value: Value) {
        when (pattern) {
            CWildcardPattern   -> Unit
            is CVarPattern     -> globals[pattern.name] = value
            is CLiteralPattern -> {
                if (!valuesEqual(literalValue(pattern.atom, root), value)) {
                    throw RuntimeError("Top-level pattern did not match", pattern.span)
                }
            }
            is CTuplePattern   -> {
                val tuple = value as? VTuple ?: throw RuntimeError("Expected a tuple in top-level let", pattern.span)
                if (tuple.fields.size != pattern.elements.size)
                    throw RuntimeError("Expected a tuple of ${pattern.elements.size} elements", pattern.span)
                pattern.elements.forEachIndexed { index, element -> bindTopLevel(element, tuple.fields[index]) }
            }
            is CCtorPattern    -> {
                val ctor = value as? VCtor ?: throw RuntimeError("Expected a constructor in top-level let", pattern.span)
                val runtime = constructors[pattern.name]
                    ?: throw RuntimeError("Unknown constructor '${pattern.name}'", pattern.span)
                if (ctor.tag != runtime.tag || ctor.fields.size != pattern.arguments.size)
                    throw RuntimeError("Top-level pattern did not match", pattern.span)
                pattern.arguments.forEachIndexed { index, element -> bindTopLevel(element, ctor.fields[index]) }
            }
            is COrPattern      -> bindTopLevel(pattern.alternatives.first(), value)
        }
    }

    private fun closure(method: CMethod, env: Env): VClosure
        = VClosure(method.params.map { RuntimeParameter(it.name, it.byName) }, method.body, env, method.name)

    private fun exposeMember(method: CMethod): ExposeMember
        = ExposeMember(method.params.map { RuntimeParameter(it.name, it.byName) }, method.body)

    private fun memberClosure(name: String, member: ExposeMember, env: Env): VClosure
        = VClosure(member.params, member.body, env, name)

    private fun eval(expression: CExpr, env: Env, handlers: HandlerStack, cont: Cont): Step = when (expression) {
        is CAtomExpr     -> evalAtom(expression.atom, env, handlers, cont)
        is CLet          -> eval(expression.value, env, handlers) { value, hs ->
            eval(expression.body, env.define(expression.name, value), hs, cont)
        }
        is CLazyLet      -> eval(expression.body, env.define(expression.name, VThunk(expression.value, env)), handlers, cont)
        is CLetPattern   -> eval(expression.value, env, handlers) { value, hs ->
            val bound = matchPattern(expression.pattern, value, env)
                ?: throw RuntimeError("Refutable pattern in let", expression.span)
            eval(expression.body, bound, hs, cont)
        }
        is CSeq          -> eval(expression.head, env, handlers) { _, hs ->
            eval(expression.tail, env, hs, cont)
        }
        is CIf           -> evalAtom(expression.condition, env, handlers) { condition, hs ->
            if (asBool(condition)) {
                eval(expression.thenBranch, env, hs, cont)
            } else {
                eval(expression.elseBranch, env, hs, cont)
            }
        }
        is CApply        -> evalAtom(expression.callee, env, handlers) { callee, hs ->
            evalArguments(expression.arguments, 0, arrayListOf(), env, hs) { values, inner ->
                apply(callee, values, inner, cont, expression.span, expression.type)
            }
        }
        is CTuple        -> evalAtoms(expression.elements, 0, arrayListOf(), env, handlers) { values, hs ->
            bounce(cont, VTuple(values), hs)
        }
        is CSelect       -> evalAtom(expression.receiver, env, handlers) { receiver, hs ->
            when (val value = field(receiver, expression.name, expression.span)) {
                is VThunk  -> forceThunk(value, hs, cont)
                is VByName -> eval(value.expression, value.env, hs, cont)
                else       -> bounce(cont, value, hs)
            }
        }
        is CIndex        -> evalAtom(expression.receiver, env, handlers) { receiver, hs ->
            val tuple = receiver as? VTuple ?: throw RuntimeError("Expected a tuple", expression.span)
            if (expression.index !in tuple.fields.indices)
                throw RuntimeError("Tuple index out of bounds", expression.span)
            bounce(cont, tuple.fields[expression.index], hs)
        }
        is CUnary        -> evalAtom(expression.operand, env, handlers) { value, hs ->
            bounce(cont, normalizeValue(expression.type, applyUnary(expression.operator, value)), hs)
        }
        is CBinary       -> evalAtom(expression.left, env, handlers) { left, hs ->
            evalAtom(expression.right, env, hs) { right, inner ->
                bounce(cont, normalizeValue(expression.type,
                                            applyBinary(expression.operator, left, right, expression.span)), inner)
            }
        }
        is CMatch        -> evalAtom(expression.scrutinee, env, handlers) { value, hs ->
            tryMatchBranch(expression, 0, value, env, hs, cont)
        }
        is CHandle       -> evalHandle(expression, env, handlers, cont)
        is CThrow        -> evalAtom(expression.value, env, handlers) { value, hs ->
            if (hs.none { it is HandlerFrame && it.clauses.containsKey(throwOperation) }) {
                throw RuntimeError("Uncaught exception: ${render(value)}", expression.span)
            }
            perform(throwOperation, listOf(value), hs, cont)
        }
        is CCatch        -> evalCatch(expression, env, handlers, cont)
        is CStateGet     -> {
            val binding = env.lookup(expression.name) as? VStateBinding
                ?: throw RuntimeError("Unknown state binding '${expression.name}'", expression.span)
            val frame = handlers.asReversed()
                .firstOrNull { it is StateFrame && it.key == binding.key } as? StateFrame
                ?: throw RuntimeError("State binding '${expression.name}' is out of scope", expression.span)
            bounce(cont, frame.state, handlers)
        }
        is CStateSet     -> evalAtom(expression.value, env, handlers) { value, hs ->
            val binding = env.lookup(expression.name) as? VStateBinding
                ?: throw RuntimeError("Unknown state binding '${expression.name}'", expression.span)
            val index = hs.indexOfLast { it is StateFrame && it.key == binding.key }
            if (index < 0)
                throw RuntimeError("State binding '${expression.name}' is out of scope", expression.span)
            val updated = hs.toMutableList()
            updated[index] = StateFrame(binding.key, value)
            bounce(cont, VUnit, updated)
        }
        is CStateLet     -> eval(expression.initial, env, handlers) { value, hs ->
            val key = nextStateKey()
            val binding = env.define(expression.name, VStateBinding(key, expression.name))
            eval(expression.body, binding, hs.push(StateFrame(key, value))) { result, inner ->
                bounce(cont, result, inner.filterNot { it is StateFrame && it.key == key })
            }
        }
        is CForce        -> evalAtom(expression.target, env, handlers) { value, hs ->
            if (value is VByName) eval(value.expression, value.env, hs, cont) else bounce(cont, value, hs)
        }
        is CObjectLiteral -> evalObjectLiteral(expression, env, handlers, cont)
        is CExposeLiteral -> bounce(cont, exposeLiteral(expression, env), handlers)
        is CLetFun        -> {
            val function = VClosure(expression.params.map { RuntimeParameter(it.name, it.byName) },
                                    expression.body, env, expression.name)
            eval(expression.rest, env.define(expression.name, function), handlers, cont)
        }
    }

    private fun evalAtom(atom: CAtom, env: Env, handlers: HandlerStack, cont: Cont): Step = when (atom) {
        is CUnitAtom    -> bounce(cont, VUnit, handlers)
        is CIntAtom     -> bounce(cont, VInt(normalizeInteger(atom.type, atom.value)), handlers)
        is CDoubleAtom  -> bounce(cont, VDouble(atom.value), handlers)
        is CBoolAtom    -> bounce(cont, VBool(atom.value), handlers)
        is CCharAtom    -> bounce(cont, VChar(atom.value), handlers)
        is CStringAtom  -> evalString(atom, env, handlers, cont)
        is CVarAtom     -> {
            val value = env.lookup(atom.name)
                ?: throw RuntimeError("Unknown value '${atom.name}'", atom.span)
            when (value) {
                is VStateBinding -> {
                    val frame = handlers.asReversed()
                        .firstOrNull { it is StateFrame && it.key == value.key } as? StateFrame
                        ?: throw RuntimeError("State binding '${value.name}' is out of scope", atom.span)
                    bounce(cont, frame.state, handlers)
                }
                is VByName       -> eval(value.expression, value.env, handlers, cont)
                is VThunk        -> forceThunk(value, handlers, cont)
                else             -> bounce(cont, value, handlers)
            }
        }
        is CLambdaAtom  -> bounce(cont, VClosure(atom.params.map { RuntimeParameter(it.name, it.byName) }, atom.body, env), handlers)
        is CSelfAtom    -> {
            val self = env.lookup(selfKey)
                ?: throw RuntimeError("self is only available inside a method", atom.span)
            bounce(cont, self, handlers)
        }
        is CSuperAtom   -> {
            val receiver = env.lookup(selfKey) as? MethodReceiver
                ?: throw RuntimeError("Super is only valid inside a class or enum method", atom.span)
            val owner = (env.lookup(ownerKey) as? VOwner)?.owner
                ?: throw RuntimeError("Super is only valid inside a class or enum method", atom.span)
            bounce(cont, VSuper(receiver, owner, atom.traitName), handlers)
        }
    }

    private fun evalString(atom: CStringAtom, env: Env, handlers: HandlerStack, cont: Cont): Step {
        val builder = StringBuilder()
        return evalStringPart(atom.parts, 0, builder, env, handlers) { hs ->
            bounce(cont, VString(builder.toString()), hs)
        }
    }

    private fun evalStringPart(parts: List<CStringPart>,
                                index: Int,
                                builder: StringBuilder,
                                env: Env,
                                handlers: HandlerStack,
                                cont: (HandlerStack) -> Step): Step {
        if (index == parts.size)
            return cont(handlers)
        return when (val part = parts[index]) {
            is CTextPart          -> {
                builder.append(part.text)
                evalStringPart(parts, index + 1, builder, env, handlers, cont)
            }
            is CInterpolationPart -> {
                evalAtom(part.atom, env, handlers) { value, hs ->
                    builder.append(render(value))
                    evalStringPart(parts, index + 1, builder, env, hs, cont)
                }
            }
        }
    }

    private fun evalArguments(arguments: List<CArgument>,
                              index: Int,
                              values: List<Value>,
                              env: Env,
                              handlers: HandlerStack,
                              cont: (List<Value>, HandlerStack) -> Step): Step {
        if (index == arguments.size)
            return cont(values, handlers)
        return when (val argument = arguments[index]) {
            is CStrictArgument   -> evalAtom(argument.atom, env, handlers) { value, hs ->
                evalArguments(arguments, index + 1, values + value, env, hs, cont)
            }
            is CDeferredArgument -> {
                evalArguments(arguments, index + 1, values + VByName(argument.expression, env), env, handlers, cont)
            }
        }
    }

    private fun evalAtoms(atoms: List<CAtom>,
                          index: Int,
                          values: List<Value>,
                          env: Env,
                          handlers: HandlerStack,
                          cont: (List<Value>, HandlerStack) -> Step): Step {
        if (index == atoms.size)
            return cont(values, handlers)
        return evalAtom(atoms[index], env, handlers) { value, hs ->
            evalAtoms(atoms, index + 1, values + value, env, hs, cont)
        }
    }

    private fun apply(function: Value,
                      arguments: List<Value>,
                      handlers: HandlerStack,
                      cont: Cont,
                      span: Span = Span.NONE,
                      resultType: Type? = null): Step = when (function) {
        is VClosure         -> enterClosure(function, arguments, handlers, cont)
        is VBuiltin         -> forceAll(arguments, handlers) { values, hs ->
            if (values.size != function.arity)
                throw RuntimeError("Builtin '${function.name}' expects ${function.arity} argument(s)", span)
            if (function.name == "panic")
                throw RuntimeError("panic: ${render(values.first())}", span)
            bounce(cont, normalizeValue(resultType, function.body(values)), hs)
        }
        is VConstructor     -> forceAll(arguments, handlers) { values, hs ->
            if (values.size != function.arity)
                throw RuntimeError("Constructor '${function.name}' expects ${function.arity} argument(s)")
            bounce(cont, function.construct(values), hs)
        }
        is VClass           -> forceAll(arguments, handlers) { values, hs ->
            instantiateClass(function.runtime, values, hs, cont)
        }
        is VOperation       -> forceAll(arguments, handlers) { values, hs ->
            if (values.size != function.arity)
                throw RuntimeError("Operation '${function.name}' expects ${function.arity} argument(s)")
            perform(function.name, values, hs, cont)
        }
        is VResume          -> forceAll(arguments, handlers) { values, hs ->
            if (values.size != 1)
                throw RuntimeError("resume expects one argument")
            val activation = function.frame.activate(cont)
            bounce(function.continuation, values.first(), resumeHandlers(function, activation, hs))
        }
        is VMethodRef       -> forceAll(arguments, handlers) { values, hs ->
            val resolved = lookupMethod(function.receiver.runtime, function.name)
                ?: throw RuntimeError("Instance '${function.receiver.runtime.name}' has no member '${function.name}'")
            apply(methodClosure(function.receiver, resolved), values, hs, cont)
        }
        is VObjectMethodRef -> apply(field(function.receiver, function.name, Span.NONE), arguments, handlers, cont)
        is VEnumMethodRef   -> apply(field(function.receiver, function.name, Span.NONE), arguments, handlers, cont)
        is VExposeFactory   -> forceAll(arguments, handlers) { values, hs ->
            if (values.size != function.params.size)
                throw RuntimeError("Expose factory expects ${function.params.size} argument(s)")
            var exposeEnv = function.env
            function.params.forEachIndexed { index, parameter ->
                exposeEnv = exposeEnv.define(parameter.name, values[index])
            }
            val fields = function.members.mapValues { (name, member) ->
                memberClosure(name, member, exposeEnv) as Value
            }
            bounce(cont, VDict(fields), hs)
        }
        else                -> forceAll(arguments, handlers) { _, _ -> throw RuntimeError("Value is not callable") }
    }

    private fun enterClosure(function: VClosure,
                             arguments: List<Value>,
                             handlers: HandlerStack,
                             cont: Cont): Step {
        if (arguments.size != function.params.size)
            throw RuntimeError("Expected ${function.params.size} argument(s), found ${arguments.size}")
        var callEnv = function.env
        function.selfName?.let { callEnv = callEnv.define(it, function) }
        return bindParameters(function, arguments, 0, callEnv, handlers, cont)
    }

    private fun bindParameters(function: VClosure,
                               arguments: List<Value>,
                               index: Int,
                               env: Env,
                               handlers: HandlerStack,
                               cont: Cont): Step {
        if (index == function.params.size)
            return eval(function.body, env, handlers, cont)
        val parameter = function.params[index]
        val argument = arguments[index]
        if (parameter.byName) {
            return bindParameters(function, arguments, index + 1, env.define(parameter.name, argument), handlers, cont)
        }
        return forceArgument(argument, handlers) { value, hs ->
            bindParameters(function, arguments, index + 1, env.define(parameter.name, value), hs, cont)
        }
    }

    private fun forceArgument(value: Value, handlers: HandlerStack, cont: Cont): Step
        = if (value is VByName) eval(value.expression, value.env, handlers, cont) else bounce(cont, value, handlers)

    private fun forceAll(arguments: List<Value>,
                         handlers: HandlerStack,
                         cont: (List<Value>, HandlerStack) -> Step): Step {
        fun loop(index: Int, stack: HandlerStack, values: List<Value>): Step {
            if (index == arguments.size)
                return cont(values, stack)
            return forceArgument(arguments[index], stack) { value, hs ->
                loop(index + 1, hs, values + value)
            }
        }
        return loop(0, handlers, emptyList())
    }

    private fun clauseHandlers(frame: HandlerFrame, current: HandlerStack): HandlerStack {
        val states = current.filterIsInstance<StateFrame>().associateBy { it.key }
        val outer = frame.outerHandlers.map { handler ->
            if (handler is StateFrame) states[handler.key] ?: handler else handler
        }
        val outerKeys = outer.filterIsInstance<StateFrame>().map { it.key }.toSet()
        return outer + current.filterIsInstance<StateFrame>().filter { it.key !in outerKeys }
    }

    private fun resumeHandlers(resume: VResume,
                               activation: HandlerFrame,
                               current: HandlerStack): HandlerStack {
        val states = current.filterIsInstance<StateFrame>().associateBy { it.key }
        val resumed = resume.handlers.map { frame ->
            when {
                frame === resume.frame -> activation
                frame is StateFrame     -> states[frame.key] ?: frame
                else                    -> frame
            }
        }
        val resumedKeys = resumed.filterIsInstance<StateFrame>().map { it.key }.toSet()
        return resumed + current.filterIsInstance<StateFrame>().filter { it.key !in resumedKeys }
    }

    private fun instantiateClass(runtime: ClassRuntime,
                                 arguments: List<Value>,
                                 handlers: HandlerStack,
                                 cont: Cont): Step
        = instantiateClass(runtime, arguments, root, handlers, cont)

    private fun instantiateClass(runtime: ClassRuntime,
                                 arguments: List<Value>,
                                 baseEnv: Env,
                                 handlers: HandlerStack,
                                 cont: Cont): Step {
        if (arguments.size != runtime.params.size)
            throw RuntimeError("Class '${runtime.name}' expects ${runtime.params.size} argument(s), found ${arguments.size}")
        var constructorEnv = baseEnv
        runtime.params.forEachIndexed { index, parameter ->
            constructorEnv = constructorEnv.define(parameter.name, arguments[index])
        }
        return buildInstanceFields(runtime, constructorEnv, arguments, handlers) { fields, hs ->
            bounce(cont, VInstance(runtime, fields, baseEnv), hs)
        }
    }

    private fun buildInstanceFields(runtime: ClassRuntime,
                                    constructorEnv: Env,
                                    arguments: List<Value>,
                                    handlers: HandlerStack,
                                    cont: (Map<String, Value>, HandlerStack) -> Step): Step {
        val parent = runtime.parent
        if (parent == null) {
            return finishInstanceFields(runtime, constructorEnv, arguments, linkedMapOf(), handlers, cont)
        }
        if (runtime.parentArguments.size != parent.params.size)
            throw RuntimeError("Class '${runtime.name}' expects ${parent.params.size} parent argument(s), found ${runtime.parentArguments.size}")
        return evalExpressions(runtime.parentArguments, 0, arrayListOf(), constructorEnv, handlers) { parentArguments, hs ->
            var parentEnv = root
            parent.params.forEachIndexed { index, parameter ->
                parentEnv = parentEnv.define(parameter.name, parentArguments[index])
            }
            buildInstanceFields(parent, parentEnv, parentArguments, hs) { parentFields, inner ->
                finishInstanceFields(runtime, constructorEnv, arguments, LinkedHashMap(parentFields), inner, cont)
            }
        }
    }

    private fun finishInstanceFields(runtime: ClassRuntime,
                                     constructorEnv: Env,
                                     arguments: List<Value>,
                                     fields: LinkedHashMap<String, Value>,
                                     handlers: HandlerStack,
                                     cont: (Map<String, Value>, HandlerStack) -> Step): Step {
        runtime.params.forEachIndexed { index, parameter ->
            if (parameter.name in runtime.constructorFields) {
                fields[parameter.name] = arguments[index]
            }
        }
        var env = constructorEnv
        fields.forEach { (name, value) -> env = env.define(name, value) }
        return initializeFields(runtime.fieldInitializers, 0, env, fields, handlers, cont)
    }

    private fun initializeFields(fields: List<FieldRuntime>,
                                 index: Int,
                                 env: Env,
                                 values: LinkedHashMap<String, Value>,
                                 handlers: HandlerStack,
                                 cont: (Map<String, Value>, HandlerStack) -> Step): Step {
        if (index == fields.size)
            return cont(values, handlers)
        val field = fields[index]
        if (field.isLazy) {
            val thunk = VThunk(field.initializer, env)
            values[field.name] = thunk
            return initializeFields(fields, index + 1, env.define(field.name, thunk), values, handlers, cont)
        }
        return eval(field.initializer, env, handlers) { value, hs ->
            values[field.name] = value
            initializeFields(fields, index + 1, env.define(field.name, value), values, hs, cont)
        }
    }

    private fun evalExpressions(expressions: List<CExpr>,
                                index: Int,
                                values: MutableList<Value>,
                                env: Env,
                                handlers: HandlerStack,
                                cont: (List<Value>, HandlerStack) -> Step): Step {
        if (index == expressions.size)
            return cont(values, handlers)
        return eval(expressions[index], env, handlers) { value, hs ->
            values.add(value)
            evalExpressions(expressions, index + 1, values, env, hs, cont)
        }
    }

    private fun perform(name: String, arguments: List<Value>, handlers: HandlerStack, cont: Cont): Step {
        val frame = handlers.asReversed()
            .filterIsInstance<HandlerFrame>()
            .firstOrNull { it.clauses.containsKey(name) }
            ?: throw RuntimeError("Unhandled effect operation '$name'")
        val clause = frame.clauses[name] ?: throw RuntimeError("Missing clause for operation '$name'")
        if (clause.params.size != arguments.size)
            throw RuntimeError("Operation '$name' expects ${clause.params.size} argument(s)")
        var clauseEnv = frame.env
        clause.params.forEachIndexed { index, parameter ->
            clauseEnv = clauseEnv.define(parameter, arguments[index])
        }
        clauseEnv = clauseEnv.define("resume", VResume(cont, handlers, frame))
        return eval(clause.body, clauseEnv, clauseHandlers(frame, handlers), frame.exitContinuation)
    }

    private fun evalHandle(expression: CHandle,
                           env: Env,
                           handlers: HandlerStack,
                           cont: Cont): Step {
        val clauses = linkedMapOf<String, CHandlerClause>()
        expression.clauses.forEach { clauses[it.operation] = it }
        val frame = HandlerFrame(clauses, env, handlers, cont)
        val actionCont: Cont = { value, hs ->
            val outer = hs.filterNot { it is HandlerFrame && it.context === frame.context }
            bounce(frame.context.leave(), value, outer)
        }
        return eval(expression.action, env, handlers.push(frame), actionCont)
    }

    private fun evalCatch(expression: CCatch, env: Env, handlers: HandlerStack, cont: Cont): Step {
        val clause = CHandlerClause(throwOperation,
                                    listOf(expression.binding),
                                    expression.handler,
                                    expression.span)
        val frame = HandlerFrame(mapOf(throwOperation to clause), env, handlers, cont)
        val actionCont: Cont = { value, hs ->
            val outer = hs.filterNot { it is HandlerFrame && it.context === frame.context }
            bounce(frame.context.leave(), value, outer)
        }
        return eval(expression.action, env, handlers.push(frame), actionCont)
    }

    private fun tryMatchBranch(expression: CMatch,
                               index: Int,
                               value: Value,
                               env: Env,
                               handlers: HandlerStack,
                               cont: Cont): Step {
        if (index == expression.branches.size)
            throw RuntimeError("Match is not exhaustive", expression.span)
        val branch = expression.branches[index]
        val branchEnv = if (branch.pattern == null) {
            env
        } else {
            matchPattern(branch.pattern, value, env)
                ?: return tryMatchBranch(expression, index + 1, value, env, handlers, cont)
        }
        val guard = branch.guard
        if (guard == null) {
            return eval(branch.body, branchEnv, handlers, cont)
        }
        return eval(guard, branchEnv, handlers) { condition, hs ->
            if (asBool(condition)) {
                eval(branch.body, branchEnv, hs, cont)
            } else {
                tryMatchBranch(expression, index + 1, value, env, hs, cont)
            }
        }
    }

    private fun matchPattern(pattern: CPattern, value: Value, env: Env): Env? = when (pattern) {
        CWildcardPattern   -> env
        is CVarPattern     -> env.define(pattern.name, value)
        is CLiteralPattern -> if (valuesEqual(literalValue(pattern.atom, env), value)) env else null
        is CTuplePattern   -> {
            val tuple = value as? VTuple
            if (tuple == null || tuple.fields.size != pattern.elements.size) {
                null
            } else {
                var result: Env? = env
                pattern.elements.forEachIndexed { index, element ->
                    val current = result ?: return null
                    result = matchPattern(element, tuple.fields[index], current)
                }
                result
            }
        }
        is CCtorPattern    -> {
            val ctor = value as? VCtor
            val runtime = constructors[pattern.name]
            if (ctor == null || runtime == null || ctor.tag != runtime.tag || ctor.fields.size != pattern.arguments.size) {
                null
            } else {
                var result: Env? = env
                pattern.arguments.forEachIndexed { index, element ->
                    val current = result ?: return null
                    result = matchPattern(element, ctor.fields[index], current)
                }
                result
            }
        }
        is COrPattern      -> pattern.alternatives.firstNotNullOfOrNull { matchPattern(it, value, env) }
    }

    private fun literalValue(atom: CAtom, env: Env): Value
        = run(evalAtom(atom, env, emptyHandlers, done))

    private fun evalObjectLiteral(expression: CObjectLiteral,
                                  env: Env,
                                  handlers: HandlerStack,
                                  cont: Cont): Step {
        expression.parent?.let { parent ->
            val parentRuntime = classRuntimes[parent.name]
                ?: throw RuntimeError("Unknown parent '${parent.name}' for object '${expression.name}'", parent.span)
            val runtime = ClassRuntime(expression.name, emptyList(), emptySet(), parentRuntime,
                parent.arguments, emptyList(),
                expression.fields.map { FieldRuntime(it.name, it.initializer, it.lazy) },
                expression.methods.associate { it.name to MethodRuntime(it) })
            return instantiateClass(runtime, emptyList(), env, handlers, cont)
        }
        val fields = linkedMapOf<String, Value>()
        return evalObjectFields(expression.fields, 0, env, fields, handlers) { values, _, hs ->
            val methods = expression.methods
            val value = VObject(values, methods.map { it.name }.toSet(), emptyList(), env)
            val methodEnv = objectMethodEnv(value)
            methods.forEach { method -> values[method.name] = closure(method, methodEnv) }
            bounce(cont, value, hs)
        }
    }

    private fun evalObjectFields(fields: List<CField>,
                                 index: Int,
                                 env: Env,
                                 values: LinkedHashMap<String, Value>,
                                 handlers: HandlerStack,
                                 cont: (LinkedHashMap<String, Value>, Env, HandlerStack) -> Step): Step {
        if (index == fields.size)
            return cont(values, env, handlers)
        val field = fields[index]
        if (field.lazy) {
            val thunk = VThunk(field.initializer, env)
            values[field.name] = thunk
            return evalObjectFields(fields, index + 1, env.define(field.name, thunk), values, handlers, cont)
        }
        return eval(field.initializer, env, handlers) { value, hs ->
            values[field.name] = value
            evalObjectFields(fields, index + 1, env.define(field.name, value), values, hs, cont)
        }
    }

    private fun exposeLiteral(expression: CExposeLiteral, env: Env): Value {
        val members = expression.members.associate { it.name to exposeMember(it) }
        val params = expression.params.map { RuntimeParameter(it.name, it.byName) }
        return if (params.isEmpty() && !expression.hasParameterList) {
            VDict(members.mapValues { (name, member) -> memberClosure(name, member, env) })
        } else {
            VExposeFactory(params, members, env)
        }
    }

    private fun field(receiver: Value, name: String, span: Span): Value = when (receiver) {
        is VDict     -> receiver.fields[name] ?: throw RuntimeError("Dictionary has no member '$name'", span)
        is VObject   -> receiver.fields[name] ?: objectTraitMember(receiver, name, span)
        is VCtor     -> enumMember(receiver, name, span)
        is VClass    -> receiver.companion[name] ?: throw RuntimeError("Class has no companion member '$name'", span)
        is VInstance -> receiver.fields[name] ?: instanceMethod(receiver, name, span)
        is VSuper    -> superMember(receiver, name, span)
        else         -> throw RuntimeError("Value has no member '$name'", span)
    }

    private fun instanceMethod(instance: VInstance, name: String, span: Span): Value {
        val resolved = lookupMethod(instance.runtime, name)
            ?: throw RuntimeError("Instance '${instance.runtime.name}' has no member '$name'", span)
        return methodClosure(instance, resolved)
    }

    private fun lookupMethod(runtime: ClassRuntime, name: String): MethodRef? {
        var current: ClassRuntime? = runtime
        while (current != null) {
            current.methods[name]?.let { return MethodRef(current, it) }
            current = current.parent
        }
        current = runtime
        while (current != null) {
            current.traits.forEach { trait ->
                trait.methods[name]?.let { return MethodRef(trait, it) }
            }
            current = current.parent
        }
        return null
    }

    private fun methodClosure(instance: VInstance, resolved: MethodRef): VClosure {
        val baseEnv = instance.baseEnv
        var env = if (baseEnv != null && resolved.owner === instance.runtime) baseEnv else root
        instance.fields.forEach { (name, value) -> env = env.define(name, value) }
        visibleMethodNames(instance.runtime).forEach { name ->
            if (!instance.fields.containsKey(name)) {
                env = env.define(name, VMethodRef(instance, name))
            }
        }
        env = env.define(selfKey, instance)
        env = env.define(ownerKey, VOwner(resolved.owner))
        return VClosure(resolved.method.params, resolved.method.body, env, resolved.method.name)
    }

    private fun visibleMethodNames(runtime: ClassRuntime): Set<String> {
        val names = linkedSetOf<String>()
        var current: ClassRuntime? = runtime
        while (current != null) {
            names.addAll(current.methods.keys)
            current.traits.forEach { names.addAll(it.methods.keys) }
            current = current.parent
        }
        return names
    }

    private fun superMember(superValue: VSuper, name: String, span: Span): Value {
        val owner = superValue.owner
        val traitName = superValue.traitName
        return when (val receiver = superValue.receiver) {
            is VInstance -> superClassMember(receiver, owner, traitName, name, span)
            is VCtor     -> {
                val enumRuntime = enumRuntimes[receiver.tag]
                    ?: throw RuntimeError("Unknown enum value", span)
                val trait = if (traitName == null) {
                    enumRuntime.traits.firstOrNull()
                        ?: throw RuntimeError("Enum '${enumRuntime.name}' has no supertype", span)
                } else {
                    findTrait(enumRuntime, traitName)
                        ?: throw RuntimeError("Unknown supertype '$traitName'", span)
                }
                trait.methods[name]?.let { method ->
                    return enumMethodClosure(receiver, trait, method)
                }
                throw RuntimeError("Supertype '${trait.name}' has no member '$name'", span)
            }
            is VObject   -> {
                val trait = if (traitName == null) {
                    receiver.traits.firstOrNull()
                        ?: throw RuntimeError("Object has no supertype", span)
                } else {
                    receiver.traits.firstOrNull { it.name == traitName }
                        ?: throw RuntimeError("Unknown supertype '$traitName'", span)
                }
                trait.methods[name]?.let { method ->
                    val env = objectMethodEnv(receiver).define(ownerKey, VOwner(trait))
                    return VClosure(method.params, method.body, env, method.name)
                }
                throw RuntimeError("Supertype '${trait.name}' has no member '$name'", span)
            }
            else         -> throw RuntimeError("Super is only valid inside a class or enum method", span)
        }
    }

    private fun superClassMember(receiver: VInstance,
                                 owner: MethodOwner,
                                 traitName: String?,
                                 name: String,
                                 span: Span): Value {
        if (traitName != null) {
            val trait = findTrait(owner, traitName)
                ?: throw RuntimeError("Unknown supertype '$traitName'", span)
            trait.methods[name]?.let { method ->
                return methodClosure(receiver, MethodRef(trait, method))
            }
            throw RuntimeError("Supertype '$traitName' has no member '$name'", span)
        }
        val classOwner = owner as? ClassRuntime
            ?: throw RuntimeError("Super is only valid inside a class method", span)
        var current = classOwner.parent
        while (current != null) {
            current.methods[name]?.let { method ->
                return methodClosure(receiver, MethodRef(current, method))
            }
            current = current.parent
        }
        receiver.fields[name]?.let { return it }
        throw RuntimeError("Supertype of '${classOwner.name}' has no member '$name'", span)
    }

    private fun findTrait(owner: MethodOwner, name: String): TraitRuntime? {
        when (owner) {
            is ClassRuntime -> {
                var current: ClassRuntime? = owner
                while (current != null) {
                    current.traits.firstOrNull { it.name == name }?.let { return it }
                    current = current.parent
                }
            }
            is EnumRuntime  -> return owner.traits.firstOrNull { it.name == name }
            else            -> return null
        }
        return null
    }

    private fun nextStateKey(): String = "\$state#${stateCounter++}"

    private fun forceThunk(thunk: VThunk, handlers: HandlerStack, cont: Cont): Step {
        thunk.forced?.let { return bounce(cont, it, handlers) }
        if (thunk.forcing)
            throw RuntimeError("Cyclic lazy value")
        thunk.forcing = true
        return eval(thunk.expression, thunk.env, handlers) { value, hs ->
            thunk.forced = value
            thunk.forcing = false
            bounce(cont, value, hs)
        }
    }

    private fun integerTypeName(type: Type?): String? {
        val pruned = type?.let { TypeOps.prune(it) } ?: return null
        val name = when (pruned) {
            is TConst -> pruned.name
            is TApp -> (TypeOps.prune(pruned.const) as? TConst)?.name
            else -> null
        }
        return name?.takeIf { it == "Byte" || it == "Short" || it == "Int" || it == "Long" }
    }

    private fun normalizeInteger(type: Type?, value: Long): Long = when (integerTypeName(type)) {
        "Byte" -> value.toByte().toLong()
        "Short" -> value.toShort().toLong()
        "Int" -> value.toInt().toLong()
        else -> value
    }

    private fun normalizeValue(type: Type?, value: Value): Value
        = if (value is VInt) VInt(normalizeInteger(type, value.value)) else value

    private fun applyUnary(operator: UnaryOperator, value: Value): Value = when (operator) {
        UnaryOperator.NOT      -> VBool(!asBool(value))
        UnaryOperator.NEGATE   -> numericNegate(value)
        UnaryOperator.POSITIVE -> value
    }

    private fun numericNegate(value: Value): Value = when (value) {
        is VInt    -> VInt(-value.value)
        is VDouble -> VDouble(-value.value)
        else       -> throw RuntimeError("Expected a numeric value")
    }

    private fun applyBinary(operator: BinaryOperator, left: Value, right: Value, span: Span): Value = when (operator) {
        BinaryOperator.ADD           -> {
            if (left is VString && right is VString) {
                VString(left.value + right.value)
            } else {
                numericBinary(operator, left, right, span)
            }
        }
        BinaryOperator.SUBTRACT      -> numericBinary(operator, left, right, span)
        BinaryOperator.MULTIPLY      -> numericBinary(operator, left, right, span)
        BinaryOperator.DIVIDE        -> numericBinary(operator, left, right, span)
        BinaryOperator.REMAINDER     -> numericBinary(operator, left, right, span)
        BinaryOperator.AND           -> VBool(asBool(left) && asBool(right))
        BinaryOperator.OR            -> VBool(asBool(left) || asBool(right))
        BinaryOperator.EQUAL         -> VBool(valuesEqual(left, right))
        BinaryOperator.NOT_EQUAL     -> VBool(!valuesEqual(left, right))
        BinaryOperator.LESS          -> VBool(compare(left, right, span) < 0)
        BinaryOperator.LESS_EQUAL    -> VBool(compare(left, right, span) <= 0)
        BinaryOperator.GREATER       -> VBool(compare(left, right, span) > 0)
        BinaryOperator.GREATER_EQUAL -> VBool(compare(left, right, span) >= 0)
        BinaryOperator.BIT_AND       -> VInt(asLong(left, span) and asLong(right, span))
        BinaryOperator.BIT_OR        -> VInt(asLong(left, span) or asLong(right, span))
    }

    private fun numericBinary(operator: BinaryOperator, left: Value, right: Value, span: Span): Value {
        if (left is VDouble || right is VDouble) {
            val leftValue = asDouble(left, span)
            val rightValue = asDouble(right, span)
            return VDouble(when (operator) {
                BinaryOperator.ADD       -> leftValue + rightValue
                BinaryOperator.SUBTRACT  -> leftValue - rightValue
                BinaryOperator.MULTIPLY  -> leftValue * rightValue
                BinaryOperator.DIVIDE    -> {
                    if (rightValue == 0.0)
                        throw RuntimeError("Division by zero", span)
                    leftValue / rightValue
                }
                BinaryOperator.REMAINDER -> {
                    if (rightValue == 0.0)
                        throw RuntimeError("Division by zero", span)
                    leftValue % rightValue
                }
                else                     -> throw RuntimeError("Unsupported numeric operation", span)
            })
        }

        val leftValue = asLong(left, span)
        val rightValue = asLong(right, span)
        return VInt(when (operator) {
            BinaryOperator.ADD       -> leftValue + rightValue
            BinaryOperator.SUBTRACT  -> leftValue - rightValue
            BinaryOperator.MULTIPLY  -> leftValue * rightValue
            BinaryOperator.DIVIDE    -> {
                if (rightValue == 0L)
                    throw RuntimeError("Division by zero", span)
                leftValue / rightValue
            }
            BinaryOperator.REMAINDER -> {
                if (rightValue == 0L)
                    throw RuntimeError("Division by zero", span)
                leftValue % rightValue
            }
            else                     -> throw RuntimeError("Unsupported numeric operation", span)
        })
    }

    private fun asLong(value: Value, span: Span): Long = when (value) {
        is VInt -> value.value
        else    -> throw RuntimeError("Expected an integer", span)
    }

    private fun asDouble(value: Value, span: Span): Double = when (value) {
        is VDouble -> value.value
        is VInt    -> value.value.toDouble()
        else       -> throw RuntimeError("Expected a number", span)
    }

    private fun compare(left: Value, right: Value, span: Span): Int = when {
        left is VInt && right is VInt       -> left.value.compareTo(right.value)
        left is VDouble && right is VDouble -> left.value.compareTo(right.value)
        left is VString && right is VString -> left.value.compareTo(right.value)
        left is VChar && right is VChar     -> left.value.compareTo(right.value)
        else                                -> throw RuntimeError("Values are not comparable", span)
    }

    private fun valuesEqual(left: Value, right: Value): Boolean = when {
        left is VUnit && right is VUnit         -> true
        left is VInt && right is VInt           -> left.value == right.value
        left is VDouble && right is VDouble     -> left.value == right.value
        left is VBool && right is VBool         -> left.value == right.value
        left is VChar && right is VChar         -> left.value == right.value
        left is VString && right is VString     -> left.value == right.value
        left is VTuple && right is VTuple       -> left.fields.size == right.fields.size &&
            left.fields.zip(right.fields).all { (a, b) -> valuesEqual(a, b) }
        left is VCtor && right is VCtor         -> left.tag == right.tag &&
            left.fields.size == right.fields.size &&
            left.fields.zip(right.fields).all { (a, b) -> valuesEqual(a, b) }
        else                                    -> left === right
    }

    private fun asBool(value: Value): Boolean = when (value) {
        is VBool -> value.value
        else     -> throw RuntimeError("Expected a boolean")
    }

    private fun displayName(name: String): String = name.substringAfterLast('#')

    private fun render(value: Value): String = when (value) {
        is VUnit            -> "()"
        is VInt             -> value.value.toString()
        is VDouble          -> value.value.toString()
        is VBool            -> value.value.toString()
        is VChar            -> value.value.toString()
        is VString          -> value.value
        is VTuple           -> value.fields.joinToString(", ", "(", ")") { render(it) }
        is VCtor            -> {
            val name = constructorNames[value.tag] ?: "ctor"
            if (value.fields.isEmpty()) name
            else value.fields.joinToString(", ", "$name(", ")") { render(it) }
        }
        is VStateBinding    -> "<state ${value.name}>"
        is VDict            -> value.fields.keys.joinToString(", ", "{", "}")
        is VObject          -> value.fields.keys.joinToString(", ", "{", "}")
        is VInstance        -> "<${displayName(value.runtime.name)}>"
        is VSuper           -> "<super ${displayName(value.owner.name)}>"
        is VOwner           -> "<owner ${displayName(value.owner.name)}>"
        is VMethodRef       -> "<method ${value.name}>"
        is VObjectMethodRef -> "<method ${value.name}>"
        is VEnumMethodRef   -> "<method ${value.name}>"
        is VClass           -> "<class ${displayName(value.runtime.name)}>"
        is VClosure         -> "<function>"
        is VBuiltin         -> "<builtin ${value.name}>"
        is VOperation       -> "<operation ${displayName(value.name)}>"
        is VConstructor     -> "<constructor ${displayName(value.name)}>"
        is VThunk           -> value.forced?.let { render(it) } ?: "<lazy>"
        is VByName          -> "<by-name>"
        is VResume          -> "<resume>"
        is VExposeFactory   -> "<expose>"
    }
}