package dev.natsu.runtime

import dev.natsu.syntax.Argument
import dev.natsu.syntax.AssignExpr
import dev.natsu.syntax.BinaryExpr
import dev.natsu.syntax.BinaryOperator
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
import dev.natsu.syntax.Expr
import dev.natsu.syntax.ExprStatement
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.FieldAccessExpr
import dev.natsu.syntax.FloatLiteralExpr
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.HandleExpr
import dev.natsu.syntax.HandlerClause
import dev.natsu.syntax.IfExpr
import dev.natsu.syntax.IntLiteralExpr
import dev.natsu.syntax.LambdaExpr
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.LiteralPattern
import dev.natsu.syntax.MatchExpr
import dev.natsu.syntax.ModuleAST
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.Span
import dev.natsu.syntax.StringInterpolationPart
import dev.natsu.syntax.StringLiteralExpr
import dev.natsu.syntax.StringPart
import dev.natsu.syntax.StringTextPart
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
import dev.natsu.syntax.WildcardPattern
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintStream

class Interpreter(private val module: ModuleAST,
                  private val out: PrintStream = System.out,
                  private val input: BufferedReader = BufferedReader(InputStreamReader(System.`in`))) {
    private val globals = linkedMapOf<String, Value>()
    private val root = Env(globals, null)
    private val constructors = linkedMapOf<String, CtorRuntime>()
    private val constructorNames = linkedMapOf<Int, String>()
    private val classDeclarations = linkedMapOf<String, ClassDecl>()
    private val traitDeclarations = linkedMapOf<String, TraitDecl>()
    private val classRuntimes = linkedMapOf<String, ClassRuntime>()
    private val traitRuntimes = linkedMapOf<String, TraitRuntime>()
    private val objectValues = linkedMapOf<String, VObject>()
    private val effectOperations = linkedSetOf<String>()
    private val emptyHandlers: HandlerStack = emptyList()
    private val done: Cont = { value, _ -> Done(value) }
    private val selfKey = "\$self"
    private val ownerKey = "\$owner"
    private val throwOperation = "\$throw"
    private var stateCounter = 0

    fun execute(): Value {
        initialize()
        val main = globals["main"] ?: throw RuntimeError("No main function")
        return run(apply(main, emptyList(), emptyHandlers, done))
    }

    fun initialize() {
        prepareBuiltins()
        prepareEffects()
        prepareEnums()
        prepareFunctions()
        prepareClasses()
        prepareObjects()
        prepareExposes()
        prepareTopLevelLets()
    }

    fun topLevel(name: String): Value? = globals[name]

    fun display(value: Value): String = render(value)

    private fun prepareBuiltins() {
        globals["println"] = VBuiltin("println", 1) { values ->
            out.println(render(values.first()))
            VUnit
        }
        globals["print"] = VBuiltin("print", 1) { values ->
            out.print(render(values.first()))
            VUnit
        }
        globals["readln"] = VBuiltin("readln", 0) {
            VString(input.readLine() ?: "")
        }
    }

    private fun prepareEffects() {
        module.declarations.forEach { decl ->
            if (decl is EffectDecl) {
                decl.operations.forEach { operation ->
                    effectOperations.add(operation.name)
                    globals[operation.name] = VOperation(operation.name, operation.params.size)
                }
            }
        }
    }

    private fun prepareEnums() {
        var nextTag = 0
        module.declarations.forEach { decl ->
            if (decl is EnumDecl) {
                decl.cases.forEach { case ->
                    val tag = nextTag++
                    val runtime = CtorRuntime(case.name, tag, case.fields.size)
                    constructors[case.name] = runtime
                    constructorNames[tag] = case.name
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
    }

    private fun prepareFunctions() {
        module.declarations.forEach { decl ->
            if (decl is FunctionDecl) {
                globals[decl.name] = closure(decl, root)
            }
        }
    }

    private fun prepareClasses() {
        module.declarations.forEach { decl ->
            when (decl) {
                is ClassDecl -> classDeclarations[decl.name] = decl
                is TraitDecl -> traitDeclarations[decl.name] = decl
                else         -> Unit
            }
        }
        classDeclarations.values.forEach { buildClassRuntime(it, linkedSetOf()) }
        classRuntimes.values.forEach { runtime ->
            globals[runtime.name] = VClass(runtime, emptyMap())
        }
    }

    private fun buildClassRuntime(decl: ClassDecl, visiting: MutableSet<String>): ClassRuntime {
        classRuntimes[decl.name]?.let { return it }
        if (!visiting.add(decl.name)) {
            throw RuntimeError("Cyclic class inheritance involving '${decl.name}'", decl.span)
        }

        var parent: ClassRuntime? = null
        var parentArguments: List<Argument> = emptyList()
        val traits = arrayListOf<TraitRuntime>()
        decl.parents.forEach { parentRef ->
            val name = parentRef.name.text.substringAfterLast('.')
            val parentDecl = classDeclarations[name]
            if (parentDecl != null) {
                if (parent != null) {
                    throw RuntimeError("Class '${decl.name}' has more than one class parent", parentRef.span)
                }
                parent = buildClassRuntime(parentDecl, visiting)
                parentArguments = parentRef.arguments
            } else {
                val traitDecl = traitDeclarations[name]
                    ?: throw RuntimeError("Unknown parent '$name' for class '${decl.name}'", parentRef.span)
                traits.add(buildTraitRuntime(traitDecl))
            }
        }

        val params = decl.params.map { RuntimeParameter(it.name, it.type is ByNeedTypeAST) }
        val methods = linkedMapOf<String, MethodRuntime>()
        decl.members.forEach { member ->
            if (member is FunctionDecl && member.body != null) {
                methods[member.name] = MethodRuntime(
                    member.name,
                    member.params.map { RuntimeParameter(it.name, it.type is ByNeedTypeAST) },
                    member.body)
            }
        }
        val fieldInitializers = decl.members.mapNotNull { member ->
            if (member is LetDecl && member.pattern == null && member.byHandler == null) {
                member.initializer?.let { FieldRuntime(member.name, it, member.modifiers.isLazy) }
            } else {
                null
            }
        }
        val runtime = ClassRuntime(
            decl.name,
            params,
            decl.params.filter { it.isField }.map { it.name }.toSet(),
            parent,
            parentArguments,
            traits,
            fieldInitializers,
            methods,
        )
        classRuntimes[decl.name] = runtime
        visiting.remove(decl.name)
        return runtime
    }

    private fun buildTraitRuntime(decl: TraitDecl): TraitRuntime {
        traitRuntimes[decl.name]?.let { return it }
        val methods = linkedMapOf<String, MethodRuntime>()
        decl.members.forEach { member ->
            if (member is FunctionDecl && member.body != null) {
                methods[member.name] = MethodRuntime(
                    member.name,
                    member.params.map { RuntimeParameter(it.name, it.type is ByNeedTypeAST) },
                    member.body)
            }
        }
        val runtime = TraitRuntime(decl.name, methods)
        traitRuntimes[decl.name] = runtime
        return runtime
    }

    private fun prepareObjects() {
        module.declarations.forEach { decl ->
            if (decl is ObjectDecl) {
                val fields = linkedMapOf<String, Value>()
                decl.members.forEach { member ->
                    if (member is LetDecl && member.pattern == null) {
                        val initializer = member.initializer ?: return@forEach
                        if (member.modifiers.isLazy) {
                            fields[member.name] = VThunk(initializer, root)
                        } else {
                            fields[member.name] = run(eval(initializer, root, emptyHandlers, done))
                        }
                    }
                }
                val fieldEnv = fields.entries.fold(root) { env, (name, value) -> env.define(name, value) }
                decl.members.forEach { member ->
                    if (member is FunctionDecl && member.body != null) {
                        fields[member.name] = closure(member, fieldEnv)
                    }
                }
                val value = VObject(fields)
                objectValues[decl.name] = value
                val classValue = globals[decl.name]
                if (classValue is VClass) {
                    globals[decl.name] = VClass(classValue.runtime, fields)
                } else {
                    globals[decl.name] = value
                }
            }
        }
    }

    private fun prepareExposes() {
        module.declarations.forEach { decl ->
            if (decl is ExposeDecl) {
                globals[decl.name] = exposeValue(decl, root)
            }
        }
    }

    private fun prepareTopLevelLets() {
        module.declarations.forEach { decl ->
            if (decl is LetDecl) {
                initializeTopLevelLet(decl)
            }
        }
    }

    private fun initializeTopLevelLet(decl: LetDecl) {
        if (decl.pattern != null) {
            val initializer = decl.initializer ?: return
            val value = run(eval(initializer, root, emptyHandlers, done))
            bindTopLevel(decl.pattern, value)
            return
        }
        if (decl.byHandler != null) {
            throw RuntimeError("State bindings are only allowed inside functions", decl.span)
        }
        val initializer = decl.initializer ?: return
        if (decl.modifiers.isLazy) {
            globals[decl.name] = VThunk(initializer, root)
        } else {
            globals[decl.name] = run(eval(initializer, root, emptyHandlers, done))
        }
    }

    private fun bindTopLevel(pattern: Pattern, value: Value) {
        when (pattern) {
            is WildcardPattern    -> Unit
            is VariablePattern    -> globals[pattern.name] = value
            is TuplePattern       -> {
                val tuple = value as? VTuple ?: throw RuntimeError("Expected a tuple in top-level let", pattern.span)
                pattern.elements.forEachIndexed { index, element -> bindTopLevel(element, tuple.fields[index]) }
            }
            is ConstructorPattern -> {
                val ctor = value as? VCtor ?: throw RuntimeError("Expected a constructor in top-level let", pattern.span)
                val runtime = constructors[pattern.name] ?: throw RuntimeError("Unknown constructor '${pattern.name}'", pattern.span)
                if (ctor.tag != runtime.tag) throw RuntimeError("Pattern did not match", pattern.span)
                pattern.arguments.forEachIndexed { index, element -> bindTopLevel(element, ctor.fields[index]) }
            }
            is OrPattern          -> bindTopLevel(pattern.alternatives.first(), value)
            else                  -> throw RuntimeError("Refutable top-level let pattern", pattern.span)
        }
    }

    private fun closure(decl: FunctionDecl, env: Env): VClosure {
        val body = decl.body ?: throw RuntimeError("Function '${decl.name}' has no body", decl.span)
        return VClosure(decl.params.map { RuntimeParameter(it.name, it.type is ByNeedTypeAST) },
                        body, env, decl.name)
    }

    private fun lambdaClosure(expression: LambdaExpr, env: Env): VClosure
        = VClosure(expression.params.map { RuntimeParameter(it.name, it.type is ByNeedTypeAST) },
                   expression.body, env)

    private fun exposeValue(decl: ExposeDecl, env: Env): Value {
        val members = linkedMapOf<String, ExposeMember>()
        decl.members.forEach { member ->
            if (member is FunctionDecl && member.body != null) {
                members[member.name] = ExposeMember(
                    member.params.map { RuntimeParameter(it.name, it.type is ByNeedTypeAST) },
                    member.body)
            }
        }
        val params = decl.params.map { RuntimeParameter(it.name, it.type is ByNeedTypeAST) }
        return if (params.isEmpty() && !decl.hasParameterList) {
            VDict(members.mapValues { (name, member) -> memberClosure(name, member, env) })
        } else {
            VExposeFactory(params, members, env)
        }
    }

    private fun memberClosure(name: String, member: ExposeMember, env: Env): VClosure
        = VClosure(member.params, member.body, env, name)

    private fun eval(expression: Expr, env: Env, handlers: HandlerStack, cont: Cont): Step = when (expression) {
        is IntLiteralExpr    -> bounce(cont, VInt(expression.value ?: 0L), handlers)
        is FloatLiteralExpr  -> bounce(cont, VDouble(expression.value ?: 0.0), handlers)
        is BoolLiteralExpr   -> bounce(cont, VBool(expression.value), handlers)
        is CharLiteralExpr   -> bounce(cont, VChar(expression.value), handlers)
        is UnitLiteralExpr   -> bounce(cont, VUnit, handlers)
        is StringLiteralExpr -> evalString(expression, env, handlers, cont)
        is VariableExpr      -> evalVariable(expression, env, handlers, cont)
        is FieldAccessExpr   -> {
            eval(expression.receiver, env, handlers) { receiver, hs ->
                val value = field(receiver, expression.name, expression.span)
                bounce(cont, value, hs)
            }
        }
        is SuperExpr         -> evalSuper(expression, env, handlers, cont)
        is CallExpr          -> evalCall(expression, env, handlers, cont)
        is UnaryExpr         -> {
            eval(expression.operand, env, handlers) { value, hs ->
                bounce(cont, applyUnary(expression.operator, value), hs)
            }
        }
        is BinaryExpr        -> {
            eval(expression.left, env, handlers) { left, hs ->
                eval(expression.right, env, hs) { right, inner ->
                    bounce(cont, applyBinary(expression.operator, left, right, expression.span), inner)
                }
            }
        }
        is AssignExpr        -> evalAssign(expression, env, handlers, cont)
        is BlockExpr         -> evalBlock(expression, env, handlers, cont)
        is IfExpr            -> {
            eval(expression.condition, env, handlers) { condition, hs ->
                if (asBool(condition)) {
                    eval(expression.thenBranch, env, hs, cont)
                } else {
                    expression.elseBranch?.let { eval(it, env, hs, cont) } ?: bounce(cont, VUnit, hs)
                }
            }
        }
        is LambdaExpr        -> bounce(cont, lambdaClosure(expression, env), handlers)
        is HandleExpr        -> evalHandle(expression, env, handlers, cont)
        is ThrowExpr         -> evalThrow(expression, env, handlers, cont)
        is CatchExpr         -> evalCatch(expression, env, handlers, cont)
        is MatchExpr         -> evalMatch(expression, env, handlers, cont)
        is TupleExpr         -> evalElements(expression.elements, env, handlers, arrayListOf()) { values, hs ->
            bounce(cont, VTuple(values), hs)
        }
        is TupleIndexExpr    -> {
            eval(expression.receiver, env, handlers) { value, hs ->
                val tuple = value as? VTuple
                    ?: throw RuntimeError("Expected a tuple", expression.span)
                if (expression.index !in tuple.fields.indices)
                    throw RuntimeError("Tuple index out of bounds", expression.span)
                bounce(cont, tuple.fields[expression.index], hs)
            }
        }
    }

    private fun evalVariable(expression: VariableExpr, env: Env, handlers: HandlerStack, cont: Cont): Step {
        val value = env.lookup(expression.name)
            ?: throw RuntimeError("Unknown value '${expression.name}'", expression.span)
        return when (value) {
            is VStateBinding -> {
                val frame = handlers.asReversed()
                    .firstOrNull { it is StateFrame && it.key == value.key } as? StateFrame
                    ?: throw RuntimeError("State binding '${value.name}' is out of scope", expression.span)
                bounce(cont, frame.state, handlers)
            }
            is VByName       -> eval(value.expression, value.env, handlers, cont)
            is VThunk        -> forceThunk(value, handlers, cont)
            else             -> bounce(cont, value, handlers)
        }
    }

    private fun evalSuper(expression: SuperExpr, env: Env, handlers: HandlerStack, cont: Cont): Step {
        val receiver = env.lookup(selfKey) as? VInstance
            ?: throw RuntimeError("Super is only valid inside a class method", expression.span)
        val owner = (env.lookup(ownerKey) as? VOwner)?.owner
            ?: throw RuntimeError("Super is only valid inside a class method", expression.span)
        return bounce(cont, VSuper(receiver, owner, expression.traitName), handlers)
    }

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

    private fun evalCall(expression: CallExpr, env: Env, handlers: HandlerStack, cont: Cont): Step
        = eval(expression.callee, env, handlers) { callee, hs ->
            evalArguments(callee, expression.arguments, 0, arrayListOf(), env, hs) { values, inner ->
                apply(callee, values, inner, cont)
            }
        }

    private fun evalArguments(callee: Value,
                              arguments: List<Argument>,
                              index: Int,
                              values: MutableList<Value>,
                              env: Env,
                              handlers: HandlerStack,
                              cont: (List<Value>, HandlerStack) -> Step): Step {
        if (index == arguments.size)
            return cont(values, handlers)

        val argument = arguments[index]
        val byName = callee is VClosure && callee.params.getOrNull(index)?.byName == true
        if (byName) {
            values.add(VByName(argument.value, env))
            return evalArguments(callee, arguments, index + 1, values, env, handlers, cont)
        }
        return eval(argument.value, env, handlers) { value, hs ->
            values.add(value)
            evalArguments(callee, arguments, index + 1, values, env, hs, cont)
        }
    }

    private fun apply(function: Value, arguments: List<Value>, handlers: HandlerStack, cont: Cont): Step= when (function) {
        is VClosure      -> {
            if (arguments.size != function.params.size)
                throw RuntimeError("Expected ${function.params.size} argument(s), found ${arguments.size}")
            var callEnv = function.env
            function.selfName?.let { callEnv = callEnv.define(it, function) }
            function.params.forEachIndexed { index, parameter ->
                callEnv = callEnv.define(parameter.name, arguments[index])
            }
            eval(function.body, callEnv, handlers, cont)
        }
        is VBuiltin      -> {
            if (arguments.size != function.arity)
                throw RuntimeError("Builtin '${function.name}' expects ${function.arity} argument(s)")
            bounce(cont, function.body(arguments), handlers)
        }
        is VConstructor  -> {
            if (arguments.size != function.arity)
                throw RuntimeError("Constructor '${function.name}' expects ${function.arity} argument(s)")
            bounce(cont, function.construct(arguments), handlers)
        }
        is VClass        -> instantiateClass(function.runtime, arguments, handlers, cont)
        is VOperation    -> {
            if (arguments.size != function.arity)
                throw RuntimeError("Operation '${function.name}' expects ${function.arity} argument(s)")
            perform(function.name, arguments, handlers, cont)
        }
        is VResume       -> {
            if (arguments.size != 1)
                throw RuntimeError("resume expects one argument")
            val activation = function.frame.activate(cont)
            bounce(function.continuation, arguments.first(), resumeHandlers(function, activation, handlers))
        }
        is VMethodRef    -> {
            val resolved = lookupMethod(function.receiver.runtime, function.name)
                ?: throw RuntimeError("Instance '${function.receiver.runtime.name}' has no member '${function.name}'")
            apply(methodClosure(function.receiver, resolved), arguments, handlers, cont)
        }
        is VExposeFactory -> {
            if (arguments.size != function.params.size)
                throw RuntimeError("Expose factory expects ${function.params.size} argument(s)")
            var exposeEnv = function.env
            function.params.forEachIndexed { index, parameter ->
                exposeEnv = exposeEnv.define(parameter.name, arguments[index])
            }
            val fields = function.members.mapValues { (name, member) ->
                memberClosure(name, member, exposeEnv) as Value
            }
            bounce(cont, VDict(fields), handlers)
        }
        else             -> throw RuntimeError("Value is not callable")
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
                                 cont: Cont): Step {
        if (arguments.size != runtime.params.size)
            throw RuntimeError("Class '${runtime.name}' expects ${runtime.params.size} argument(s), found ${arguments.size}")
        var constructorEnv = root
        runtime.params.forEachIndexed { index, parameter ->
            constructorEnv = constructorEnv.define(parameter.name, arguments[index])
        }
        return buildInstanceFields(runtime, constructorEnv, arguments, handlers) { fields, hs ->
            bounce(cont, VInstance(runtime, fields), hs)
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
            throw RuntimeError(
                "Class '${runtime.name}' expects ${parent.params.size} parent argument(s), found ${runtime.parentArguments.size}")
        return evalArgumentValues(runtime.parentArguments, parent.params, constructorEnv, handlers) { parentArguments, hs ->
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

    private fun evalArgumentValues(arguments: List<Argument>,
                                   params: List<RuntimeParameter>,
                                   env: Env,
                                   handlers: HandlerStack,
                                   cont: (List<Value>, HandlerStack) -> Step): Step {
        fun loop(index: Int, values: MutableList<Value>, stack: HandlerStack): Step {
            if (index == arguments.size)
                return cont(values, stack)
            val argument = arguments[index]
            if (params.getOrNull(index)?.byName == true) {
                values.add(VByName(argument.value, env))
                return loop(index + 1, values, stack)
            }
            return eval(argument.value, env, stack) { value, hs ->
                values.add(value)
                loop(index + 1, values, hs)
            }
        }
        return loop(0, arrayListOf(), handlers)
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

    private fun evalHandle(expression: HandleExpr, env: Env, handlers: HandlerStack, cont: Cont): Step {
        val clauses = linkedMapOf<String, HandlerClause>()
        expression.clauses.forEach { clauses[it.operation] = it }
        val frame = HandlerFrame(clauses, env, handlers, cont)
        val actionCont: Cont = { value, hs ->
            val outer = hs.filterNot { it is HandlerFrame && it.context === frame.context }
            bounce(frame.context.leave(), value, outer)
        }
        return eval(expression.action, env, handlers.push(frame), actionCont)
    }

    private fun evalThrow(expression: ThrowExpr, env: Env, handlers: HandlerStack, cont: Cont): Step
        = eval(expression.value, env, handlers) { value, hs ->
            val message = value as? VString
                ?: throw RuntimeError("throw expects a String", expression.span)
            if (hs.none { it is HandlerFrame && it.clauses.containsKey(throwOperation) }) {
                throw RuntimeError("Uncaught exception: ${message.value}", expression.span)
            }
            perform(throwOperation, listOf(message), hs, cont)
        }

    private fun evalCatch(expression: CatchExpr, env: Env, handlers: HandlerStack, cont: Cont): Step {
        val clause = HandlerClause(
            throwOperation,
            listOf(expression.binding),
            expression.handler,
            expression.span,
        )
        val frame = HandlerFrame(mapOf(throwOperation to clause), env, handlers, cont)
        val actionCont: Cont = { value, hs ->
            val outer = hs.filterNot { it is HandlerFrame && it.context === frame.context }
            bounce(frame.context.leave(), value, outer)
        }
        return eval(expression.action, env, handlers.push(frame), actionCont)
    }

    private fun evalMatch(expression: MatchExpr, env: Env, handlers: HandlerStack, cont: Cont): Step
        = eval(expression.scrutinee, env, handlers) { value, hs ->
            tryMatchBranch(expression, 0, value, env, hs, cont)
        }

    private fun tryMatchBranch(expression: MatchExpr,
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
            matchPattern(branch.pattern, value, env) ?: return tryMatchBranch(expression, index + 1, value, env, handlers, cont)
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

    private fun matchPattern(pattern: Pattern, value: Value, env: Env): Env? = when (pattern) {
        is WildcardPattern    -> env
        is VariablePattern    -> env.define(pattern.name, value)
        is LiteralPattern     -> if (literalEqual(pattern.expression, value)) env else null
        is TuplePattern       -> {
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
        is ConstructorPattern -> {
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
        is OrPattern          -> pattern.alternatives.firstNotNullOfOrNull { matchPattern(it, value, env) }
    }

    private fun literalEqual(expression: Expr, value: Value): Boolean = when (expression) {
        is IntLiteralExpr    -> value is VInt && value.value == (expression.value ?: 0L)
        is FloatLiteralExpr  -> value is VDouble && value.value == (expression.value ?: 0.0)
        is BoolLiteralExpr   -> value is VBool && value.value == expression.value
        is CharLiteralExpr   -> value is VChar && value.value == expression.value
        is UnitLiteralExpr   -> value is VUnit
        is StringLiteralExpr -> value is VString && value.value == stringLiteral(expression)
        else                 -> false
    }

    private fun evalString(expression: StringLiteralExpr, env: Env, handlers: HandlerStack, cont: Cont): Step {
        val builder = StringBuilder()
        return evalStringPart(expression.parts, 0, builder, env, handlers) { hs ->
            bounce(cont, VString(builder.toString()), hs)
        }
    }

    private fun evalStringPart(parts: List<StringPart>,
                               index: Int,
                               builder: StringBuilder,
                               env: Env,
                               handlers: HandlerStack,
                               cont: (HandlerStack) -> Step): Step {
        if (index == parts.size)
            return cont(handlers)
        return when (val part = parts[index]) {
            is StringTextPart          -> {
                builder.append(part.text)
                evalStringPart(parts, index + 1, builder, env, handlers, cont)
            }
            is StringInterpolationPart -> {
                eval(part.expression, env, handlers) { value, hs ->
                    builder.append(render(value))
                    evalStringPart(parts, index + 1, builder, env, hs, cont)
                }
            }
        }
    }

    private fun stringLiteral(expression: StringLiteralExpr): String
        = expression.parts.joinToString("") { part ->
            when (part) {
                is StringTextPart          -> part.text
                is StringInterpolationPart -> render(run(eval(part.expression, root, emptyHandlers, done)))
            }
        }

    private fun evalElements(elements: List<Expr>,
                             env: Env,
                             handlers: HandlerStack,
                             values: MutableList<Value>,
                             cont: (List<Value>, HandlerStack) -> Step): Step {
        if (values.size == elements.size)
            return cont(values, handlers)
        return eval(elements[values.size], env, handlers) { value, hs ->
            values.add(value)
            evalElements(elements, env, hs, values, cont)
        }
    }

    private fun evalBlock(expression: BlockExpr, outer: Env, handlers: HandlerStack, cont: Cont): Step
        = evalStatements(expression.statements, 0, outer, handlers, linkedSetOf(), cont)

    private fun evalStatements(statements: List<BlockStatement>,
                               index: Int,
                               env: Env,
                               handlers: HandlerStack,
                               localStates: MutableSet<String>,
                               cont: Cont): Step {
        if (index == statements.size)
            return bounce(cont, VUnit, leaveBlock(handlers, localStates))
        return when (val statement = statements[index]) {
            is ExprStatement -> eval(statement.expression, env, handlers) { value, hs ->
                if (index == statements.lastIndex) {
                    bounce(cont, value, leaveBlock(hs, localStates))
                } else {
                    evalStatements(statements, index + 1, env, hs, localStates, cont)
                }
            }
            is DeclStatement -> {
                val stateKey = if (statement.declaration is LetDecl && statement.declaration.byHandler != null) {
                    nextStateKey()
                } else {
                    null
                }
                evalLocalDeclaration(statement.declaration, env, handlers, stateKey) { nextEnv, hs ->
                    if (stateKey != null) {
                        localStates.add(stateKey)
                    }
                    if (index == statements.lastIndex) {
                        bounce(cont, VUnit, leaveBlock(hs, localStates))
                    } else {
                        evalStatements(statements, index + 1, nextEnv, hs, localStates, cont)
                    }
                }
            }
        }
    }

    private fun leaveBlock(handlers: HandlerStack, localStates: Set<String>): HandlerStack
        = handlers.filterNot { it is StateFrame && it.key in localStates }

    private fun nextStateKey(): String = "\$state#${stateCounter++}"

    private fun evalLocalDeclaration(decl: Decl,
                                     env: Env,
                                     handlers: HandlerStack,
                                     stateKey: String?,
                                     cont: (Env, HandlerStack) -> Step): Step = when (decl) {
        is LetDecl      -> {
            if (decl.pattern != null) {
                val initializer = decl.initializer
                    ?: throw RuntimeError("Destructuring let requires an initializer", decl.span)
                eval(initializer, env, handlers) { value, hs ->
                    val bound = matchPattern(decl.pattern, value, env)
                        ?: throw RuntimeError("Refutable pattern in let", decl.span)
                    cont(bound, hs)
                }
            } else if (decl.byHandler != null) {
                val key = stateKey
                    ?: throw RuntimeError("State binding is missing its handler key", decl.span)
                eval(decl.byHandler.initial, env, handlers) { value, hs ->
                    val binding = VStateBinding(key, decl.name)
                    cont(env.define(decl.name, binding), hs.push(StateFrame(key, value)))
                }
            } else {
                val initializer = decl.initializer
                    ?: throw RuntimeError("Let requires an initializer", decl.span)
                if (decl.modifiers.isLazy) {
                    cont(env.define(decl.name, VThunk(initializer, env)), handlers)
                } else {
                    eval(initializer, env, handlers) { value, hs ->
                        cont(env.define(decl.name, value), hs)
                    }
                }
            }
        }
        is FunctionDecl -> {
            val value = closure(decl, env)
            cont(env.define(decl.name, value), handlers)
        }
        is ObjectDecl   -> cont(env.define(decl.name, localObject(decl, env)), handlers)
        is ExposeDecl   -> cont(env.define(decl.name, exposeValue(decl, env)), handlers)
        else            -> cont(env, handlers)
    }

    private fun localObject(decl: ObjectDecl, env: Env): VObject {
        val fields = linkedMapOf<String, Value>()
        decl.members.forEach { member ->
            if (member is LetDecl && member.pattern == null) {
                val initializer = member.initializer ?: return@forEach
                fields[member.name] = run(eval(initializer, env, emptyHandlers, done))
            }
        }
        val fieldEnv = fields.entries.fold(env) { current, (name, value) -> current.define(name, value) }
        decl.members.forEach { member ->
            if (member is FunctionDecl && member.body != null) {
                fields[member.name] = closure(member, fieldEnv)
            }
        }
        return VObject(fields)
    }

    private fun field(receiver: Value, name: String, span: Span): Value = when (receiver) {
        is VDict     -> receiver.fields[name] ?: throw RuntimeError("Dictionary has no member '$name'", span)
        is VObject   -> receiver.fields[name] ?: throw RuntimeError("Object has no member '$name'", span)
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
        var env = root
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
        if (traitName != null) {
            val trait = findTrait(owner, traitName)
                ?: throw RuntimeError("Unknown supertype '$traitName'", span)
            trait.methods[name]?.let { method ->
                return methodClosure(superValue.receiver, MethodRef(trait, method))
            }
            throw RuntimeError("Supertype '$traitName' has no member '$name'", span)
        }
        val classOwner = owner as? ClassRuntime
            ?: throw RuntimeError("Super is only valid inside a class method", span)
        var current = classOwner.parent
        while (current != null) {
            current.methods[name]?.let { method ->
                return methodClosure(superValue.receiver, MethodRef(current, method))
            }
            current = current.parent
        }
        superValue.receiver.fields[name]?.let { return it }
        throw RuntimeError("Supertype of '${classOwner.name}' has no member '$name'", span)
    }

    private fun findTrait(owner: MethodOwner, name: String): TraitRuntime? {
        var current: ClassRuntime? = owner as? ClassRuntime ?: return null
        while (current != null) {
            current.traits.firstOrNull { it.name == name }?.let { return it }
            current = current.parent
        }
        return null
    }

    private fun evalAssign(expression: AssignExpr, env: Env, handlers: HandlerStack, cont: Cont): Step {
        val target = expression.target
        if (target !is VariableExpr)
            throw RuntimeError("Assignment target must be a binding", target.span)
        val current = env.lookup(target.name)
            ?: throw RuntimeError("Unknown value '${target.name}'", target.span)
        val binding = current as? VStateBinding
            ?: throw RuntimeError("Cannot assign to immutable binding '${target.name}'", target.span)
        return eval(expression.value, env, handlers) { value, hs ->
            val index = hs.indexOfLast { it is StateFrame && it.key == binding.key }
            if (index < 0)
                throw RuntimeError("State binding '${target.name}' is out of scope", target.span)
            val updated = hs.toMutableList()
            updated[index] = StateFrame(binding.key, value)
            bounce(cont, VUnit, updated)
        }
    }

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
                    if (rightValue == 0.0) throw RuntimeError("Division by zero", span)
                    leftValue / rightValue
                }
                BinaryOperator.REMAINDER -> {
                    if (rightValue == 0.0) throw RuntimeError("Division by zero", span)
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
                if (rightValue == 0L) throw RuntimeError("Division by zero", span)
                leftValue / rightValue
            }
            BinaryOperator.REMAINDER -> {
                if (rightValue == 0L) throw RuntimeError("Division by zero", span)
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

    private fun render(value: Value): String = when (value) {
        is VUnit          -> "()"
        is VInt           -> value.value.toString()
        is VDouble        -> value.value.toString()
        is VBool          -> value.value.toString()
        is VChar          -> value.value.toString()
        is VString        -> value.value
        is VTuple         -> value.fields.joinToString(", ", "(", ")") { render(it) }
        is VCtor          -> {
            val name = constructorNames[value.tag] ?: "ctor"
            if (value.fields.isEmpty()) name
            else value.fields.joinToString(", ", "$name(", ")") { render(it) }
        }
        is VStateBinding  -> "<state ${value.name}>"
        is VDict          -> value.fields.keys.joinToString(", ", "{", "}")
        is VObject        -> value.fields.keys.joinToString(", ", "{", "}")
        is VInstance      -> "<${value.runtime.name}>"
        is VSuper         -> "<super ${value.owner.name}>"
        is VOwner         -> "<owner ${value.owner.name}>"
        is VMethodRef     -> "<method ${value.name}>"
        is VClass         -> "<class ${value.runtime.name}>"
        is VClosure       -> "<function>"
        is VBuiltin       -> "<builtin ${value.name}>"
        is VOperation     -> "<operation ${value.name}>"
        is VConstructor   -> "<constructor ${value.name}>"
        is VThunk         -> value.forced?.let { render(it) } ?: "<lazy>"
        is VByName        -> "<by-name>"
        is VResume        -> "<resume>"
        is VExposeFactory -> "<expose>"
    }
}
