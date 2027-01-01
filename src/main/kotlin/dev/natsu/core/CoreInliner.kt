package dev.natsu.core

import dev.natsu.syntax.Span
import dev.natsu.type.TApp
import dev.natsu.type.TConst
import dev.natsu.type.TFun
import dev.natsu.type.Type
import dev.natsu.type.TypeOps

class CoreInliner(private val program: CoreProgram) {
    private val functions = program.functions.associateBy { it.name }
    private val classes = program.classes.associateBy { it.name }
    private val objects = program.objects.associateBy { it.name }
    private var fresh = 0
    private val inlineableBodies = java.util.IdentityHashMap<CExpr, Boolean>()

    private data class FieldMeta(val lazy: Boolean)

    private class FieldCollector(val prefix: String,
                                 val receiver: CAtom,
                                 val fields: Map<String, FieldMeta>) {
        data class Use(val temp: String, val type: Type, val span: Span)

        val uses = linkedMapOf<String, Use>()

        fun tempFor(name: String, type: Type, span: Span): String {
            uses[name]?.let { return it.temp }
            val temp = "${prefix}field${uses.size}"
            uses[name] = Use(temp, type, span)
            return temp
        }
    }

    private data class Env(val params: Map<String, CAtom> = emptyMap(),
                           val locals: Map<String, String> = emptyMap(),
                           val prefix: String? = null,
                           val receiver: CAtom? = null,
                           val fields: FieldCollector? = null)

    private sealed interface MemberOwner {
        val displayName: String
        val typeParams: List<dev.natsu.type.TVar>
    }

    private data class ClassOwner(val owner: CClass) : MemberOwner {
        override val displayName: String get() = owner.name
        override val typeParams get() = owner.typeParams
    }

    private data class ObjectOwner(val owner: CObject) : MemberOwner {
        override val displayName: String get() = owner.name
        override val typeParams get() = emptyList<dev.natsu.type.TVar>()
    }

    private data class MemberTarget(val owner: MemberOwner, val method: CMethod)

    fun run(): CoreProgram = CoreProgram(
        functions = program.functions.map { function ->
            function.copy(body = inlineExpr(function.body, Env(), setOf("f:${function.name}")))
        },
        classes = program.classes.map { cls ->
            transformClass(cls)
        },
        traits = program.traits.map { trait ->
            trait.copy(methods = trait.methods.map { transformMethod(it, setOf("m:${trait.name}#${it.name}")) })
        },
        enums = program.enums.map { enum ->
            enum.copy(methods = enum.methods.map { transformMethod(it, setOf("m:${enum.name}#${it.name}")) })
        },
        effects = program.effects,
        objects = program.objects.map { obj ->
            transformObject(obj)
        },
        exposes = program.exposes.map { expose ->
            expose.copy(members = expose.members.map { transformMethod(it, setOf("m:${expose.name}#${it.name}")) })
        },
        values = program.values.map { value ->
            value.copy(value = inlineExpr(value.value, Env(), emptySet()))
        },
    )

    private fun transformClass(cls: CClass): CClass {
        val parent = cls.parent?.let { parent ->
            parent.copy(arguments = parent.arguments.map { inlineExpr(it, Env(), emptySet()) })
        }
        return cls.copy(
            parent = parent,
            fields = cls.fields.map { field ->
                field.copy(initializer = inlineExpr(field.initializer, Env(), emptySet()))
            },
            methods = cls.methods.map { method ->
                transformMethod(method, setOf("m:${cls.name}#${method.name}"))
            },
        )
    }

    private fun transformObject(obj: CObject): CObject {
        val parent = obj.parent?.let { parent ->
            parent.copy(arguments = parent.arguments.map { inlineExpr(it, Env(), emptySet()) })
        }
        return obj.copy(
            parent = parent,
            fields = obj.fields.map { field ->
                field.copy(initializer = inlineExpr(field.initializer, Env(), emptySet()))
            },
            methods = obj.methods.map { method ->
                transformMethod(method, setOf("m:${obj.name}#${method.name}"))
            },
        )
    }

    private fun transformMethod(method: CMethod, stack: Set<String>): CMethod =
        method.copy(body = inlineExpr(method.body, Env(), stack))

    private fun inlineExpr(expression: CExpr, env: Env, stack: Set<String>): CExpr = when (expression) {
        is CAtomExpr -> CAtomExpr(inlineAtom(expression.atom, env, stack))
        is CLet -> {
            val inlined = inlineMethodLet(expression, env, stack)
            if (inlined != null) {
                inlined
            } else {
                val name = allocateLocal(env, expression.name)
                CLet(name,
                     inlineExpr(expression.value, env, stack),
                     inlineExpr(expression.body, env.copy(locals = env.locals + (expression.name to name)), stack),
                     expression.span)
            }
        }
        is CLazyLet -> {
            val name = allocateLocal(env, expression.name)
            CLazyLet(name,
                     inlineExpr(expression.value, env, stack),
                     inlineExpr(expression.body, env.copy(locals = env.locals + (expression.name to name)), stack),
                     expression.span)
        }
        is CLetPattern -> {
            val value = inlineExpr(expression.value, env, stack)
            val (pattern, bindings) = renamePattern(expression.pattern, env)
            CLetPattern(pattern, value,
                        inlineExpr(expression.body, env.copy(locals = env.locals + bindings), stack),
                        expression.span)
        }
        is CSeq -> CSeq(inlineExpr(expression.head, env, stack),
                        inlineExpr(expression.tail, env, stack),
                        expression.span)
        is CIf -> CIf(inlineAtom(expression.condition, env, stack),
                      inlineExpr(expression.thenBranch, env, stack),
                      inlineExpr(expression.elseBranch, env, stack),
                      expression.type,
                      expression.span)
        is CApply -> inlineApply(expression, env, stack)
        is CTuple -> CTuple(expression.elements.map { inlineAtom(it, env, stack) }, expression.type, expression.span)
        is CSelect -> CSelect(inlineAtom(expression.receiver, env, stack), expression.name, expression.type, expression.span)
        is CIndex -> CIndex(inlineAtom(expression.receiver, env, stack), expression.index, expression.type, expression.span)
        is CUnary -> CUnary(expression.operator, inlineAtom(expression.operand, env, stack), expression.type, expression.span)
        is CBinary -> CBinary(expression.operator,
                              inlineAtom(expression.left, env, stack),
                              inlineAtom(expression.right, env, stack),
                              expression.type,
                              expression.span)
        is CMatch -> CMatch(
            inlineAtom(expression.scrutinee, env, stack),
            expression.branches.map { branch ->
                val pattern = branch.pattern
                if (pattern == null) {
                    CMatchBranch(null,
                                 branch.guard?.let { inlineExpr(it, env, stack) },
                                 inlineExpr(branch.body, env, stack),
                                 branch.span)
                } else {
                    val (renamed, bindings) = renamePattern(pattern, env)
                    val inner = env.copy(locals = env.locals + bindings)
                    CMatchBranch(renamed,
                                 branch.guard?.let { inlineExpr(it, inner, stack) },
                                 inlineExpr(branch.body, inner, stack),
                                 branch.span)
                }
            },
            expression.type,
            expression.span,
        )
        is CHandle -> CHandle(
            inlineExpr(expression.action, env, stack),
            expression.clauses.map { clause ->
                val bindings = linkedMapOf<String, String>()
                val params = clause.params.map { param ->
                    val renamed = allocateLocal(env, param)
                    bindings[param] = renamed
                    renamed
                }
                CHandlerClause(clause.operation,
                               params,
                               inlineExpr(clause.body, env.copy(locals = env.locals + bindings), stack),
                               clause.span)
            },
            expression.type,
            expression.span,
        )
        is CThrow -> CThrow(inlineAtom(expression.value, env, stack), expression.type, expression.span)
        is CCatch -> {
            val binding = allocateLocal(env, expression.binding)
            CCatch(inlineExpr(expression.action, env, stack),
                   binding,
                   inlineExpr(expression.handler, env.copy(locals = env.locals + (expression.binding to binding)), stack),
                   expression.type,
                   expression.span)
        }
        is CStateGet -> CStateGet(env.locals[expression.name] ?: expression.name, expression.type, expression.span)
        is CStateSet -> CStateSet(env.locals[expression.name] ?: expression.name,
                                  inlineAtom(expression.value, env, stack),
                                  expression.type,
                                  expression.span)
        is CStateLet -> {
            val name = allocateLocal(env, expression.name)
            CStateLet(name,
                      inlineExpr(expression.initial, env, stack),
                      inlineExpr(expression.body, env.copy(locals = env.locals + (expression.name to name)), stack),
                      expression.span)
        }
        is CLetFun -> expression.copy(
            body = inlineExpr(expression.body, env, stack),
            rest = inlineExpr(expression.rest, env, stack),
        )
        is CForce -> CForce(inlineAtom(expression.target, env, stack), expression.type, expression.span)
        is CObjectLiteral -> transformObjectLiteral(expression, env, stack)
        is CExposeLiteral -> transformExposeLiteral(expression, env, stack)
    }

    private fun inlineAtom(atom: CAtom, env: Env, stack: Set<String>): CAtom = when (atom) {
        is CVarAtom -> {
            val local = env.locals[atom.name]
            if (local != null) {
                CVarAtom(local, atom.type, atom.span)
            } else {
                val param = env.params[atom.name]
                if (param != null) {
                    param
                } else {
                    val fields = env.fields
                    if (fields != null && atom.name in fields.fields) {
                        CVarAtom(fields.tempFor(atom.name, atom.type, atom.span), atom.type, atom.span)
                    } else {
                        atom
                    }
                }
            }
        }
        is CSelfAtom -> env.receiver ?: atom
        is CLambdaAtom -> {
            val bindings = linkedMapOf<String, String>()
            val params = atom.params.map { param ->
                val name = allocateLocal(env, param.name)
                bindings[param.name] = name
                param.copy(name = name)
            }
            CLambdaAtom(params,
                        inlineExpr(atom.body, env.copy(locals = env.locals + bindings), stack),
                        atom.type,
                        atom.span)
        }
        is CStringAtom -> CStringAtom(
            atom.parts.map { part ->
                if (part is CInterpolationPart) CInterpolationPart(inlineAtom(part.atom, env, stack)) else part
            },
            atom.type,
            atom.span,
        )
        is CUnitAtom, is CIntAtom, is CDoubleAtom, is CBoolAtom, is CCharAtom, is CSuperAtom -> atom
    }

    private fun inlineApply(expression: CApply, env: Env, stack: Set<String>): CExpr {
        val callee = expression.callee
        if (callee is CVarAtom && callee.name !in env.locals && callee.name !in env.params) {
            val function = functions[callee.name]
            if (function != null && function.isInline && inlineable(function.body) &&
                function.typeParams.isEmpty() && function.rowParams.isEmpty() &&
                function.params.size == expression.arguments.size && function.params.none { it.byName }) {
                val key = "f:${function.name}"
                if (key !in stack) {
                    val prefix = freshPrefix()
                    val prepared = prepareInlineArgs(expression.arguments, prefix, env, stack)
                    val params = function.params.zip(prepared.atoms).associate { (param, atom) -> param.name to atom }
                    val body = inlineExpr(function.body, Env(params = params, prefix = prefix), stack + key)
                    return wrapBindings(prepared.bindings, body, expression.span)
                }
            }
        }
        return CApply(
            inlineAtom(expression.callee, env, stack),
            expression.arguments.map { argument ->
                when (argument) {
                    is CStrictArgument -> CStrictArgument(inlineAtom(argument.atom, env, stack))
                    is CDeferredArgument -> CDeferredArgument(inlineExpr(argument.expression, env, stack))
                }
            },
            expression.type,
            expression.span,
        )
    }

    private data class PreparedArguments(val atoms: List<CAtom>, val bindings: List<Pair<String, CExpr>>)

    private fun prepareInlineArgs(arguments: List<CArgument>,
                                  prefix: String,
                                  env: Env,
                                  stack: Set<String>): PreparedArguments {
        val atoms = arrayListOf<CAtom>()
        val bindings = arrayListOf<Pair<String, CExpr>>()
        arguments.forEachIndexed { index, argument ->
            when (argument) {
                is CStrictArgument -> atoms.add(inlineAtom(argument.atom, env, stack))
                is CDeferredArgument -> {
                    val value = inlineExpr(argument.expression, env, stack)
                    val name = "${prefix}arg$index"
                    atoms.add(CVarAtom(name, value.type, argument.expression.span))
                    bindings.add(name to value)
                }
            }
        }
        return PreparedArguments(atoms, bindings)
    }

    private fun wrapBindings(bindings: List<Pair<String, CExpr>>, body: CExpr, span: Span): CExpr {
        var result = body
        bindings.asReversed().forEach { (name, value) ->
            result = CLet(name, value, result, span)
        }
        return result
    }

    private fun inlineMethodLet(expression: CLet, env: Env, stack: Set<String>): CExpr? {
        val select = expression.value as? CSelect ?: return null
        if (TypeOps.prune(select.type) !is TFun) return null
        val call = expression.body as? CApply ?: return null
        val callee = call.callee as? CVarAtom ?: return null
        if (callee.name != expression.name) return null
        val receiver = inlineAtom(select.receiver, env, stack)
        val target = findInlineMember(receiver.type, select.name) ?: return null
        if (target.owner.typeParams.isNotEmpty() ||
            target.method.typeParams.isNotEmpty() ||
            target.method.rowParams.isNotEmpty() ||
            target.method.params.size != call.arguments.size ||
            target.method.params.any { it.byName }) {
            return null
        }
        val key = "m:${target.owner.displayName}#${target.method.name}"
        if (key in stack) return null
        val prefix = freshPrefix()
        val prepared = prepareInlineArgs(call.arguments, prefix, env, stack)
        val fieldMeta = fieldsOf(target.owner)
        val collector = FieldCollector(prefix, receiver, fieldMeta)
        val params = target.method.params.zip(prepared.atoms).associate { (param, atom) -> param.name to atom }
        var body = inlineExpr(
            target.method.body,
            Env(params = params, prefix = prefix, receiver = receiver, fields = collector),
            stack + key,
        )
        body = wrapFields(body, collector)
        return wrapBindings(prepared.bindings, body, call.span)
    }

    private fun wrapFields(body: CExpr, collector: FieldCollector): CExpr {
        var result = body
        for ((name, use) in collector.uses.entries.toList().asReversed()) {
            val select = CSelect(collector.receiver, name, use.type, use.span)
            val lazy = collector.fields[name]?.lazy == true
            result = if (lazy) CLazyLet(use.temp, select, result, use.span)
                     else CLet(use.temp, select, result, use.span)
        }
        return result
    }

    private fun findInlineMember(receiverType: Type, name: String): MemberTarget? {
        val nominal = nominalName(receiverType) ?: return null
        val classOwner = findClass(nominal)
        val objectOwner = findObject(nominal)
        if (classOwner != null && objectOwner != null) return null
        if (classOwner != null) {
            if (classOwner.typeParams.isNotEmpty()) return null
            val found = findClassMethod(classOwner, name) ?: return null
            return MemberTarget(ClassOwner(found.first), found.second)
        }
        if (objectOwner != null) {
            val method = objectOwner.methods.firstOrNull { it.name == name } ?: return null
            if (!inlineableMethod(method)) return null
            return MemberTarget(ObjectOwner(objectOwner), method)
        }
        return null
    }

    private fun findClassMethod(cls: CClass, name: String): Pair<CClass, CMethod>? {
        val direct = cls.methods.firstOrNull { it.name == name }
        if (direct != null) {
            return if (inlineableMethod(direct)) cls to direct else null
        }
        val parent = cls.parent?.let { findClass(it.name) } ?: return null
        return findClassMethod(parent, name)
    }

    private fun inlineableMethod(method: CMethod): Boolean =
        method.isInline && !method.isOpen && method.typeParams.isEmpty() && method.rowParams.isEmpty() &&
            inlineable(method.body)

    private fun inlineable(expression: CExpr): Boolean =
        inlineableBodies.getOrPut(expression) { scanInlineable(expression) }

    private fun scanInlineable(expression: CExpr): Boolean = when (expression) {
        is CLetFun, is CObjectLiteral, is CExposeLiteral, is CStateLet, is CStateGet, is CStateSet -> false
        is CAtomExpr -> scanInlineable(expression.atom)
        is CLet -> scanInlineable(expression.value) && scanInlineable(expression.body)
        is CLazyLet -> scanInlineable(expression.value) && scanInlineable(expression.body)
        is CLetPattern -> scanInlineable(expression.value) && scanInlineable(expression.body)
        is CSeq -> scanInlineable(expression.head) && scanInlineable(expression.tail)
        is CIf -> scanInlineable(expression.condition) &&
            scanInlineable(expression.thenBranch) && scanInlineable(expression.elseBranch)
        is CApply -> scanInlineable(expression.callee) && expression.arguments.all { argument ->
            when (argument) {
                is CStrictArgument -> scanInlineable(argument.atom)
                is CDeferredArgument -> scanInlineable(argument.expression)
            }
        }
        is CTuple -> expression.elements.all { scanInlineable(it) }
        is CSelect -> scanInlineable(expression.receiver)
        is CIndex -> scanInlineable(expression.receiver)
        is CUnary -> scanInlineable(expression.operand)
        is CBinary -> scanInlineable(expression.left) && scanInlineable(expression.right)
        is CMatch -> scanInlineable(expression.scrutinee) && expression.branches.all { branch ->
            (branch.guard == null || scanInlineable(branch.guard)) && scanInlineable(branch.body)
        }
        is CHandle -> scanInlineable(expression.action) && expression.clauses.all { scanInlineable(it.body) }
        is CThrow -> scanInlineable(expression.value)
        is CCatch -> scanInlineable(expression.action) && scanInlineable(expression.handler)
        is CForce -> scanInlineable(expression.target)
    }

    private fun scanInlineable(atom: CAtom): Boolean = when (atom) {
        is CLambdaAtom -> scanInlineable(atom.body)
        is CStringAtom -> atom.parts.all { it !is CInterpolationPart || scanInlineable(it.atom) }
        else -> true
    }

    private fun fieldsOf(owner: MemberOwner): Map<String, FieldMeta> = when (owner) {
        is ClassOwner -> classFields(owner.owner)
        is ObjectOwner -> objectFields(owner.owner)
    }

    private fun classFields(cls: CClass): Map<String, FieldMeta> {
        val result = linkedMapOf<String, FieldMeta>()
        var current: CClass? = cls
        while (current != null) {
            current.params.filter { it.isField }.forEach { param ->
                if (!result.containsKey(param.name)) result[param.name] = FieldMeta(param.byName)
            }
            current.fields.forEach { field ->
                if (!result.containsKey(field.name)) result[field.name] = FieldMeta(field.lazy)
            }
            current = current.parent?.let { findClass(it.name) }
        }
        return result
    }

    private fun objectFields(obj: CObject): Map<String, FieldMeta> {
        val result = linkedMapOf<String, FieldMeta>()
        obj.fields.forEach { field -> result.putIfAbsent(field.name, FieldMeta(field.lazy)) }
        var parent = obj.parent?.let { findClass(it.name) }
        while (parent != null) {
            parent.params.filter { it.isField }.forEach { param ->
                result.putIfAbsent(param.name, FieldMeta(param.byName))
            }
            parent.fields.forEach { field ->
                result.putIfAbsent(field.name, FieldMeta(field.lazy))
            }
            parent = parent.parent?.let { findClass(it.name) }
        }
        return result
    }

    private fun findClass(name: String): CClass? =
        classes[name] ?: classes.values.firstOrNull { simpleName(it.name) == simpleName(name) }

    private fun findObject(name: String): CObject? =
        objects[name] ?: objects.values.firstOrNull { simpleName(it.name) == simpleName(name) }

    private fun simpleName(name: String): String =
        name.substringAfterLast('#').substringAfterLast('.')

    private fun nominalName(type: Type): String? = when (val pruned = TypeOps.prune(type)) {
        is TConst -> pruned.name
        is TApp   -> nominalName(pruned.const)
        else      -> null
    }

    private fun transformObjectLiteral(expression: CObjectLiteral, env: Env, stack: Set<String>): CObjectLiteral {
        if (env.prefix != null) return expression
        return expression.copy(
            parent = expression.parent?.let { parent ->
                parent.copy(arguments = parent.arguments.map { inlineExpr(it, env, stack) })
            },
            fields = expression.fields.map { field ->
                field.copy(initializer = inlineExpr(field.initializer, env, stack))
            },
            methods = expression.methods.map { method ->
                transformMethod(method, stack + "m:${expression.name}#${method.name}")
            },
        )
    }

    private fun transformExposeLiteral(expression: CExposeLiteral, env: Env, stack: Set<String>): CExposeLiteral {
        if (env.prefix != null) return expression
        return expression.copy(
            members = expression.members.map { method ->
                transformMethod(method, stack + "m:${expression.name}#${method.name}")
            },
        )
    }

    private fun renamePattern(pattern: CPattern, env: Env): Pair<CPattern, Map<String, String>> {
        if (env.prefix == null) return transformPatternAtoms(pattern, env) to emptyMap()
        val names = linkedSetOf<String>()
        collectPatternNames(pattern, names)
        val bindings = linkedMapOf<String, String>()
        names.forEach { bindings[it] = allocateLocal(env, it) }
        return transformPattern(pattern, env, bindings) to bindings
    }

    private fun collectPatternNames(pattern: CPattern, names: MutableSet<String>) {
        when (pattern) {
            is CVarPattern -> names.add(pattern.name)
            is CCtorPattern -> pattern.arguments.forEach { collectPatternNames(it, names) }
            is CTuplePattern -> pattern.elements.forEach { collectPatternNames(it, names) }
            is COrPattern -> pattern.alternatives.forEach { collectPatternNames(it, names) }
            is CLiteralPattern, is CWildcardPattern -> Unit
        }
    }

    private fun transformPatternAtoms(pattern: CPattern, env: Env): CPattern = when (pattern) {
        is CLiteralPattern -> CLiteralPattern(inlineAtom(pattern.atom, env, emptySet()), pattern.span)
        is CCtorPattern -> CCtorPattern(pattern.name,
                                        pattern.arguments.map { transformPatternAtoms(it, env) },
                                        pattern.span)
        is CTuplePattern -> CTuplePattern(pattern.elements.map { transformPatternAtoms(it, env) }, pattern.span)
        is COrPattern -> COrPattern(pattern.alternatives.map { transformPatternAtoms(it, env) }, pattern.span)
        is CVarPattern, is CWildcardPattern -> pattern
    }

    private fun transformPattern(pattern: CPattern, env: Env, bindings: Map<String, String>): CPattern = when (pattern) {
        is CVarPattern -> CVarPattern(bindings[pattern.name] ?: pattern.name, pattern.span)
        is CLiteralPattern -> CLiteralPattern(inlineAtom(pattern.atom, env, emptySet()), pattern.span)
        is CCtorPattern -> CCtorPattern(pattern.name,
                                        pattern.arguments.map { transformPattern(it, env, bindings) },
                                        pattern.span)
        is CTuplePattern -> CTuplePattern(pattern.elements.map { transformPattern(it, env, bindings) }, pattern.span)
        is COrPattern -> COrPattern(pattern.alternatives.map { transformPattern(it, env, bindings) }, pattern.span)
        is CWildcardPattern -> pattern
    }

    private fun allocateLocal(env: Env, name: String): String =
        if (env.prefix == null) name else "${env.prefix}l${fresh++}"

    private fun freshPrefix(): String = "__inl${fresh++}_"
}
