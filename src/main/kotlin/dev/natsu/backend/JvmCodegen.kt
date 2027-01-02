package dev.natsu.backend

import dev.gateguardian.opkode.core.access.ClassAccess
import dev.gateguardian.opkode.core.access.FieldAccess
import dev.gateguardian.opkode.core.access.MethodAccess
import dev.gateguardian.opkode.core.descriptor.FieldRef
import dev.gateguardian.opkode.core.descriptor.InternalName
import dev.gateguardian.opkode.core.descriptor.MethodDescriptor
import dev.gateguardian.opkode.core.descriptor.MethodRef
import dev.gateguardian.opkode.core.descriptor.TypeDescriptor
import dev.gateguardian.opkode.core.dsl.ClassBuilder
import dev.gateguardian.opkode.core.dsl.ClassWriteOptions
import dev.gateguardian.opkode.core.dsl.emitClass
import dev.gateguardian.opkode.core.dsl.emitInterface
import dev.gateguardian.opkode.core.hierarchy.ClassHeader
import dev.gateguardian.opkode.core.hierarchy.ClassHierarchyResolver
import dev.gateguardian.opkode.core.hierarchy.cached
import dev.gateguardian.opkode.core.hierarchy.plus
import dev.gateguardian.opkode.core.emit.CodeEmitter
import dev.gateguardian.opkode.core.emit.Condition
import dev.natsu.backend.ir.Abi
import dev.natsu.backend.ir.Atom
import dev.natsu.backend.ir.BinaryOperatorPrim
import dev.natsu.backend.ir.BoolAtom
import dev.natsu.backend.ir.BoxAtom
import dev.natsu.backend.ir.BuiltinCall
import dev.natsu.builtin.Builtin
import dev.natsu.builtin.Builtins
import dev.natsu.backend.ir.CallTarget
import dev.natsu.backend.ir.CallTerm
import dev.natsu.backend.ir.CastAtom
import dev.natsu.backend.ir.CharAtom
import dev.natsu.backend.ir.ClassConstruction
import dev.natsu.backend.ir.ClauseTerm
import dev.natsu.backend.ir.ClosureAtom
import dev.natsu.backend.ir.ConstructorPatternTerm
import dev.natsu.backend.ir.Cont
import dev.natsu.backend.ir.ContLam
import dev.natsu.backend.ir.ContVar
import dev.natsu.backend.ir.CpsClass
import dev.natsu.backend.ir.CpsClosure
import dev.natsu.backend.ir.CpsEnum
import dev.natsu.backend.ir.CpsEnumCase
import dev.natsu.backend.ir.CpsExpose
import dev.natsu.backend.ir.CpsExposeLiteral
import dev.natsu.backend.ir.CpsFunction
import dev.natsu.backend.ir.CpsMethod
import dev.natsu.backend.ir.CpsMethodSignature
import dev.natsu.backend.ir.CpsObject
import dev.natsu.backend.ir.CpsObjectLiteral
import dev.natsu.backend.ir.CpsParam
import dev.natsu.backend.ir.CpsProgram
import dev.natsu.backend.ir.CpsTrait
import dev.natsu.backend.ir.CpsValue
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
import dev.natsu.backend.ir.LazyAtom
import dev.natsu.backend.ir.LetTerm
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
import dev.natsu.backend.ir.TupleAtom
import dev.natsu.backend.ir.TuplePatternTerm
import dev.natsu.backend.ir.UnaryOperatorPrim
import dev.natsu.backend.ir.UnboxAtom
import dev.natsu.backend.ir.UnitAtom
import dev.natsu.backend.ir.VarAtom
import dev.natsu.backend.ir.VariablePatternTerm
import dev.natsu.backend.ir.WildcardPatternTerm
import dev.natsu.syntax.BinaryOperator
import dev.natsu.syntax.Span
import dev.natsu.syntax.UnaryOperator
import dev.natsu.type.TApp
import dev.natsu.type.TConst
import dev.natsu.type.Type
import dev.natsu.type.TypeOps
import org.objectweb.asm.Label
import org.objectweb.asm.Opcodes.ACC_ABSTRACT
import org.objectweb.asm.Opcodes.ACC_PRIVATE
import org.objectweb.asm.Opcodes.ACC_PUBLIC
import org.objectweb.asm.Opcodes.ACC_STATIC
import org.objectweb.asm.Opcodes.ACC_SUPER

class JvmCodegen(private val program: CpsProgram) {
    private data class CaseInfo(val enumName: String, val tag: Int, val case: CpsEnumCase)

    private data class ModuleDecl(
        val namespace: String,
        val functions: List<CpsFunction>,
        val values: List<CpsValue>,
    )

    private val classes: Map<String, CpsClass> = program.classes.associateBy { it.name }
    private val traits: Map<String, CpsTrait> = program.traits.associateBy { it.name }
    private val enums: Map<String, CpsEnum> = program.enums.associateBy { it.name }
    private val functions: Map<String, CpsFunction> = program.functions.associateBy { it.name }
    private val valueNames: Set<String> = linkedSetOf<String>().also { names ->
        program.values.forEach { value ->
            names.add(value.name)
            names.addAll(value.bindings)
        }
    }
    private val enumCases: Map<String, CaseInfo> = linkedMapOf<String, CaseInfo>().also { cases ->
        program.enums.forEach { declaration ->
            declaration.cases.forEach { case -> cases[case.name] = CaseInfo(declaration.name, case.tag, case) }
        }
    }

    private companion object {
        const val OBJECT = "java/lang/Object"
        const val RUNTIME = "dev/natsu/backend/runtime/NatsuRuntime"
        const val STEP = "dev/natsu/backend/runtime/Step"
        const val CONT = "dev/natsu/backend/runtime/Cont"
        const val FRAME = "dev/natsu/backend/runtime/HandlerFrame"
        const val ACTION = "dev/natsu/backend/runtime/ActionBody"
        const val CLAUSE = "dev/natsu/backend/runtime/HandlerClause"
        const val THROW = "dev/natsu/backend/runtime/NatsuThrow"
        const val DONE_CONT = "dev/natsu/backend/runtime/DoneCont"
        const val NATSU_FUNCTION = "dev/natsu/backend/runtime/NatsuFunction"
        const val NATSU_CPS_FUNCTION = "dev/natsu/backend/runtime/NatsuCpsFunction"

        // Direct frames allowed before a pure self-recursive function falls back to the trampoline.
        const val DIRECT_DEPTH_LIMIT = 256
    }

    private val generated = linkedMapOf<String, ByteArray>()
    private var generatedCounter = 0
    private val methodAbis = linkedMapOf<String, Abi>()
    private val methodSignatures = linkedMapOf<String, CpsMethodSignature>()
    private val erasedMethods = linkedSetOf<String>()
    private val registeredLiterals = linkedSetOf<String>()
    private val programObjects: Map<String, CpsObject> = program.objects.associateBy { it.name }

    fun compile(): Map<String, ByteArray> {
        program.classes.forEach { declaration ->
            declaration.methods.forEach { methodAbis[methodKey(declaration.name, it.name)] = it.abi }
            declaration.abstractMethods.forEach { methodAbis[methodKey(declaration.name, it.name)] = it.abi }
        }
        program.traits.forEach { declaration ->
            declaration.methods.forEach { methodAbis[methodKey(declaration.name, it.name)] = it.abi }
            declaration.abstractMethods.forEach { methodAbis[methodKey(declaration.name, it.name)] = it.abi }
        }
        program.enums.forEach { declaration ->
            declaration.methods.forEach { methodAbis[methodKey(declaration.name, it.name)] = it.abi }
        }
        program.objects.forEach { declaration ->
            declaration.methods.forEach { methodAbis[methodKey(objectOwner(declaration.name), it.name)] = it.abi }
        }
        collectMethodSignatures()

        generated.clear()
        program.classes.forEach { declaration -> generated[internal(declaration.name)] = classBytes(declaration) }
        program.traits.forEach { declaration -> generated[internal(declaration.name)] = traitBytes(declaration) }
        program.enums.forEach { declaration -> generated[internal(declaration.name)] = enumBytes(declaration) }
        program.objects.forEach { declaration -> generated[objectInternal(declaration.name)] = objectBytes(declaration) }
        program.exposes.forEach { declaration -> generated[internal(declaration.name)] = exposeBytes(declaration) }
        moduleDeclarations().forEach { declaration ->
            generated[JvmNames.module(declaration.namespace)] = moduleBytes(declaration)
        }
        return generated.toMap()
    }

    private fun collectMethodSignatures() {
        methodSignatures.clear()
        erasedMethods.clear()
        registeredLiterals.clear()
        val traitMethodNames = program.traits.flatMap { declaration ->
            declaration.methods.map { it.name } + declaration.abstractMethods.map { it.name }
        }.toSet()
        fun erase(owner: String, name: String) {
            erasedMethods.add(methodKey(owner, name))
        }
        program.classes.forEach { declaration ->
            declaration.methods.forEach {
                methodSignatures[methodKey(declaration.name, it.name)] = signatureOf(it)
                if (it.name in traitMethodNames) erase(declaration.name, it.name)
            }
            declaration.abstractMethods.forEach {
                methodSignatures[methodKey(declaration.name, it.name)] = it
                if (it.name in traitMethodNames) erase(declaration.name, it.name)
            }
            declaration.parent?.arguments?.forEach { walkTerm(it) }
            declaration.fields.forEach { walkTerm(it.initializer) }
            declaration.methods.forEach { walkTerm(it.body) }
        }
        program.traits.forEach { declaration ->
            declaration.methods.forEach {
                methodSignatures[methodKey(declaration.name, it.name)] = signatureOf(it)
                erase(declaration.name, it.name)
            }
            declaration.abstractMethods.forEach {
                methodSignatures[methodKey(declaration.name, it.name)] = it
                erase(declaration.name, it.name)
            }
            declaration.methods.forEach { walkTerm(it.body) }
        }
        program.enums.forEach { declaration ->
            declaration.methods.forEach {
                methodSignatures[methodKey(declaration.name, it.name)] = signatureOf(it)
                if (it.name in traitMethodNames) erase(declaration.name, it.name)
            }
            declaration.methods.forEach { walkTerm(it.body) }
        }
        program.objects.forEach { declaration ->
            declaration.methods.forEach {
                methodSignatures[methodKey(objectOwner(declaration.name), it.name)] = signatureOf(it)
                if (it.name in traitMethodNames) erase(objectOwner(declaration.name), it.name)
            }
            declaration.parent?.arguments?.forEach { walkTerm(it) }
            declaration.fields.forEach { walkTerm(it.initializer) }
            declaration.methods.forEach { walkTerm(it.body) }
        }
        program.exposes.forEach { declaration ->
            declaration.members.forEach {
                methodSignatures[methodKey(declaration.name, it.name)] = signatureOf(it)
                erase(declaration.name, it.name)
            }
            declaration.members.forEach { walkTerm(it.body) }
        }
        program.functions.forEach { walkTerm(it.body) }
        program.values.forEach { walkTerm(it.initializer) }
    }

    private fun signatureOf(method: CpsMethod): CpsMethodSignature =
        CpsMethodSignature(method.name, method.abi, method.params, method.resultType, method.span)

    private fun walkTerm(term: Term) {
        when (term) {
            is ReturnTerm -> walkAtom(term.atom)
            is LetTerm -> { walkAtom(term.atom); walkTerm(term.body) }
            is IfTerm -> { walkAtom(term.condition); walkTerm(term.thenTerm); walkTerm(term.elseTerm) }
            is MatchTerm -> {
                walkAtom(term.scrutinee)
                term.branches.forEach { branch ->
                    branch.guard?.let { walkTerm(it) }
                    walkTerm(branch.body)
                }
            }
            is CallTerm -> { walkTarget(term.target); term.arguments.forEach { walkAtom(it) }; walkCont(term.continuation) }
            is PerformTerm -> { term.arguments.forEach { walkAtom(it) }; walkCont(term.continuation) }
            is ResumeTerm -> { walkAtom(term.argument); walkCont(term.continuation) }
            is HandleTerm -> {
                walkTerm(term.action)
                term.clauses.forEach { walkTerm(it.body) }
                walkTerm(term.body)
            }
            is ThrowTerm -> walkAtom(term.value)
            is StateLetTerm -> { walkTerm(term.initial); walkTerm(term.body) }
            is StateSetTerm -> { walkAtom(term.value); walkTerm(term.continuation) }
        }
    }

    private fun walkCont(continuation: Cont) {
        if (continuation is ContLam) walkTerm(continuation.body)
    }

    private fun walkTarget(target: CallTarget) {
        when (target) {
            is MethodCall -> walkAtom(target.receiver)
            is FunctionCall -> walkAtom(target.callee)
            is ExposeLiteralCall -> registerExposeLiteral(target.literal)
            else -> Unit
        }
    }

    private fun walkAtom(atom: Atom) {
        when (atom) {
            is PrimAtom -> atom.arguments.forEach { walkAtom(it) }
            is TupleAtom -> atom.elements.forEach { walkAtom(it) }
            is EnumAtom -> atom.arguments.forEach { walkAtom(it) }
            is FieldAtom -> walkAtom(atom.receiver)
            is IndexAtom -> walkAtom(atom.receiver)
            is ForceAtom -> walkAtom(atom.value)
            is BoxAtom -> walkAtom(atom.value)
            is UnboxAtom -> walkAtom(atom.value)
            is CastAtom -> walkAtom(atom.value)
            is StringAtom -> atom.parts.forEach { part -> if (part is InterpolationPart) walkAtom(part.atom) }
            is ClosureAtom -> walkTerm(atom.closure.body)
            is LazyAtom -> walkTerm(atom.closure.body)
            is ObjectLiteralAtom -> registerObjectLiteral(atom.literal)
            is ExposeLiteralAtom -> registerExposeLiteral(atom.literal)
            else -> Unit
        }
    }

    private fun registerObjectLiteral(literal: CpsObjectLiteral) {
        if (!registeredLiterals.add(literal.owner)) return
        literal.methods.forEach {
            methodSignatures[methodKey(literal.owner, it.name)] = signatureOf(it)
            methodAbis[methodKey(literal.owner, it.name)] = it.abi
        }
        literal.captures.forEach { walkAtom(it) }
        literal.parentArguments.forEach { walkAtom(it) }
        literal.fields.forEach { walkTerm(it.initializer) }
        literal.methods.forEach { walkTerm(it.body) }
    }

    private fun registerExposeLiteral(literal: CpsExposeLiteral) {
        if (!registeredLiterals.add(literal.owner)) return
        literal.members.forEach {
            methodSignatures[methodKey(literal.owner, it.name)] = signatureOf(it)
            methodAbis[methodKey(literal.owner, it.name)] = it.abi
            erasedMethods.add(methodKey(literal.owner, it.name))
        }
        literal.captures.forEach { walkAtom(it) }
        literal.members.forEach { walkTerm(it.body) }
    }

    private fun resolvedMethodKey(owner: String, name: String): String? {
        val key = methodKey(owner, name)
        if (methodSignatures.containsKey(key)) return key
        var current = classes[owner]?.parent?.name ?: objectDeclaration(owner)?.parent?.name
        while (current != null) {
            val parentKey = methodKey(current, name)
            if (methodSignatures.containsKey(parentKey)) return parentKey
            current = classes[current]?.parent?.name
        }
        traitWithMethod(owner, name)?.let { trait ->
            val traitKey = methodKey(trait, name)
            if (methodSignatures.containsKey(traitKey)) return traitKey
        }
        return null
    }

    private fun isErased(owner: String, name: String): Boolean {
        val key = resolvedMethodKey(owner, name) ?: return false
        return key in erasedMethods
    }

    private fun callDescriptor(
        owner: String,
        name: String,
        signature: CpsMethodSignature?,
        arity: Int,
    ): MethodDescriptor {
        if (signature == null) return methodDescriptor(arity)
        return if (isErased(owner, name)) {
            methodDescriptor(signature.params.size)
        } else {
            directDescriptor(signature.params, signature.resultType)
        }
    }

    private fun methodDescriptorFor(owner: String, method: CpsMethod): MethodDescriptor {
        if (method.abi == Abi.CPS) return cpsMethodDescriptor(method.params.size)
        val key = methodKey(owner, method.name)
        return if (key in erasedMethods) {
            methodDescriptor(method.params.size)
        } else {
            directDescriptor(method.params, method.resultType)
        }
    }

    // Primitive kind of a direct call result, or null when the call is emitted with an erased/boxed descriptor.
    private fun callResultKind(target: CallTarget): PrimitiveKind? = when (target) {
        is StaticCall -> functions[target.name]?.resultType?.let(::primitiveKind)
        is MethodCall -> {
            val owner = target.traitOwner ?: target.owner
            if (isErased(owner, target.name)) null else methodSignature(owner, target.name)?.resultType?.let(::primitiveKind)
        }
        is SuperCall -> {
            val owner = target.traitOwner ?: target.enclosing
            if (isErased(owner, target.name)) null else methodSignature(owner, target.name)?.resultType?.let(::primitiveKind)
        }
        else -> null
    }

    private fun methodSignature(owner: String, name: String): CpsMethodSignature? {
        methodSignatures[methodKey(owner, name)]?.let { return it }
        var current = classes[owner]?.parent?.name ?: objectDeclaration(owner)?.parent?.name
        while (current != null) {
            methodSignatures[methodKey(current, name)]?.let { return it }
            current = classes[current]?.parent?.name
        }
        traitWithMethod(owner, name)?.let { trait ->
            methodSignatures[methodKey(trait, name)]?.let { return it }
        }
        return null
    }

    private fun objectDeclaration(owner: String): CpsObject? {
        val base = if (owner.endsWith("\$Object")) owner.removeSuffix("\$Object") else return null
        return programObjects[base]
    }

    private fun methodKey(owner: String, name: String): String = "$owner#$name"

    private fun methodAbi(owner: String, name: String): Abi {
        var current: String? = owner
        while (current != null) {
            methodAbis[methodKey(current, name)]?.let { return it }
            current = classes[current]?.parent?.name
        }
        traitWithMethod(owner, name)?.let { trait ->
            methodAbis[methodKey(trait, name)]?.let { return it }
        }
        enums[owner]?.methods?.firstOrNull { it.name == name }?.let { return it.abi }
        return Abi.DIRECT
    }

    private fun traitWithMethod(owner: String, name: String): String? {
        val starts = when {
            owner in traits -> listOf(owner)
            owner.endsWith("\$Object") -> objectDeclaration(owner)?.traits.orEmpty()
            else -> classes[owner]?.traits ?: enums[owner]?.traits ?: emptyList()
        }
        val visited = hashSetOf<String>()
        fun search(traitName: String): String? {
            if (!visited.add(traitName)) return null
            val trait = traits[traitName] ?: return null
            if (trait.methods.any { it.name == name } || trait.abstractMethods.any { it.name == name }) return traitName
            trait.parents.forEach { parent -> search(parent)?.let { return it } }
            return null
        }
        starts.forEach { search(it)?.let { return it } }
        return null
    }

    private fun moduleDeclarations(): List<ModuleDecl> {
        val declarations = linkedMapOf<String, ModuleDecl>()
        fun add(namespace: String) {
            declarations.getOrPut(namespace) {
                ModuleDecl(
                    namespace,
                    program.functions.filter { JvmNames.split(it.name).first == namespace },
                    program.values.filter { JvmNames.split(it.name).first == namespace },
                )
            }
        }
        program.functions.forEach { add(JvmNames.split(it.name).first) }
        program.values.forEach { add(JvmNames.split(it.name).first) }
        return declarations.values.toList()
    }

    private fun internal(qualified: String): String = JvmNames.type(qualified)

    private fun local(qualified: String): String = JvmNames.methodName(JvmNames.split(qualified).second)

    private fun namespace(qualified: String): String = JvmNames.split(qualified).first

    private val classHeaders = LinkedHashMap<InternalName, ClassHeader>()

    private val classHierarchy: ClassHierarchyResolver =
        ClassHierarchyResolver { name -> classHeaders[name] } + ClassHierarchyResolver.ofClassLoader().cached()

    private val writeOptions = ClassWriteOptions {
        computeFrames()
        resolver = classHierarchy
    }

    private fun classFile(
        name: InternalName,
        access: ClassAccess,
        superName: InternalName? = InternalName.Object,
        interfaces: List<InternalName> = emptyList(),
        block: ClassBuilder.() -> Unit,
    ): ByteArray {
        classHeaders[name] = ClassHeader(name, access, superName, interfaces)
        return emitClass(name, access, superName = superName, interfaces = interfaces, options = writeOptions, block = block)
    }

    private fun interfaceFile(
        name: InternalName,
        access: ClassAccess,
        interfaces: List<InternalName> = emptyList(),
        block: ClassBuilder.() -> Unit,
    ): ByteArray {
        val effective = access + ClassAccess.Interface + ClassAccess.Abstract - ClassAccess.Super
        classHeaders[name] = ClassHeader(name, effective, InternalName.Object, interfaces)
        return emitInterface(name, access, interfaces = interfaces, options = writeOptions, block = block)
    }

    private fun classBytes(declaration: CpsClass): ByteArray {
        val internal = internal(declaration.name)
        val superName = declaration.parent?.let { internal(it.name) } ?: OBJECT
        val flags = ACC_PUBLIC or ACC_SUPER or (if (declaration.abstractMethods.isNotEmpty()) ACC_ABSTRACT else 0)
        return classFile(
            InternalName(internal),
            ClassAccess(flags),
            superName = InternalName(superName),
            interfaces = declaration.traits.map { InternalName(internal(it)) },
        ) {
            declaration.fields.forEach { field ->
                this.field(field.name, TypeDescriptor.Object, FieldAccess.Public)
            }
            declaration.constructorFields.forEach { field ->
                this.field(field.name, TypeDescriptor.Object, FieldAccess.Public)
            }
            emitConstructor(this, declaration)
            declaration.methods.forEach { method ->
                val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = 1)
                instanceMethod(this, method, context)
            }
            declaration.abstractMethods.forEach { signature -> abstractMethod(this, declaration.name, signature) }
            if (declaration.methods.none { it.name == "toString" }) classToString(this, declaration.name)
        }
    }

    private fun classToString(clazz: ClassBuilder, name: String) {
        clazz.method("toString", MethodDescriptor.of(TypeDescriptor.String), MethodAccess.Public) {
            push("<" + JvmNames.split(name).second + ">")
            returnValue(TypeDescriptor.String)
        }
    }

    private fun abstractMethod(clazz: ClassBuilder, owner: String, signature: CpsMethodSignature) {
        val descriptor = if (signature.abi == Abi.CPS) {
            cpsMethodDescriptor(signature.params.size)
        } else if (methodKey(owner, signature.name) in erasedMethods) {
            methodDescriptor(signature.params.size)
        } else {
            directDescriptor(signature.params, signature.resultType)
        }
        clazz.abstractMethod(JvmNames.methodName(signature.name), descriptor)
    }

    private fun emitConstructor(clazz: ClassBuilder, declaration: CpsClass) {
        val parameters = declaration.params.size
        clazz.method("<init>", constructorDescriptor(parameters), MethodAccess(ACC_PUBLIC)) {
            val visitor = this
            visitor.load(0, TypeDescriptor.Object)
            val parent = declaration.parent
            if (parent != null) {
                val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = parameters + 1)
                context.bindParameters(declaration.params)
                parent.arguments.forEach { emitTerm(visitor, it, context, valueMode = true) }
                visitor.invokeSpecial(InternalName(internal(parent.name)), "<init>", constructorDescriptor(parent.arguments.size))
            } else {
                visitor.invokeSpecial(InternalName(OBJECT), "<init>", MethodDescriptor.VoidNoArgs)
            }
            val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = parameters + 1)
            context.bindParameters(declaration.params)
            declaration.params.forEachIndexed { index, parameter ->
                if (declaration.constructorFields.any { it.name == parameter.name }) {
                    visitor.load(0, TypeDescriptor.Object)
                    visitor.load(index + 1, TypeDescriptor.Object)
                    visitor.putField(InternalName(internal(declaration.name)), parameter.name, Types.Object)
                }
            }
            declaration.fields.forEach { field ->
                visitor.load(0, TypeDescriptor.Object)
                emitTerm(visitor, field.initializer, context, valueMode = true)
                visitor.putField(InternalName(internal(declaration.name)), field.name, Types.Object)
            }
            visitor.returnVoid()
        }
    }

    private fun traitBytes(declaration: CpsTrait): ByteArray {
        return interfaceFile(
            InternalName(internal(declaration.name)),
            ClassAccess(ACC_PUBLIC),
            interfaces = declaration.parents.map { InternalName(internal(it)) },
        ) {
            declaration.methods.forEach { method ->
                val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = method.params.size + 1)
                context.bindParameters(method.params)
                instanceMethod(this, method, context)
            }
            declaration.abstractMethods.forEach { signature -> abstractMethod(this, declaration.name, signature) }
        }
    }

    private fun enumBytes(declaration: CpsEnum): ByteArray {
        val internal = internal(declaration.name)
        return classFile(
            InternalName(internal),
            ClassAccess(ACC_PUBLIC or ACC_SUPER),
            interfaces = declaration.traits.map { InternalName(internal(it)) },
        ) {
            field("tag", TypeDescriptor.Int, FieldAccess.Public)
            field("fields", TypeDescriptor.Object.arrayOf(), FieldAccess.Public)

            this.method("<init>", MethodDescriptor.void(Types.Int, Types.Objects), MethodAccess(ACC_PRIVATE)) {
                val constructor = this
                constructor.load(0, TypeDescriptor.Object)
                constructor.invokeSpecial(InternalName(OBJECT), "<init>", MethodDescriptor.VoidNoArgs)
                constructor.load(0, TypeDescriptor.Object)
                constructor.load(1, TypeDescriptor.Boolean)
                constructor.putField(InternalName(internal), "tag", Types.Int)
                constructor.load(0, TypeDescriptor.Object)
                constructor.load(2, TypeDescriptor.Object)
                constructor.putField(InternalName(internal), "fields", Types.Objects)
                constructor.returnVoid()
            }

            declaration.cases.forEach { case ->
                this.method(local(case.name), methodDescriptor(case.fields.size), MethodAccess(ACC_PUBLIC or ACC_STATIC)) {
                    val visitor = this
                    visitor.newObject(InternalName(internal))
                    visitor.dup()
                    pushInt(visitor, case.tag)
                    pushInt(visitor, case.fields.size)
                    visitor.newArray(TypeDescriptor.Object)
                    case.fields.forEachIndexed { index, _ ->
                        visitor.dup()
                        pushInt(visitor, index)
                        visitor.load(index, TypeDescriptor.Object)
                        visitor.arrayStore(TypeDescriptor.Object)
                    }
                    visitor.invokeSpecial(InternalName(internal), "<init>", MethodDescriptor.void(Types.Int, Types.Objects))
                    visitor.returnValue(TypeDescriptor.Object)
                }
            }
            declaration.methods.forEach { method ->
                val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = method.params.size + 1)
                context.bindParameters(method.params)
                instanceMethod(this, method, context)
            }
            enumToString(this, internal, declaration)
            enumEquals(this, internal, declaration)
        }
    }

    private fun enumEquals(clazz: ClassBuilder, internal: String, declaration: CpsEnum) {
        if (declaration.methods.any { it.name == "equals" }) return
        val owner = InternalName(internal)
        clazz.method("equals", MethodDescriptor.of(TypeDescriptor.Boolean, TypeDescriptor.Object), MethodAccess.Public) {
            val same = newLabel()
            val fail = newLabel()
            loadThis()
            loadParameter(0)
            jumpIf(Condition.RefSame, same)
            loadParameter(0)
            instanceOf(owner)
            jumpIf(Condition.EqZero, fail)
            loadParameter(0)
            checkCast(owner)
            val other = newLocal(owner.toTypeDescriptor())
            store(other)
            loadThis()
            getField(owner, "tag", TypeDescriptor.Int)
            load(other)
            getField(owner, "tag", TypeDescriptor.Int)
            jumpIf(Condition.IntNe, fail)
            loadThis()
            getField(owner, "fields", TypeDescriptor.Object.arrayOf())
            load(other)
            getField(owner, "fields", TypeDescriptor.Object.arrayOf())
            invokeStatic(
                InternalName(RUNTIME),
                "valuesEqual",
                MethodDescriptor.of(TypeDescriptor.Boolean, TypeDescriptor.Object, TypeDescriptor.Object),
            )
            returnValue(TypeDescriptor.Boolean)
            markLabel(same)
            push(1)
            returnValue(TypeDescriptor.Boolean)
            markLabel(fail)
            push(0)
            returnValue(TypeDescriptor.Boolean)
        }
    }

    private fun enumToString(clazz: ClassBuilder, internal: String, declaration: CpsEnum) {
        if (declaration.methods.any { it.name == "toString" }) return
        val owner = InternalName(internal)
        val builder = InternalName("java/lang/StringBuilder")
        val builderType = builder.toTypeDescriptor()
        val appendString = MethodDescriptor.of(builderType, TypeDescriptor.String)
        clazz.method("toString", MethodDescriptor.of(TypeDescriptor.String), MethodAccess.Public) {
            declaration.cases.forEach { case ->
                val next = newLabel()
                loadThis()
                getField(owner, "tag", TypeDescriptor.Int)
                push(case.tag)
                jumpIf(Condition.IntNe, next)
                if (case.fields.isEmpty()) {
                    push(local(case.name))
                    returnValue(TypeDescriptor.String)
                } else {
                    newObject(builder)
                    dup()
                    invokeSpecial(builder, "<init>", MethodDescriptor.VoidNoArgs)
                    push(local(case.name))
                    invokeVirtual(builder, "append", appendString)
                    push("(")
                    invokeVirtual(builder, "append", appendString)
                    case.fields.forEachIndexed { index, _ ->
                        if (index > 0) {
                            push(", ")
                            invokeVirtual(builder, "append", appendString)
                        }
                        loadThis()
                        getField(owner, "fields", TypeDescriptor.Object.arrayOf())
                        push(index)
                        arrayLoad(TypeDescriptor.Object)
                        invokeStatic(
                            InternalName(RUNTIME),
                            "render",
                            MethodDescriptor.of(TypeDescriptor.String, TypeDescriptor.Object),
                        )
                        invokeVirtual(builder, "append", appendString)
                    }
                    push(")")
                    invokeVirtual(builder, "append", appendString)
                    invokeVirtual(builder, "toString", MethodDescriptor.of(TypeDescriptor.String))
                    returnValue(TypeDescriptor.String)
                }
                markLabel(next)
            }
            push("?")
            returnValue(TypeDescriptor.String)
        }
    }

    private fun startTailrec(
        visitor: CodeEmitter,
        context: Context,
        name: String,
        params: List<CpsParam>,
    ) {
        val start = Label()
        context.tailrecStart = start
        context.tailrecName = name
        context.tailrecParams = params.map { it.name }
        visitor.markLabel(start)
    }

    private fun isSelfTailCall(term: CallTerm, context: Context): Boolean {
        val name = context.tailrecName ?: return false
        val target = term.target
        val selfCall = when (target) {
            is StaticCall -> target.name == name || local(target.name) == name
            is MethodCall -> target.receiver is SelfAtom && target.name == name
            is FunctionCall -> target.callee is VarAtom && target.callee.name == name
            else -> false
        }
        if (!selfCall) return false
        val continuation = term.continuation as? ContLam ?: return false
        val body = continuation.body as? ReturnTerm ?: return false
        val atom = body.atom as? VarAtom ?: return false
        return atom.name == continuation.param
    }

    private fun emitTailCall(visitor: CodeEmitter, term: CallTerm, context: Context) {
        val start = context.tailrecStart ?: return
        val temporaries = term.arguments.map { context.temporary() }
        term.arguments.forEachIndexed { index, argument ->
            emitBoxed(visitor, argument, context)
            visitor.store(temporaries[index], TypeDescriptor.Object)
        }
        context.tailrecParams.forEachIndexed { index, parameter ->
            visitor.load(temporaries[index], TypeDescriptor.Object)
            visitor.store(context.slot(parameter), TypeDescriptor.Object)
        }
        context.tailrecParams.forEach { parameter ->
            val kind = context.primitiveKinds[parameter] ?: return@forEach
            visitor.load(context.slot(parameter), TypeDescriptor.Object)
            emitUnbox(visitor, kind)
            emitPrimitiveStore(visitor, kind, context.primitiveSlots.getValue(parameter))
        }
        visitor.goto(start)
    }

    private fun instanceMethod(clazz: ClassBuilder, method: CpsMethod, context: Context) {
        if (method.abi == Abi.CPS) {
            cpsInstanceMethod(clazz, method, context.className ?: throw JvmBackendException("Missing owner for '${method.name}'"))
            return
        }
        clazz.method(JvmNames.methodName(method.name), methodDescriptorFor(context.className ?: method.name, method), MethodAccess(ACC_PUBLIC)) {
            val visitor = this
            val erased = method.abi == Abi.DIRECT && methodKey(context.className ?: method.name, method.name) in erasedMethods
            if (erased) {
                context.bindParameters(method.params)
            } else {
                context.resultKind = primitiveKind(method.resultType)
                bindDirectParameters(visitor, method.params, context)
            }
            preparePrimitiveLocals(visitor, method.body, context)
            if (method.tailrec) startTailrec(visitor, context, method.name, method.params)
            emitTerm(visitor, method.body, context, valueMode = false)
        }
    }

    private fun cpsInstanceMethod(clazz: ClassBuilder, method: CpsMethod, owner: String) {
        clazz.method(JvmNames.methodName(method.name), cpsMethodDescriptor(method.params.size), MethodAccess(ACC_PUBLIC)) {
            val visitor = this
            val context = cpsContext(owner, method.params, instance = true)
            if (context.selfSlot >= 0) {
                visitor.load(0, TypeDescriptor.Object)
                visitor.store(context.selfSlot, TypeDescriptor.Object)
            }
            if (method.tailrec) startTailrec(visitor, context, method.name, method.params)
            emitCpsTerm(visitor, method.body, context)
        }
    }

    private fun objectLiteralClass(literal: CpsObjectLiteral) {
        val internal = internal(literal.owner)
        if (generated.containsKey(internal)) return
        val superName = literal.parent?.let { internal(it) } ?: OBJECT
        literal.parent?.let { localParents[literal.owner] = it }
        generated[internal] = classFile(
            InternalName(internal),
            ClassAccess(ACC_PUBLIC or ACC_SUPER),
            superName = InternalName(superName),
        ) {
            literal.captures.indices.forEach { index ->
                field("c$index", TypeDescriptor.Object, FieldAccess.Public)
            }
            literal.fields.forEach { field ->
                this.field(field.name, TypeDescriptor.Object, FieldAccess.Public)
            }
            val descriptor = MethodDescriptor.void(listOf(Types.Objects) + List(literal.parentArguments.size) { Types.Object })
            this.method("<init>", descriptor, MethodAccess(ACC_PUBLIC)) {
                val constructor = this
                constructor.load(0, TypeDescriptor.Object)
                literal.parentArguments.indices.forEach { index -> constructor.load(index + 2, TypeDescriptor.Object) }
                if (literal.parent != null) {
                    constructor.invokeSpecial(InternalName(internal(literal.parent)), "<init>", constructorDescriptor(literal.parentArguments.size))
                } else {
                    constructor.invokeSpecial(InternalName(OBJECT), "<init>", MethodDescriptor.VoidNoArgs)
                }
                literal.captures.indices.forEach { index ->
                    constructor.load(0, TypeDescriptor.Object)
                    constructor.load(1, TypeDescriptor.Object)
                    pushInt(constructor, index)
                    constructor.arrayLoad(TypeDescriptor.Object)
                    constructor.putField(InternalName(internal), "c$index", Types.Object)
                }
                val context = Context(literal.owner, instance = true, slots = mutableMapOf(), nextSlot = 1)
                literal.fields.forEach { field ->
                    constructor.load(0, TypeDescriptor.Object)
                    emitTerm(constructor, field.initializer, context, valueMode = true)
                    constructor.putField(InternalName(internal), field.name, Types.Object)
                }
                constructor.returnVoid()
            }
            literal.methods.forEach { method ->
                methodAbis[methodKey(literal.owner, method.name)] = method.abi
                val methodContext = Context(literal.owner, instance = true, slots = mutableMapOf(), nextSlot = 1)
                instanceMethod(this, method, methodContext)
            }
            literal.parent?.let { localParents[literal.owner] = it }
        }
            }

    private fun exposeLiteralClass(literal: CpsExposeLiteral) {
        val internal = internal(literal.owner)
        if (generated.containsKey(internal)) return
        generated[internal] = classFile(
            InternalName(internal),
            ClassAccess(ACC_PUBLIC or ACC_SUPER),
            interfaces = listOf(InternalName(internal(literal.target))),
        ) {
            literal.captures.indices.forEach { index ->
                field("c$index", TypeDescriptor.Object, FieldAccess.Public)
            }
            literal.params.forEach { parameter ->
                field(parameter.name, TypeDescriptor.Object, FieldAccess.Public)
            }
            this.method("<init>", MethodDescriptor.void(listOf(Types.Objects) + List(literal.params.size) { Types.Object }), MethodAccess(ACC_PUBLIC)) {
                val constructor = this
                constructor.load(0, TypeDescriptor.Object)
                constructor.invokeSpecial(InternalName(OBJECT), "<init>", MethodDescriptor.VoidNoArgs)
                literal.captures.indices.forEach { index ->
                    constructor.load(0, TypeDescriptor.Object)
                    constructor.load(1, TypeDescriptor.Object)
                    pushInt(constructor, index)
                    constructor.arrayLoad(TypeDescriptor.Object)
                    constructor.putField(InternalName(internal), "c$index", Types.Object)
                }
                literal.params.indices.forEach { index ->
                    constructor.load(0, TypeDescriptor.Object)
                    constructor.load(index + 2, TypeDescriptor.Object)
                    constructor.putField(InternalName(internal), literal.params[index].name, Types.Object)
                }
                constructor.returnVoid()
            }
            literal.members.forEach { member ->
                methodAbis[methodKey(literal.owner, member.name)] = member.abi
                val context = Context(literal.owner, instance = true, slots = mutableMapOf(), nextSlot = 1)
                instanceMethod(this, member, context)
            }
        }
            }

    private fun exposeBytes(declaration: CpsExpose): ByteArray {
        val internal = internal(declaration.name)
        return classFile(
            InternalName(internal),
            ClassAccess(ACC_PUBLIC or ACC_SUPER),
            interfaces = listOf(InternalName(internal(declaration.target))),
        ) {
            declaration.params.forEach { parameter ->
                field(parameter.name, TypeDescriptor.Object, FieldAccess.Public)
            }
            this.method("<init>", constructorDescriptor(declaration.params.size), MethodAccess(ACC_PUBLIC)) {
                val constructor = this
                constructor.load(0, TypeDescriptor.Object)
                constructor.invokeSpecial(InternalName(OBJECT), "<init>", MethodDescriptor.VoidNoArgs)
                declaration.params.forEachIndexed { index, parameter ->
                    constructor.load(0, TypeDescriptor.Object)
                    constructor.load(index + 1, TypeDescriptor.Object)
                    constructor.putField(InternalName(internal), parameter.name, Types.Object)
                }
                constructor.returnVoid()
            }
            declaration.members.forEach { member ->
                val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = 1)
                instanceMethod(this, member, context)
            }
            val factory = declaration.params.isNotEmpty() || declaration.hasParameterList
            if (factory) {
                this.method("create", methodDescriptor(declaration.params.size), MethodAccess(ACC_PUBLIC or ACC_STATIC)) {
                    val create = this
                    create.newObject(InternalName(internal))
                    create.dup()
                    declaration.params.indices.forEach { index -> create.load(index, TypeDescriptor.Object) }
                    create.invokeSpecial(InternalName(internal), "<init>", constructorDescriptor(declaration.params.size))
                    create.returnValue(TypeDescriptor.Object)
                }
            } else {
                field("INSTANCE", InternalName(internal).toTypeDescriptor(), FieldAccess.Public + FieldAccess.Static + FieldAccess.Final)
                this.method("<clinit>", MethodDescriptor.VoidNoArgs, MethodAccess(ACC_STATIC)) {
                    val clinit = this
                    clinit.newObject(InternalName(internal))
                    clinit.dup()
                    clinit.invokeSpecial(InternalName(internal), "<init>", MethodDescriptor.VoidNoArgs)
                    clinit.putStatic(InternalName(internal), "INSTANCE", InternalName(internal).toTypeDescriptor())
                    clinit.returnVoid()
                }
            }
        }
    }

    private fun objectOwner(name: String): String = "$name\$Object"

    private fun objectInternal(name: String): String = internal(objectOwner(name))

    private fun objectBytes(declaration: CpsObject): ByteArray {
        val internal = objectInternal(declaration.name)
        val superName = declaration.parent?.let { internal(it.name) } ?: OBJECT
        return classFile(
            InternalName(internal),
            ClassAccess(ACC_PUBLIC or ACC_SUPER),
            superName = InternalName(superName),
            interfaces = declaration.traits.map { InternalName(internal(it)) },
        ) {
            field(
                "INSTANCE",
                InternalName(internal).toTypeDescriptor(),
                FieldAccess.Public + FieldAccess.Static + FieldAccess.Final,
            )
            declaration.fields.forEach { field ->
                this.field(field.name, TypeDescriptor.Object, FieldAccess.Public)
            }
            this.method("<init>", MethodDescriptor.VoidNoArgs, MethodAccess(ACC_PRIVATE)) {
                val constructor = this
                constructor.load(0, TypeDescriptor.Object)
                val context = Context(objectOwner(declaration.name), instance = true, slots = mutableMapOf(), nextSlot = 1)
                val parent = declaration.parent
                if (parent != null) {
                    parent.arguments.forEach { argument ->
                        emitTerm(constructor, argument, Context(objectOwner(declaration.name), instance = true, slots = mutableMapOf(), nextSlot = 1), valueMode = true)
                    }
                    constructor.invokeSpecial(InternalName(internal(parent.name)), "<init>", constructorDescriptor(parent.arguments.size))
                } else {
                    constructor.invokeSpecial(InternalName(OBJECT), "<init>", MethodDescriptor.VoidNoArgs)
                }
                declaration.fields.forEach { field ->
                    constructor.load(0, TypeDescriptor.Object)
                    emitTerm(constructor, field.initializer, context, valueMode = true)
                    constructor.putField(InternalName(internal), field.name, Types.Object)
                }
                constructor.returnVoid()
            }
            declaration.methods.forEach { method ->
                val methodContext = Context(objectOwner(declaration.name), instance = true, slots = mutableMapOf(), nextSlot = 1)
                instanceMethod(this, method, methodContext)
            }
            this.method("<clinit>", MethodDescriptor.VoidNoArgs, MethodAccess(ACC_STATIC)) {
                val clinit = this
                clinit.newObject(InternalName(internal))
                clinit.dup()
                clinit.invokeSpecial(InternalName(internal), "<init>", MethodDescriptor.VoidNoArgs)
                clinit.putStatic(InternalName(internal), "INSTANCE", InternalName(internal).toTypeDescriptor())
                clinit.returnVoid()
            }
        }
    }

    private val directTwinCache = HashMap<String, Boolean>()

    private fun hasDirectTwin(function: CpsFunction): Boolean {
        if (function.abi != Abi.CPS || function.tailrec) return false
        if (function.params.any { it.byName }) return false
        return directTwinCache.getOrPut(function.name) {
            selfCallsOnly(function.body, function.name) &&
                !containsEffectTerm(function.body) &&
                !containsThrowTerm(function.body)
        }
    }

    private fun selfCallsOnly(term: Term, name: String): Boolean = when (term) {
        is ReturnTerm,
        is ThrowTerm     -> true
        is LetTerm       -> selfCallsOnly(term.body, name)
        is IfTerm        -> selfCallsOnly(term.thenTerm, name) && selfCallsOnly(term.elseTerm, name)
        is MatchTerm     -> term.branches.all { branch ->
            (branch.guard?.let { selfCallsOnly(it, name) } ?: true) && selfCallsOnly(branch.body, name)
        }
        is CallTerm      -> when (val target = term.target) {
            is StaticCall -> target.name == name && selfCallsOnly(term.continuation, name)
            else          -> false
        }
        is HandleTerm,
        is StateLetTerm,
        is StateSetTerm,
        is PerformTerm,
        is ResumeTerm    -> false
    }

    private fun selfCallsOnly(continuation: Cont, name: String): Boolean = when (continuation) {
        is ContVar -> false
        is ContLam -> selfCallsOnly(continuation.body, name)
    }

    private fun containsEffectTerm(term: Term): Boolean = when (term) {
        is ReturnTerm,
        is ThrowTerm     -> false
        is LetTerm       -> containsEffectTerm(term.body)
        is IfTerm        -> containsEffectTerm(term.thenTerm) || containsEffectTerm(term.elseTerm)
        is MatchTerm     -> term.branches.any { branch ->
            (branch.guard?.let(::containsEffectTerm) == true) || containsEffectTerm(branch.body)
        }
        is CallTerm      -> containsEffectTerm(term.continuation)
        is HandleTerm,
        is StateLetTerm,
        is StateSetTerm,
        is PerformTerm,
        is ResumeTerm    -> true
    }

    private fun containsEffectTerm(continuation: Cont): Boolean = when (continuation) {
        is ContVar -> true
        is ContLam -> containsEffectTerm(continuation.body)
    }

    // A direct twin cannot map `throw` to the `$throw` effect, so such functions stay CPS.
    private fun containsThrowTerm(term: Term): Boolean = when (term) {
        is ThrowTerm    -> true
        is ReturnTerm   -> false
        is LetTerm      -> containsThrowTerm(term.body)
        is IfTerm       -> containsThrowTerm(term.thenTerm) || containsThrowTerm(term.elseTerm)
        is MatchTerm    -> term.branches.any { branch ->
            (branch.guard?.let(::containsThrowTerm) == true) || containsThrowTerm(branch.body)
        }
        is CallTerm     -> containsThrowTerm(term.continuation)
        is HandleTerm   -> containsThrowTerm(term.body)
        is StateLetTerm -> containsThrowTerm(term.body) || containsThrowTerm(term.initial)
        is StateSetTerm -> containsThrowTerm(term.continuation)
        is PerformTerm  -> containsThrowTerm(term.continuation)
        is ResumeTerm   -> containsThrowTerm(term.continuation)
    }

    private fun containsThrowTerm(continuation: Cont): Boolean = when (continuation) {
        is ContVar -> false
        is ContLam -> containsThrowTerm(continuation.body)
    }

    private fun directTwinName(name: String): String = local(name) + "\$direct"

    private fun depthFieldName(name: String): String = local(name) + "\$depth"

    private fun leaveDirectFrame(visitor: CodeEmitter, context: Context) {
        val depth = context.depthField ?: return
        val owner = context.className?.let(::InternalName) ?: return
        visitor.getStatic(owner, depth, Types.Int)
        visitor.push(-1)
        visitor.add(Types.Int)
        visitor.putStatic(owner, depth, Types.Int)
    }

    private fun emitDirectTwin(clazz: ClassBuilder, owner: String, function: CpsFunction) {
        val module = InternalName(owner)
        val depth = depthFieldName(function.name)
        clazz.method(
            directTwinName(function.name),
            directDescriptor(function.params, function.resultType),
            MethodAccess(ACC_STATIC),
        ) {
            val visitor = this
            visitor.getStatic(module, depth, Types.Int)
            visitor.push(1)
            visitor.add(Types.Int)
            visitor.putStatic(module, depth, Types.Int)
            val context = Context(owner, instance = false, slots = mutableMapOf(), nextSlot = 0)
            context.resultKind = primitiveKind(function.resultType)
            context.directSelf = function
            context.depthField = depth
            bindDirectParameters(visitor, function.params, context)
            preparePrimitiveLocals(visitor, function.body, context)
            emitTerm(visitor, function.body, context, valueMode = false)
        }
    }

    private fun emitDirectSelfCall(visitor: CodeEmitter, function: CpsFunction, term: CallTerm, context: Context) {
        val module = InternalName(JvmNames.module(namespace(function.name)))
        val depth = context.depthField ?: throw JvmBackendException("Missing direct depth field (TODO)")
        val slow = Label()
        val end = Label()
        visitor.getStatic(module, depth, Types.Int)
        pushInt(visitor, DIRECT_DEPTH_LIMIT)
        visitor.jumpIf(Condition.IntGe, slow)
        emitArguments(visitor, term.arguments, function.params, erased = false, context)
        visitor.invokeStatic(module,
                             directTwinName(function.name),
                             directDescriptor(function.params, function.resultType))
        boxReturn(visitor, function.resultType)
        visitor.goto(end)
        visitor.markLabel(slow)
        emitArguments(visitor, term.arguments, function.params, erased = true, context)
        visitor.newObject(InternalName(DONE_CONT))
        visitor.dup()
        visitor.invokeSpecial(Refs.doneContInit)
        visitor.invokeStatic(module, local(function.name), cpsMethodDescriptor(function.params.size))
        visitor.invokeStatic(Refs.run)
        visitor.markLabel(end)
    }

    private fun isIdentityContinuation(continuation: Cont): Boolean {
        val lambda = continuation as? ContLam ?: return false
        val body = lambda.body as? ReturnTerm ?: return false
        val atom = body.atom as? VarAtom ?: return false
        return atom.name == lambda.param
    }

    private fun emitCpsContinuationOrReuse(visitor: CodeEmitter, continuation: Cont, context: Context) {
        if (context.contSlot >= 0 && isIdentityContinuation(continuation)) {
            visitor.load(context.contSlot, TypeDescriptor.Object)
        } else {
            emitCpsContinuation(visitor, continuation, context)
        }
    }

    private fun moduleBytes(declaration: ModuleDecl): ByteArray {
        val internal = JvmNames.module(declaration.namespace)
        return classFile(InternalName(internal), ClassAccess(ACC_PUBLIC or ACC_SUPER)) {
            declaration.values.forEach { value ->
                if (value.pattern == null) {
                    field(local(value.name), TypeDescriptor.Object, FieldAccess.Public + FieldAccess.Static)
                } else {
                    value.bindings.forEach { binding ->
                        field(local(binding), TypeDescriptor.Object, FieldAccess.Public + FieldAccess.Static)
                    }
                }
            }
            if (declaration.values.isNotEmpty()) {
                this.method("<clinit>", MethodDescriptor.VoidNoArgs, MethodAccess(ACC_STATIC)) {
                    val visitor = this
                    val context = Context(internal, instance = false, slots = mutableMapOf(), nextSlot = 0)
                    declaration.values.forEach { value ->
                        if (value.pattern == null) {
                            emitTerm(visitor, value.initializer, context, valueMode = true)
                            visitor.putStatic(InternalName(internal), local(value.name), Types.Object)
                        } else {
                            emitTerm(visitor, value.initializer, context, valueMode = true)
                            val temporary = context.temporary()
                            visitor.store(temporary, TypeDescriptor.Object)
                            val fail = Label()
                            val end = Label()
                            emitPattern(visitor, value.pattern, context, temporary, fail)
                            value.bindings.forEach { binding ->
                                visitor.load(context.slot(binding), TypeDescriptor.Object)
                                visitor.putStatic(InternalName(internal), local(binding), Types.Object)
                            }
                            visitor.goto(end)
                            visitor.markLabel(fail)
                            emitSpan(visitor, value.span, context.namespace)
                            visitor.invokeStatic(Refs.noMatch)
                            visitor.pop()
                            visitor.markLabel(end)
                        }
                    }
                    visitor.returnVoid()
                }
            }
            declaration.functions.filter { hasDirectTwin(it) }.forEach { function ->
                field(depthFieldName(function.name), Types.Int, FieldAccess.Static)
            }
            declaration.functions.forEach { function ->
                if (function.abi == Abi.CPS) {
                    this.method(local(function.name), cpsMethodDescriptor(function.params.size), MethodAccess(ACC_PUBLIC or ACC_STATIC)) {
                        val visitor = this
                        val context = cpsContext(internal, function.params, instance = false)
                        if (function.tailrec) startTailrec(visitor, context, local(function.name), function.params)
                        emitCpsTerm(visitor, function.body, context)
                    }
                } else {
                    this.method(local(function.name), directDescriptor(function.params, function.resultType), MethodAccess(ACC_PUBLIC or ACC_STATIC)) {
                        val visitor = this
                        val context = Context(internal, instance = false, slots = mutableMapOf(), nextSlot = 0)
                        context.resultKind = primitiveKind(function.resultType)
                        bindDirectParameters(visitor, function.params, context)
                        preparePrimitiveLocals(visitor, function.body, context)
                        if (function.tailrec) startTailrec(visitor, context, local(function.name), function.params)
                        emitTerm(visitor, function.body, context, valueMode = false)
                    }
                }
                if (hasDirectTwin(function)) emitDirectTwin(this, internal, function)
            }
            val main = declaration.functions.firstOrNull { local(it.name) == "main" && it.params.isEmpty() }
            if (main != null) {
                this.method("main", MethodDescriptor.void(Types.Strings), MethodAccess(ACC_PUBLIC or ACC_STATIC)) {
                    val visitor = this
                    if (main.abi == Abi.CPS) {
                        visitor.newObject(InternalName(DONE_CONT))
                        visitor.dup()
                        visitor.invokeSpecial(Refs.doneContInit)
                        visitor.invokeStatic(InternalName(internal), "main", cpsMethodDescriptor(0))
                        visitor.invokeStatic(Refs.run)
                    } else {
                        visitor.invokeStatic(InternalName(internal), "main", methodDescriptor(0))
                    }
                    visitor.pop()
                    visitor.returnVoid()
                }
            }
        }
    }

    private inner class Context(
        val className: String?,
        val instance: Boolean,
        val slots: MutableMap<String, Int>,
        var nextSlot: Int,
        var contSlot: Int = -1,
        var resumeSlot: Int = -1,
        var frameSlot: Int = -1,
        var selfSlot: Int = -1,
        var tailrecStart: Label? = null,
        var tailrecName: String? = null,
        var tailrecParams: List<String> = emptyList(),
        var resultKind: PrimitiveKind? = null,
        var captureBase: Int = 0,
        var envSize: Int = 0,
        var directSelf: CpsFunction? = null,
        var depthField: String? = null,
    ) {
        val namespace: String? = JvmNames.namespaceOf(className)
        val primitiveSlots = mutableMapOf<String, Int>()
        val primitiveKinds = mutableMapOf<String, PrimitiveKind>()
        val boxedNames = mutableSetOf<String>()
        fun bindParameters(params: List<CpsParam>) {
            params.forEachIndexed { index, parameter ->
                slots[parameter.name] = if (instance) index + 1 else index
                boxedNames.add(parameter.name)
            }
            nextSlot = params.size + if (instance) 1 else 0
        }

        fun bindSelf() {
            val slot = temporary()
            slots["\$self"] = slot
            selfSlot = slot
        }

        fun slot(name: String): Int = slots[name]
            ?: throw JvmBackendException("Unknown local '$name' (TODO)")

        fun allocate(name: String): Int {
            slots[name]?.let { return it }
            val slot = nextSlot++
            slots[name] = slot
            return slot
        }

        fun temporary(): Int = nextSlot++

        fun primitiveTemporary(kind: PrimitiveKind): Int {
            val slot = nextSlot
            nextSlot += if (kind == PrimitiveKind.INT || kind == PrimitiveKind.DOUBLE) 2 else 1
            return slot
        }

        fun snapshotScope(): ScopeSnapshot =
            ScopeSnapshot(LinkedHashMap(slots), LinkedHashMap(primitiveSlots), LinkedHashMap(primitiveKinds),
                          LinkedHashSet(boxedNames), nextSlot)

        fun restoreScope(snapshot: ScopeSnapshot) {
            slots.clear()
            slots.putAll(snapshot.slots)
            primitiveSlots.clear()
            primitiveSlots.putAll(snapshot.primitiveSlots)
            primitiveKinds.clear()
            primitiveKinds.putAll(snapshot.primitiveKinds)
            boxedNames.clear()
            boxedNames.addAll(snapshot.boxedNames)
            nextSlot = snapshot.nextSlot
        }
    }

    private data class ScopeSnapshot(val slots: Map<String, Int>,
                                     val primitiveSlots: Map<String, Int>,
                                     val primitiveKinds: Map<String, PrimitiveKind>,
                                     val boxedNames: Set<String>,
                                     val nextSlot: Int)

    private fun emitTerm(visitor: CodeEmitter, term: Term, context: Context, valueMode: Boolean) {
        when (term) {
            is ReturnTerm -> {
                val kind = context.resultKind
                if (!valueMode && kind != null) {
                    emitRaw(visitor, term.atom, kind, context)
                    leaveDirectFrame(visitor, context)
                    visitor.returnValue(primitiveType(kind))
                } else {
                    emitBoxed(visitor, term.atom, context)
                    if (!valueMode) {
                        leaveDirectFrame(visitor, context)
                        visitor.returnValue(TypeDescriptor.Object)
                    }
                }
            }
            is LetTerm -> {
                val kind = context.primitiveKinds[term.name]
                val atomKind = primitiveKind(term.atom.type)
                if (kind != null && atomKind == kind) {
                    val primitive = context.primitiveSlots.getValue(term.name)
                    context.allocate(term.name)
                    emitRaw(visitor, term.atom, kind, context)
                    emitPrimitiveStore(visitor, kind, primitive)
                    context.boxedNames.remove(term.name)
                } else {
                    emitBoxed(visitor, term.atom, context)
                    visitor.store(context.allocate(term.name), TypeDescriptor.Object)
                    context.boxedNames.add(term.name)
                    context.primitiveSlots.remove(term.name)
                    context.primitiveKinds.remove(term.name)
                }
                emitTerm(visitor, term.body, context, valueMode)
            }
            is IfTerm -> emitIf(visitor, term, context, valueMode)
            is MatchTerm -> emitMatch(visitor, term, context, valueMode)
            is CallTerm -> {
                val self = context.directSelf
                if (self != null && term.target is StaticCall && term.target.name == self.name) {
                    emitDirectSelfCall(visitor, self, term, context)
                    emitContinuation(visitor, term.continuation, context, valueMode)
                } else if (!valueMode && isSelfTailCall(term, context)) {
                    emitTailCall(visitor, term, context)
                } else {
                    val rawKind = if (term.continuation is ContLam && targetAbi(term.target) == Abi.DIRECT) {
                        callResultKind(term.target)
                    } else {
                        null
                    }
                    if (rawKind != null) {
                        emitDirectInvocation(visitor, term.target, term.arguments, context, term.span, rawResult = true)
                        emitContinuation(visitor, term.continuation, context, valueMode, rawKind)
                    } else {
                        emitDirectInvocation(visitor, term.target, term.arguments, context, term.span)
                        emitContinuation(visitor, term.continuation, context, valueMode)
                    }
                }
            }
            is HandleTerm -> {
                emitHandleDirect(visitor, term, context)
                visitor.store(context.allocate(term.result), TypeDescriptor.Object)
                emitTerm(visitor, term.body, context, valueMode)
            }
            is StateLetTerm -> emitStateLetDirect(visitor, term, context, valueMode)
            is StateSetTerm -> {
                visitor.push(term.name)
                emitBoxed(visitor, term.value, context)
                emitSpan(visitor, term.span, context.namespace)
                visitor.invokeStatic(Refs.stateSet)
                emitTerm(visitor, term.continuation, context, valueMode)
            }
            is ThrowTerm -> emitThrow(visitor, term, context)
            is PerformTerm -> throw JvmBackendException("Effect operation in a direct expression (TODO)")
            is ResumeTerm -> throw JvmBackendException("resume in a direct expression (TODO)")
        }
    }

    private fun emitReturnValue(visitor: CodeEmitter, context: Context) {
        val kind = context.resultKind
        if (kind != null) {
            emitUnbox(visitor, kind)
            visitor.returnValue(primitiveType(kind))
        } else {
            visitor.returnValue(TypeDescriptor.Object)
        }
    }

    private fun emitStateLetDirect(visitor: CodeEmitter, term: StateLetTerm, context: Context, valueMode: Boolean) {
        if (needsCps(term.initial) || needsCps(term.body)) {
            throw JvmBackendException("Effectful state blocks are not implemented in direct code yet (TODO)")
        }
        emitTerm(visitor, term.initial, context, valueMode = true)
        val initial = context.temporary()
        visitor.store(initial, TypeDescriptor.Object)
        visitor.push(term.name)
        visitor.load(initial, TypeDescriptor.Object)
        visitor.invokeStatic(Refs.statePush)
        emitTerm(visitor, term.body, context, valueMode = true)
        val result = context.temporary()
        visitor.store(result, TypeDescriptor.Object)
        visitor.push(term.name)
        visitor.invokeStatic(Refs.statePop)
        visitor.load(result, TypeDescriptor.Object)
        if (!valueMode) emitReturnValue(visitor, context)
    }

    private fun needsCps(term: Term): Boolean = when (term) {
        is ReturnTerm -> false
        is LetTerm -> needsCps(term.body)
        is IfTerm -> needsCps(term.thenTerm) || needsCps(term.elseTerm)
        is MatchTerm -> term.branches.any { (it.guard?.let(::needsCps) == true) || needsCps(it.body) }
        is CallTerm -> targetAbi(term.target) == Abi.CPS
        is PerformTerm -> true
        is ResumeTerm -> true
        is ThrowTerm -> false
        is HandleTerm -> false
        is StateLetTerm -> needsCps(term.initial) || needsCps(term.body)
        is StateSetTerm -> needsCps(term.continuation)
    }

    private fun emitIf(visitor: CodeEmitter, term: IfTerm, context: Context, valueMode: Boolean) {
        val elseLabel = Label()
        val end = Label()
        emitCondition(visitor, term.condition, context)
        visitor.jumpIf(Condition.EqZero, elseLabel)
        val scope = context.snapshotScope()
        emitTerm(visitor, term.thenTerm, context, valueMode)
        context.restoreScope(scope)
        if (valueMode) visitor.goto(end)
        visitor.markLabel(elseLabel)
        emitTerm(visitor, term.elseTerm, context, valueMode)
        context.restoreScope(scope)
        if (valueMode) visitor.markLabel(end)
    }

    private fun emitMatch(visitor: CodeEmitter, term: MatchTerm, context: Context, valueMode: Boolean) {
        val scrutinee = context.temporary()
        emitBoxed(visitor, term.scrutinee, context)
        visitor.store(scrutinee, TypeDescriptor.Object)
        val end = Label()
        term.branches.forEach { branch ->
            val next = Label()
            val scope = context.snapshotScope()
            branch.pattern?.let { emitPattern(visitor, it, context, scrutinee, next) }
            branch.guard?.let { guard ->
                emitTerm(visitor, guard, context, valueMode = true)
                emitBooleanTest(visitor)
                visitor.jumpIf(Condition.EqZero, next)
            }
            emitTerm(visitor, branch.body, context, valueMode)
            if (valueMode) visitor.goto(end)
            visitor.markLabel(next)
            context.restoreScope(scope)
        }
        emitSpan(visitor, term.span, context.namespace)
        visitor.invokeStatic(Refs.noMatch)
        if (!valueMode) emitReturnValue(visitor, context)
        if (valueMode) visitor.markLabel(end)
    }

    private fun emitPattern(
        visitor: CodeEmitter,
        pattern: PatternTerm,
        context: Context,
        slot: Int,
        fail: Label,
    ) {
        when (pattern) {
            WildcardPatternTerm -> Unit
            is VariablePatternTerm -> {
                visitor.load(slot, TypeDescriptor.Object)
                visitor.store(context.allocate(pattern.name), TypeDescriptor.Object)
            }
            is LiteralPatternTerm -> {
                visitor.load(slot, TypeDescriptor.Object)
                emitBoxed(visitor, pattern.atom, context)
                visitor.invokeStatic(Refs.equal)
                emitBooleanTest(visitor)
                visitor.jumpIf(Condition.EqZero, fail)
            }
            is TuplePatternTerm -> emitTuplePattern(visitor, pattern, context, slot, fail)
            is OrPatternTerm -> emitOrPattern(visitor, pattern, context, slot, fail)
            is ConstructorPatternTerm -> emitConstructorPattern(visitor, pattern, context, slot, fail)
        }
    }

    private fun emitTuplePattern(
        visitor: CodeEmitter,
        pattern: TuplePatternTerm,
        context: Context,
        slot: Int,
        fail: Label,
    ) {
        val array = context.temporary()
        visitor.load(slot, TypeDescriptor.Object)
        visitor.checkCastInternal("[Ljava/lang/Object;")
        visitor.store(array, TypeDescriptor.Object)
        visitor.load(array, TypeDescriptor.Object)
        visitor.arrayLength()
        pushInt(visitor, pattern.elements.size)
        visitor.jumpIf(Condition.IntNe, fail)
        pattern.elements.forEachIndexed { index, element ->
            val child = context.temporary()
            visitor.load(array, TypeDescriptor.Object)
            pushInt(visitor, index)
            visitor.arrayLoad(TypeDescriptor.Object)
            visitor.store(child, TypeDescriptor.Object)
            emitPattern(visitor, element, context, child, fail)
        }
    }

    private fun emitConstructorPattern(
        visitor: CodeEmitter,
        pattern: ConstructorPatternTerm,
        context: Context,
        slot: Int,
        fail: Label,
    ) {
        val internal = internal(pattern.enumName)
        visitor.load(slot, TypeDescriptor.Object)
        visitor.checkCastInternal(internal)
        visitor.getField(InternalName(internal), "tag", Types.Int)
        pushInt(visitor, pattern.tag)
        visitor.jumpIf(Condition.IntNe, fail)
        val fields = context.temporary()
        visitor.load(slot, TypeDescriptor.Object)
        visitor.checkCastInternal(internal)
        visitor.getField(InternalName(internal), "fields", Types.Objects)
        visitor.store(fields, TypeDescriptor.Object)
        pattern.arguments.forEachIndexed { index, argument ->
            val child = context.temporary()
            visitor.load(fields, TypeDescriptor.Object)
            pushInt(visitor, index)
            visitor.arrayLoad(TypeDescriptor.Object)
            visitor.store(child, TypeDescriptor.Object)
            emitPattern(visitor, argument, context, child, fail)
        }
    }

    private fun emitOrPattern(
        visitor: CodeEmitter,
        pattern: OrPatternTerm,
        context: Context,
        slot: Int,
        fail: Label,
    ) {
        if (pattern.alternatives.isEmpty()) {
            visitor.goto(fail)
            return
        }
        val done = Label()
        pattern.alternatives.dropLast(1).forEach { alternative ->
            val next = Label()
            emitPattern(visitor, alternative, context, slot, next)
            visitor.goto(done)
            visitor.markLabel(next)
        }
        emitPattern(visitor, pattern.alternatives.last(), context, slot, fail)
        visitor.markLabel(done)
    }

    private fun cpsContext(className: String?, params: List<CpsParam>, instance: Boolean): Context {
        val context = Context(className, instance, mutableMapOf(), params.size + if (instance) 1 else 0)
        context.bindParameters(params)
        context.contSlot = if (instance) params.size + 1 else params.size
        context.nextSlot = context.contSlot + 1
        if (instance) context.bindSelf()
        return context
    }

    private fun cpsMethodDescriptor(parameters: Int): MethodDescriptor =
        MethodDescriptor.of(Types.Step, List(parameters) { Types.Object } + Types.Cont)

    private fun emitCpsTerm(visitor: CodeEmitter, term: Term, context: Context) {
        when (term) {
            is ReturnTerm -> {
                visitor.load(context.contSlot, TypeDescriptor.Object)
                emitBoxed(visitor, term.atom, context)
                visitor.invokeStatic(Refs.call)
                visitor.returnValue(TypeDescriptor.Object)
            }
            is LetTerm -> {
                emitBoxed(visitor, term.atom, context)
                visitor.store(context.allocate(term.name), TypeDescriptor.Object)
                context.boxedNames.add(term.name)
                context.primitiveSlots.remove(term.name)
                context.primitiveKinds.remove(term.name)
                emitCpsTerm(visitor, term.body, context)
            }
            is IfTerm -> {
                val elseLabel = Label()
                emitCondition(visitor, term.condition, context)
                visitor.jumpIf(Condition.EqZero, elseLabel)
                val scope = context.snapshotScope()
                emitCpsTerm(visitor, term.thenTerm, context)
                context.restoreScope(scope)
                visitor.markLabel(elseLabel)
                emitCpsTerm(visitor, term.elseTerm, context)
                context.restoreScope(scope)
            }
            is MatchTerm -> emitCpsMatch(visitor, term, context)
            is CallTerm -> if (isSelfTailCall(term, context)) {
                emitTailCall(visitor, term, context)
            } else {
                emitCpsCall(visitor, term, context)
            }
            is PerformTerm -> {
                visitor.push(term.operation)
                emitArray(visitor, term.arguments, context)
                emitCpsContinuation(visitor, term.continuation, context)
                emitSpan(visitor, term.span, context.namespace)
                visitor.invokeStatic(Refs.perform)
                visitor.returnValue(TypeDescriptor.Object)
            }
            is ResumeTerm -> {
                visitor.load(context.frameSlot, TypeDescriptor.Object)
                visitor.checkCastInternal(FRAME)
                visitor.load(context.resumeSlot, TypeDescriptor.Object)
                visitor.checkCastInternal(CONT)
                emitCpsContinuation(visitor, term.continuation, context)
                emitBoxed(visitor, term.argument, context)
                visitor.invokeStatic(Refs.resume)
                visitor.returnValue(TypeDescriptor.Object)
            }
            is ThrowTerm -> {
                visitor.push("\$throw")
                emitArray(visitor, listOf(term.value), context)
                visitor.load(context.contSlot, TypeDescriptor.Object)
                emitSpan(visitor, term.span, context.namespace)
                visitor.invokeStatic(Refs.perform)
                visitor.returnValue(TypeDescriptor.Object)
            }
            is HandleTerm -> emitCpsHandle(visitor, term, context)
            is StateLetTerm -> emitCpsStateLet(visitor, term, context)
            is StateSetTerm -> {
                visitor.push(term.name)
                emitBoxed(visitor, term.value, context)
                emitSpan(visitor, term.span, context.namespace)
                visitor.invokeStatic(Refs.stateSet)
                emitCpsTerm(visitor, term.continuation, context)
            }
        }
    }

    private fun emitCpsMatch(visitor: CodeEmitter, term: MatchTerm, context: Context) {
        val scrutinee = context.temporary()
        emitBoxed(visitor, term.scrutinee, context)
        visitor.store(scrutinee, TypeDescriptor.Object)
        term.branches.forEach { branch ->
            val next = Label()
            val scope = context.snapshotScope()
            branch.pattern?.let { emitPattern(visitor, it, context, scrutinee, next) }
            branch.guard?.let { guard ->
                emitCpsValueTerm(visitor, guard, context)
                emitBooleanTest(visitor)
                visitor.jumpIf(Condition.EqZero, next)
            }
            emitCpsTerm(visitor, branch.body, context)
            visitor.markLabel(next)
            context.restoreScope(scope)
        }
        emitSpan(visitor, term.span, context.namespace)
        visitor.invokeStatic(Refs.noMatchStep)
        visitor.returnValue(TypeDescriptor.Object)
    }

    private fun emitCpsCall(visitor: CodeEmitter, term: CallTerm, context: Context) {
        if (targetAbi(term.target) == Abi.DIRECT) {
            emitDirectInvocation(visitor, term.target, term.arguments, context, term.span)
            emitCpsValueContinuation(visitor, term.continuation, context)
        } else if (term.target is FunctionCall) {
            val target = term.target
            emitBoxed(visitor, target.callee, context)
            visitor.checkCastInternal(NATSU_CPS_FUNCTION)
            emitArray(visitor, term.arguments, context)
            emitCpsContinuationOrReuse(visitor, term.continuation, context)
            visitor.invokeInterface(Refs.cpsFunctionInvoke)
            visitor.returnValue(TypeDescriptor.Object)
        } else {
            emitCpsInvocation(visitor, term.target, term.arguments, term.continuation, context)
            visitor.returnValue(TypeDescriptor.Object)
        }
    }

    private fun targetAbi(target: CallTarget): Abi = when (target) {
        is StaticCall   -> target.abi
        is MethodCall   -> methodAbi(target.owner, target.name)
        is SuperCall    -> target.traitOwner?.let { methodAbi(it, target.name) } ?: methodAbi(target.enclosing, target.name)
        is FunctionCall -> target.abi
        else            -> Abi.DIRECT
    }

    private fun emitCpsInvocation(visitor: CodeEmitter,
                                  target: CallTarget,
                                  arguments: List<Atom>,
                                  continuation: Cont,
                                  context: Context) {
        val receiver = when (target) {
            is MethodCall -> target.receiver
            is SuperCall -> null
            else -> null
        }
        val hasReceiver = target is MethodCall || target is SuperCall
        val count = arguments.size + if (hasReceiver) 1 else 0
        val cont = context.temporary()
        emitCpsContinuationOrReuse(visitor, continuation, context)
        visitor.store(cont, TypeDescriptor.Object)
        val thunkContext = thunkClass(target, count, context)
        val name = thunkContext.className ?: throw JvmBackendException("Missing thunk owner (TODO)")
        visitor.newObject(InternalName(name))
        visitor.dup()
        if (count <= 2) {
            val smallConstructor = MethodDescriptor.void(List(count) { Types.Object } + Types.Cont)
            if (target is MethodCall && receiver != null) {
                emitBoxed(visitor, receiver, context)
            } else if (target is SuperCall) {
                emitSelf(visitor, context)
            }
            arguments.forEach { emitBoxed(visitor, it, context) }
            visitor.load(cont, TypeDescriptor.Object)
            visitor.invokeSpecial(InternalName(name), "<init>", smallConstructor)
        } else {
            val array = context.temporary()
            pushInt(visitor, count)
            visitor.newArray(TypeDescriptor.Object)
            visitor.store(array, TypeDescriptor.Object)
            var index = 0
            if (target is MethodCall && receiver != null) {
                visitor.load(array, TypeDescriptor.Object)
                pushInt(visitor, 0)
                emitBoxed(visitor, receiver, context)
                visitor.arrayStore(TypeDescriptor.Object)
                index = 1
            } else if (target is SuperCall) {
                visitor.load(array, TypeDescriptor.Object)
                pushInt(visitor, 0)
                emitSelf(visitor, context)
                visitor.arrayStore(TypeDescriptor.Object)
                index = 1
            }
            arguments.forEach { argument ->
                visitor.load(array, TypeDescriptor.Object)
                pushInt(visitor, index)
                emitBoxed(visitor, argument, context)
                visitor.arrayStore(TypeDescriptor.Object)
                index++
            }
            visitor.load(array, TypeDescriptor.Object)
            visitor.load(cont, TypeDescriptor.Object)
            visitor.invokeSpecial(InternalName(name), "<init>", MethodDescriptor.void(Types.Objects, Types.Cont))
        }
        visitor.invokeStatic(Refs.moreThunk)
        visitor.returnValue(TypeDescriptor.Object)
    }

    private fun thunkClass(target: CallTarget, count: Int, enclosing: Context): Context {
        val owner = internal(enclosing.className ?: throw JvmBackendException("Missing thunk owner (TODO)"))
        val name = "$owner\$thunk${generatedCounter++}"
        val small = count <= 2
        generated[name] = classFile(
            InternalName(name),
            ClassAccess(ACC_PUBLIC or ACC_SUPER),
            interfaces = listOf(InternalName("dev/natsu/backend/runtime/Thunk")),
        ) {
            if (small) {
                repeat(count) { index -> field("a$index", TypeDescriptor.Object, FieldAccess.Private) }
            } else {
                field("args", TypeDescriptor.Object.arrayOf(), FieldAccess.Private)
            }
            field("cont", Types.Cont, FieldAccess.Private)
            val descriptor = if (small) {
                MethodDescriptor.void(List(count) { Types.Object } + Types.Cont)
            } else {
                MethodDescriptor.void(Types.Objects, Types.Cont)
            }
            this.method("<init>", descriptor, MethodAccess(ACC_PUBLIC)) {
                val constructor = this
                constructor.load(0, TypeDescriptor.Object)
                constructor.invokeSpecial(InternalName(OBJECT), "<init>", MethodDescriptor.VoidNoArgs)
                if (small) {
                    repeat(count) { index ->
                        constructor.load(0, TypeDescriptor.Object)
                        constructor.load(index + 1, TypeDescriptor.Object)
                        constructor.putField(InternalName(name), "a$index", Types.Object)
                    }
                    constructor.load(0, TypeDescriptor.Object)
                    constructor.load(count + 1, TypeDescriptor.Object)
                } else {
                    constructor.load(0, TypeDescriptor.Object)
                    constructor.load(1, TypeDescriptor.Object)
                    constructor.putField(InternalName(name), "args", Types.Objects)
                    constructor.load(0, TypeDescriptor.Object)
                    constructor.load(2, TypeDescriptor.Object)
                }
                constructor.putField(InternalName(name), "cont", Types.Cont)
                constructor.returnVoid()
            }
            this.method("run", MethodDescriptor.of(Types.Step), MethodAccess(ACC_PUBLIC)) {
                val visitor = this
                val array = if (small) -1 else 1
                val cont = if (small) 1 else 2
                if (!small) {
                    visitor.load(0, TypeDescriptor.Object)
                    visitor.getField(InternalName(name), "args", Types.Objects)
                    visitor.store(array, TypeDescriptor.Object)
                }
                visitor.load(0, TypeDescriptor.Object)
                visitor.getField(InternalName(name), "cont", Types.Cont)
                visitor.store(cont, TypeDescriptor.Object)
                val fast = (target as? StaticCall)?.let { functions[it.name] }?.takeIf { hasDirectTwin(it) }
                val fastLabel = if (fast != null) Label() else null
                if (fast != null) {
                    visitor.getStatic(InternalName(JvmNames.module(namespace(fast.name))), depthFieldName(fast.name), Types.Int)
                    pushInt(visitor, DIRECT_DEPTH_LIMIT)
                    visitor.jumpIf(Condition.IntLt, fastLabel!!)
                }
                fun push(index: Int) {
                    if (small) {
                        visitor.load(0, TypeDescriptor.Object)
                        visitor.getField(InternalName(name), "a$index", Types.Object)
                    } else {
                        pushObject(visitor, array, index)
                    }
                }
                var index = 0
                if (target is MethodCall) {
                    val receiverOwner = target.traitOwner ?: target.owner
                    push(index)
                    visitor.checkCastInternal(internal(receiverOwner))
                    index = 1
                } else if (target is SuperCall) {
                    val superName = superOwner(target)
                    push(index)
                    visitor.checkCastInternal(internal(superName))
                    index = 1
                }
                while (index < count) {
                    push(index)
                    index++
                }
                visitor.load(cont, TypeDescriptor.Object)
                when (target) {
                    is StaticCall -> visitor.invokeStatic(InternalName(JvmNames.module(namespace(target.name))), local(target.name), cpsMethodDescriptor(count))
                    is MethodCall -> {
                        val methodOwner = target.traitOwner ?: target.owner
                        if (target.traitOwner != null) {
                            visitor.invokeInterface(InternalName(internal(methodOwner)), JvmNames.methodName(target.name), cpsMethodDescriptor(count - 1))
                        } else {
                            visitor.invokeVirtual(InternalName(internal(methodOwner)), JvmNames.methodName(target.name), cpsMethodDescriptor(count - 1))
                        }
                    }
                    is SuperCall -> {
                        val superName = superOwner(target)
                        visitor.invokeSpecial(InternalName(internal(superName)), JvmNames.methodName(target.name), cpsMethodDescriptor(count - 1), isInterface = target.traitOwner != null)
                    }
                    else -> throw JvmBackendException("Target has no CPS ABI (TODO)")
                }
                visitor.returnValue(TypeDescriptor.Object)
                if (fast != null) {
                    visitor.markLabel(fastLabel!!)
                    visitor.load(0, TypeDescriptor.Object)
                    visitor.getField(InternalName(name), "cont", Types.Cont)
                    fast.params.forEachIndexed { parameterIndex, parameter ->
                        push(parameterIndex)
                        unboxIfPrimitive(visitor, parameter.type)
                    }
                    visitor.invokeStatic(InternalName(JvmNames.module(namespace(fast.name))),
                                         directTwinName(fast.name),
                                         directDescriptor(fast.params, fast.resultType))
                    boxReturn(visitor, fast.resultType)
                    visitor.invokeStatic(Refs.call)
                    visitor.returnValue(TypeDescriptor.Object)
                }
            }
        }
                return Context(name, false, mutableMapOf(), if (small) count + 2 else 3)
    }

    private fun pushObject(visitor: CodeEmitter, array: Int, index: Int) {
        visitor.load(array, TypeDescriptor.Object)
        pushInt(visitor, index)
        visitor.arrayLoad(TypeDescriptor.Object)
    }

    private fun emitCpsValueContinuation(visitor: CodeEmitter, continuation: Cont, context: Context) {
        when (continuation) {
            is ContLam -> {
                visitor.store(context.allocate(continuation.param), TypeDescriptor.Object)
                emitCpsTerm(visitor, continuation.body, context)
            }
            is ContVar -> {
                val value = context.temporary()
                visitor.store(value, TypeDescriptor.Object)
                visitor.load(context.contSlot, TypeDescriptor.Object)
                visitor.load(value, TypeDescriptor.Object)
                visitor.invokeStatic(Refs.call)
                visitor.returnValue(TypeDescriptor.Object)
            }
        }
    }

    private fun emitCpsContinuation(visitor: CodeEmitter, continuation: Cont, context: Context) {
        when (continuation) {
            is ContVar -> visitor.load(context.contSlot, TypeDescriptor.Object)
            is ContLam -> {
                val contContext = continuationClass(continuation.body, continuation.param, context)
                val name = contContext.className ?: throw JvmBackendException("Missing continuation owner (TODO)")
                visitor.newObject(InternalName(name))
                visitor.dup()
                visitor.invokeStatic(Refs.currentHandlers)
                visitor.load(context.contSlot, TypeDescriptor.Object)
                emitCaptureEnv(visitor, context, contContext)
                visitor.invokeSpecial(InternalName(name), "<init>", MethodDescriptor.void(Types.Frame, Types.Cont, Types.Objects))
            }
        }
    }

    private fun nestedContext(name: String, enclosing: Context, argumentSlots: Int): Context {
        val context = Context(name, instance = false, slots = mutableMapOf(), nextSlot = argumentSlots)
        enclosing.slots.keys.forEach { local -> context.allocate(local) }
        listOf("\$self", "\$resume", "\$frame").forEach { special ->
            if (enclosing.slots.containsKey(special)) context.allocate(special)
        }
        context.selfSlot = context.slots["\$self"]
            ?: if (enclosing.instance) context.allocate("\$self") else -1
        context.resumeSlot = context.slots["\$resume"] ?: -1
        context.frameSlot = context.slots["\$frame"] ?: -1
        context.captureBase = argumentSlots
        context.envSize = context.nextSlot
        return context
    }

    private fun continuationClass(body: Term, param: String, enclosing: Context): Context {
        val owner = internal(enclosing.className ?: throw JvmBackendException("Missing continuation owner (TODO)"))
        val name = "$owner\$cont${generatedCounter++}"
        val context = nestedContext(name, enclosing, 2)
        val captured = LinkedHashMap(context.slots)
        context.contSlot = context.temporary()
        generated[name] = classFile(
            InternalName(name),
            ClassAccess(ACC_PUBLIC or ACC_SUPER),
            superName = InternalName(CONT),
        ) {
            field("env", TypeDescriptor.Object.arrayOf(), FieldAccess.Private)
            this.method("<init>", MethodDescriptor.void(Types.Frame, Types.Cont, Types.Objects), MethodAccess(ACC_PUBLIC)) {
                val constructor = this
                constructor.load(0, TypeDescriptor.Object)
                constructor.load(1, TypeDescriptor.Object)
                constructor.load(2, TypeDescriptor.Object)
                constructor.invokeSpecial(Refs.contInit)
                constructor.load(0, TypeDescriptor.Object)
                constructor.load(3, TypeDescriptor.Object)
                constructor.putField(InternalName(name), "env", Types.Objects)
                constructor.returnVoid()
            }
            this.method("run", MethodDescriptor.of(Types.Step, Types.Object), MethodAccess(ACC_PUBLIC)) {
                val visitor = this
                val env = context.temporary()
                visitor.load(0, TypeDescriptor.Object)
                visitor.getField(InternalName(name), "env", Types.Objects)
                visitor.store(env, TypeDescriptor.Object)
                captured.forEach { (_, slot) ->
                    visitor.load(env, TypeDescriptor.Object)
                    pushInt(visitor, slot - context.captureBase)
                    visitor.arrayLoad(TypeDescriptor.Object)
                    visitor.store(slot, TypeDescriptor.Object)
                }
                visitor.load(1, TypeDescriptor.Object)
                visitor.store(context.allocate(param), TypeDescriptor.Object)
                visitor.load(0, TypeDescriptor.Object)
                visitor.getField(Refs.contNext)
                visitor.store(context.contSlot, TypeDescriptor.Object)
                emitCpsTerm(visitor, body, context)
            }
        }
                return context
    }

    private fun actionClass(term: Term, enclosing: Context): Context {
        val owner = internal(enclosing.className ?: throw JvmBackendException("Missing action owner (TODO)"))
        val name = "$owner\$action${generatedCounter++}"
        val context = nestedContext(name, enclosing, 2)
        val captured = LinkedHashMap(context.slots)
        generated[name] = classFile(
            InternalName(name),
            ClassAccess(ACC_PUBLIC or ACC_SUPER),
            interfaces = listOf(InternalName(ACTION)),
        ) {
            field("env", TypeDescriptor.Object.arrayOf(), FieldAccess.Private)
            this.method("<init>", MethodDescriptor.void(Types.Objects), MethodAccess(ACC_PUBLIC)) {
                val constructor = this
                constructor.load(0, TypeDescriptor.Object)
                constructor.invokeSpecial(InternalName(OBJECT), "<init>", MethodDescriptor.VoidNoArgs)
                constructor.load(0, TypeDescriptor.Object)
                constructor.load(1, TypeDescriptor.Object)
                constructor.putField(InternalName(name), "env", Types.Objects)
                constructor.returnVoid()
            }
            this.method("run", MethodDescriptor.of(Types.Step, Types.Cont), MethodAccess(ACC_PUBLIC)) {
                val visitor = this
                val env = context.temporary()
                visitor.load(0, TypeDescriptor.Object)
                visitor.getField(InternalName(name), "env", Types.Objects)
                visitor.store(env, TypeDescriptor.Object)
                captured.forEach { (_, slot) ->
                    visitor.load(env, TypeDescriptor.Object)
                    pushInt(visitor, slot - context.captureBase)
                    visitor.arrayLoad(TypeDescriptor.Object)
                    visitor.store(slot, TypeDescriptor.Object)
                }
                context.contSlot = context.temporary()
                visitor.load(1, TypeDescriptor.Object)
                visitor.store(context.contSlot, TypeDescriptor.Object)
                emitCpsTerm(visitor, term, context)
            }
        }
                return context
    }

    private fun clauseClass(clause: ClauseTerm, enclosing: Context): Context {
        val owner = internal(enclosing.className ?: throw JvmBackendException("Missing clause owner (TODO)"))
        val name = "$owner\$clause${generatedCounter++}"
        val context = nestedContext(name, enclosing, 4)
        val captured = LinkedHashMap(context.slots)
        generated[name] = classFile(
            InternalName(name),
            ClassAccess(ACC_PUBLIC or ACC_SUPER),
            interfaces = listOf(InternalName(CLAUSE)),
        ) {
            field("env", TypeDescriptor.Object.arrayOf(), FieldAccess.Private)
            this.method("<init>", MethodDescriptor.void(Types.Objects), MethodAccess(ACC_PUBLIC)) {
                val constructor = this
                constructor.load(0, TypeDescriptor.Object)
                constructor.invokeSpecial(InternalName(OBJECT), "<init>", MethodDescriptor.VoidNoArgs)
                constructor.load(0, TypeDescriptor.Object)
                constructor.load(1, TypeDescriptor.Object)
                constructor.putField(InternalName(name), "env", Types.Objects)
                constructor.returnVoid()
            }
            this.method("invoke", MethodDescriptor.of(Types.Step, Types.Objects, Types.Cont, Types.Frame), MethodAccess(ACC_PUBLIC)) {
                val visitor = this
                val env = context.temporary()
                visitor.load(0, TypeDescriptor.Object)
                visitor.getField(InternalName(name), "env", Types.Objects)
                visitor.store(env, TypeDescriptor.Object)
                captured.forEach { (_, slot) ->
                    visitor.load(env, TypeDescriptor.Object)
                    pushInt(visitor, slot - context.captureBase)
                    visitor.arrayLoad(TypeDescriptor.Object)
                    visitor.store(slot, TypeDescriptor.Object)
                }
                context.contSlot = context.temporary()
                context.frameSlot = context.temporary()
                context.slots["\$frame"] = context.frameSlot
                captured["\$frame"] = context.frameSlot
                visitor.load(3, TypeDescriptor.Object)
                visitor.store(context.frameSlot, TypeDescriptor.Object)
                visitor.newObject(InternalName("dev/natsu/backend/runtime/HandlerExit"))
                visitor.dup()
                visitor.load(context.frameSlot, TypeDescriptor.Object)
                visitor.invokeSpecial(Refs.handlerExitInit)
                visitor.store(context.contSlot, TypeDescriptor.Object)
                context.resumeSlot = context.temporary()
                context.slots["\$resume"] = context.resumeSlot
                captured["\$resume"] = context.resumeSlot
                visitor.load(2, TypeDescriptor.Object)
                visitor.store(context.resumeSlot, TypeDescriptor.Object)
                context.envSize = context.nextSlot
                clause.params.forEachIndexed { index, parameter ->
                    visitor.load(1, TypeDescriptor.Object)
                    pushInt(visitor, index)
                    visitor.arrayLoad(TypeDescriptor.Object)
                    visitor.store(context.allocate(parameter), TypeDescriptor.Object)
                }
                emitCpsTerm(visitor, clause.body, context)
            }
        }
                return context
    }

    private fun emitCaptureEnv(visitor: CodeEmitter, current: Context, target: Context) {
        val base = target.captureBase
        pushInt(visitor, (target.envSize - base).coerceAtLeast(0))
        visitor.newArray(TypeDescriptor.Object)
        target.slots.forEach { (name, slot) ->
            if (slot >= target.envSize) return@forEach
            val source = current.slots[name]
            if (source != null) {
                visitor.dup()
                pushInt(visitor, slot - base)
                loadBoxed(visitor, name, current)
                visitor.arrayStore(TypeDescriptor.Object)
            } else if (name == "\$self" && current.instance) {
                visitor.dup()
                pushInt(visitor, slot - base)
                visitor.load(0, TypeDescriptor.Object)
                visitor.arrayStore(TypeDescriptor.Object)
            }
        }
    }

    private fun buildClauses(visitor: CodeEmitter, clauses: List<ClauseTerm>, context: Context): Int {
        val map = context.temporary()
        visitor.newObject(InternalName("java/util/LinkedHashMap"))
        visitor.dup()
        visitor.invokeSpecial(InternalName("java/util/LinkedHashMap"), "<init>", MethodDescriptor.VoidNoArgs)
        visitor.store(map, TypeDescriptor.Object)
        clauses.forEach { clause ->
            val clauseContext = clauseClass(clause, context)
            val name = clauseContext.className ?: throw JvmBackendException("Missing clause owner (TODO)")
            visitor.load(map, TypeDescriptor.Object)
            visitor.push(clause.operation)
            visitor.newObject(InternalName(name))
            visitor.dup()
            emitCaptureEnv(visitor, context, clauseContext)
            visitor.invokeSpecial(InternalName(name), "<init>", MethodDescriptor.void(Types.Objects))
            visitor.invokeVirtual(InternalName("java/util/LinkedHashMap"), "put", MethodDescriptor.of(Types.Object, Types.Object, Types.Object))
            visitor.pop()
        }
        return map
    }

    private fun emitCpsHandle(visitor: CodeEmitter, term: HandleTerm, context: Context) { val map = buildClauses(visitor, term.clauses, context)
        val bodyContext = continuationClass(term.body, term.result, context)
        val bodyName = bodyContext.className ?: throw JvmBackendException("Missing continuation owner (TODO)")
        val actionContext = actionClass(term.action, context)
        val actionName = actionContext.className ?: throw JvmBackendException("Missing action owner (TODO)")
        visitor.newObject(InternalName(FRAME))
        visitor.dup()
        visitor.load(map, TypeDescriptor.Object)
        visitor.invokeStatic(Refs.currentHandlers)
        visitor.newObject(InternalName(bodyName))
        visitor.dup()
        visitor.invokeStatic(Refs.currentHandlers)
        visitor.load(context.contSlot, TypeDescriptor.Object)
        emitCaptureEnv(visitor, context, bodyContext)
        visitor.invokeSpecial(InternalName(bodyName), "<init>", MethodDescriptor.void(Types.Frame, Types.Cont, Types.Objects))
        pushInt(visitor, if (term.singleShot) 1 else 0)
        visitor.invokeSpecial(Refs.frameInit)
        visitor.newObject(InternalName(actionName))
        visitor.dup()
        emitCaptureEnv(visitor, context, actionContext)
        visitor.invokeSpecial(InternalName(actionName), "<init>", MethodDescriptor.void(Types.Objects))
        visitor.invokeStatic(Refs.handle)
        visitor.returnValue(TypeDescriptor.Object)
    }

    private fun closureClass(closure: CpsClosure, enclosing: Context): Context {
        val owner = internal(enclosing.className ?: throw JvmBackendException("Missing closure owner (TODO)"))
        val name = "$owner\$fn${generatedCounter++}"
        val direct = closure.abi == Abi.DIRECT
        val context = nestedContext(name, enclosing, if (direct) 2 else 3)
        val captured = LinkedHashMap(context.slots)
        val writerInterfaces = listOf(InternalName(if (direct) NATSU_FUNCTION else NATSU_CPS_FUNCTION))
        generated[name] = classFile(
            InternalName(name),
            ClassAccess(ACC_PUBLIC or ACC_SUPER),
            interfaces = writerInterfaces,
        ) {
            field("env", TypeDescriptor.Object.arrayOf(), FieldAccess.Private)
            if (closure.selfName != null) {
                field("self", closureInterfaceDescriptor(closure.abi), FieldAccess.Public)
            }
            this.method("<init>", MethodDescriptor.void(Types.Objects), MethodAccess(ACC_PUBLIC)) {
                val constructor = this
                constructor.load(0, TypeDescriptor.Object)
                constructor.invokeSpecial(InternalName(OBJECT), "<init>", MethodDescriptor.VoidNoArgs)
                constructor.load(0, TypeDescriptor.Object)
                constructor.load(1, TypeDescriptor.Object)
                constructor.putField(InternalName(name), "env", Types.Objects)
                constructor.returnVoid()
            }
            if (direct) {
                this.method("invoke", MethodDescriptor.of(Types.Object, Types.Objects), MethodAccess(ACC_PUBLIC)) {
                    val visitor = this
                    restoreEnvironment(visitor, name, context, captured)
                    bindArguments(visitor, closure.params, context, 1)
                    bindPrimitiveParameters(visitor, closure.params, context)
                    preparePrimitiveLocals(visitor, closure.body, context)
                    bindSelfClosure(visitor, closure, context)
                    if (closure.tailrec && closure.selfName != null) {
                        startTailrec(visitor, context, closure.selfName, closure.params)
                    }
                    emitTerm(visitor, closure.body, context, valueMode = false)
                }
            } else {
                this.method("invoke", MethodDescriptor.of(Types.Step, Types.Objects, Types.Cont), MethodAccess(ACC_PUBLIC)) {
                    val visitor = this
                    restoreEnvironment(visitor, name, context, captured)
                    bindArguments(visitor, closure.params, context, 1)
                    bindPrimitiveParameters(visitor, closure.params, context)
                    preparePrimitiveLocals(visitor, closure.body, context)
                    bindSelfClosure(visitor, closure, context)
                    context.contSlot = context.temporary()
                    visitor.load(2, TypeDescriptor.Object)
                    visitor.store(context.contSlot, TypeDescriptor.Object)
                    emitCpsTerm(visitor, closure.body, context)
                }
            }
        }
                return context
    }

    private fun restoreEnvironment(visitor: CodeEmitter, name: String, context: Context, captured: Map<String, Int>) {
        val env = context.temporary()
        visitor.load(0, TypeDescriptor.Object)
        visitor.getField(InternalName(name), "env", Types.Objects)
        visitor.store(env, TypeDescriptor.Object)
        captured.forEach { (_, slot) ->
            visitor.load(env, TypeDescriptor.Object)
            pushInt(visitor, slot - context.captureBase)
            visitor.arrayLoad(TypeDescriptor.Object)
            visitor.store(slot, TypeDescriptor.Object)
        }
    }

    private fun bindArguments(visitor: CodeEmitter, params: List<CpsParam>, context: Context, arraySlot: Int) {
        params.forEachIndexed { index, parameter ->
            visitor.load(arraySlot, TypeDescriptor.Object)
            pushInt(visitor, index)
            visitor.arrayLoad(TypeDescriptor.Object)
            visitor.store(context.allocate(parameter.name), TypeDescriptor.Object)
        }
    }

    private fun bindSelfClosure(visitor: CodeEmitter, closure: CpsClosure, context: Context) {
        val name = closure.selfName ?: return
        val owner = context.className ?: return
        visitor.load(0, TypeDescriptor.Object)
        visitor.getField(InternalName(owner), "self", closureInterfaceDescriptor(closure.abi))
        visitor.store(context.allocate(name), TypeDescriptor.Object)
    }

    private fun closureInterfaceDescriptor(abi: Abi): TypeDescriptor =
        if (abi == Abi.DIRECT) Types.NatsuFunction else Types.NatsuCpsFunction

    private fun emitHandleDirect(visitor: CodeEmitter, term: HandleTerm, context: Context) {
        val map = buildClauses(visitor, term.clauses, context)
        val frame = context.temporary()
        visitor.newObject(InternalName(FRAME))
        visitor.dup()
        visitor.load(map, TypeDescriptor.Object)
        visitor.invokeStatic(Refs.currentHandlers)
        visitor.newObject(InternalName(DONE_CONT))
        visitor.dup()
        visitor.invokeSpecial(Refs.doneContInit)
        pushInt(visitor, if (term.singleShot) 1 else 0)
        visitor.invokeSpecial(Refs.frameInit)
        visitor.store(frame, TypeDescriptor.Object)
        val actionContext = actionClass(term.action, context)
        val actionName = actionContext.className ?: throw JvmBackendException("Missing action owner (TODO)")
        visitor.load(frame, TypeDescriptor.Object)
        visitor.newObject(InternalName(actionName))
        visitor.dup()
        emitCaptureEnv(visitor, context, actionContext)
        visitor.invokeSpecial(InternalName(actionName), "<init>", MethodDescriptor.void(Types.Objects))
        visitor.invokeStatic(Refs.runHandle)
    }

    private fun emitCpsStateLet(visitor: CodeEmitter, term: StateLetTerm, context: Context) {
        emitCpsValueTerm(visitor, term.initial, context)
        val initial = context.temporary()
        visitor.store(initial, TypeDescriptor.Object)
        visitor.push(term.name)
        visitor.load(initial, TypeDescriptor.Object)
        visitor.invokeStatic(Refs.statePush)
        visitor.newObject(InternalName("dev/natsu/backend/runtime/StateExitCont"))
        visitor.dup()
        visitor.push(term.name)
        visitor.invokeStatic(Refs.currentHandlers)
        visitor.load(context.contSlot, TypeDescriptor.Object)
        visitor.invokeSpecial(InternalName("dev/natsu/backend/runtime/StateExitCont"), "<init>", MethodDescriptor.void(Types.String, Types.Frame, Types.Cont))
        visitor.store(context.contSlot, TypeDescriptor.Object)
        emitCpsTerm(visitor, term.body, context)
    }

    private fun emitCpsValueTerm(visitor: CodeEmitter, term: Term, context: Context) {
        when (term) {
            is ReturnTerm -> emitBoxed(visitor, term.atom, context)
            is LetTerm -> {
                emitBoxed(visitor, term.atom, context)
                visitor.store(context.allocate(term.name), TypeDescriptor.Object)
                context.boxedNames.add(term.name)
                context.primitiveSlots.remove(term.name)
                context.primitiveKinds.remove(term.name)
                emitCpsValueTerm(visitor, term.body, context)
            }
            is IfTerm -> {
                val elseLabel = Label()
                val end = Label()
                emitCondition(visitor, term.condition, context)
                visitor.jumpIf(Condition.EqZero, elseLabel)
                val scope = context.snapshotScope()
                emitCpsValueTerm(visitor, term.thenTerm, context)
                context.restoreScope(scope)
                visitor.goto(end)
                visitor.markLabel(elseLabel)
                emitCpsValueTerm(visitor, term.elseTerm, context)
                context.restoreScope(scope)
                visitor.markLabel(end)
            }
            is MatchTerm -> emitCpsValueMatch(visitor, term, context)
            is CallTerm -> {
                if (targetAbi(term.target) != Abi.DIRECT) throw JvmBackendException("Effectful call in value position is not implemented yet (TODO)")
                emitDirectInvocation(visitor, term.target, term.arguments, context, term.span)
                when (val continuation = term.continuation) {
                    is ContLam -> {
                        visitor.store(context.allocate(continuation.param), TypeDescriptor.Object)
                        emitCpsValueTerm(visitor, continuation.body, context)
                    }
                    is ContVar -> throw JvmBackendException("Continuation variable in value position (TODO)")
                }
            }
            is StateSetTerm -> {
                visitor.push(term.name)
                emitBoxed(visitor, term.value, context)
                emitSpan(visitor, term.span, context.namespace)
                visitor.invokeStatic(Refs.stateSet)
                emitCpsValueTerm(visitor, term.continuation, context)
            }
            else -> throw JvmBackendException("Effectful expression in value position is not implemented yet (TODO)")
        }
    }

    private fun emitCpsValueMatch(visitor: CodeEmitter, term: MatchTerm, context: Context) {
        val scrutinee = context.temporary()
        emitBoxed(visitor, term.scrutinee, context)
        visitor.store(scrutinee, TypeDescriptor.Object)
        val end = Label()
        term.branches.forEach { branch ->
            val next = Label()
            val scope = context.snapshotScope()
            branch.pattern?.let { emitPattern(visitor, it, context, scrutinee, next) }
            branch.guard?.let { guard ->
                emitCpsValueTerm(visitor, guard, context)
                emitBooleanTest(visitor)
                visitor.jumpIf(Condition.EqZero, next)
            }
            emitCpsValueTerm(visitor, branch.body, context)
            visitor.goto(end)
            visitor.markLabel(next)
            context.restoreScope(scope)
        }
        emitSpan(visitor, term.span, context.namespace)
        visitor.invokeStatic(Refs.noMatch)
        visitor.goto(end)
        visitor.markLabel(end)
    }

    private fun emitThrow(visitor: CodeEmitter, term: ThrowTerm, context: Context) {
        visitor.newObject(InternalName(THROW))
        visitor.dup()
        emitBoxed(visitor, term.value, context)
        emitSpan(visitor, term.span, context.namespace)
        visitor.invokeSpecial(Refs.throwInit)
        visitor.throwException()
    }

    private fun emitArray(visitor: CodeEmitter, arguments: List<Atom>, context: Context) {
        pushInt(visitor, arguments.size)
        visitor.newArray(TypeDescriptor.Object)
        arguments.forEachIndexed { index, argument ->
            visitor.dup()
            pushInt(visitor, index)
            emitBoxed(visitor, argument, context)
            visitor.arrayStore(TypeDescriptor.Object)
        }
    }

    private fun CodeEmitter.checkCastInternal(name: String) {
        checkCast(if (name.startsWith("[")) TypeDescriptor(name) else InternalName(name).toTypeDescriptor())
    }

    private fun primitiveType(kind: PrimitiveKind): TypeDescriptor = when (kind) {
        PrimitiveKind.INT -> TypeDescriptor.Long
        PrimitiveKind.DOUBLE -> TypeDescriptor.Double
        PrimitiveKind.BOOLEAN -> TypeDescriptor.Boolean
        PrimitiveKind.CHAR -> TypeDescriptor.Char
        PrimitiveKind.BYTE -> TypeDescriptor.Byte
        PrimitiveKind.SHORT -> TypeDescriptor.Short
    }

    private fun emitSelf(visitor: CodeEmitter, context: Context) {
        if (context.selfSlot >= 0) {
            visitor.load(context.selfSlot, TypeDescriptor.Object)
        } else {
            visitor.load(0, TypeDescriptor.Object)
        }
    }

    private val localParents = mutableMapOf<String, String>()

    private fun superOwner(target: SuperCall): String =
        target.traitOwner ?: classes[target.enclosing]?.parent?.name
            ?: localParents[target.enclosing]
            ?: throw JvmBackendException("Cannot resolve super for '${target.enclosing}' (TODO)")

    private fun emitDirectCpsInvocation(
        visitor: CodeEmitter,
        target: CallTarget,
        arguments: List<Atom>,
        context: Context,
    ) {
        val receiver = (target as? MethodCall)?.receiver
        val hasReceiver = target is MethodCall || target is SuperCall
        val count = arguments.size + if (hasReceiver) 1 else 0
        val array = context.temporary()
        pushInt(visitor, count)
        visitor.newArray(TypeDescriptor.Object)
        visitor.store(array, TypeDescriptor.Object)
        var index = 0
        if (target is MethodCall && receiver != null) {
            visitor.load(array, TypeDescriptor.Object)
            pushInt(visitor, 0)
            emitBoxed(visitor, receiver, context)
            visitor.arrayStore(TypeDescriptor.Object)
            index = 1
        } else if (target is SuperCall) {
            visitor.load(array, TypeDescriptor.Object)
            pushInt(visitor, 0)
            visitor.load(0, TypeDescriptor.Object)
            visitor.arrayStore(TypeDescriptor.Object)
            index = 1
        }
        arguments.forEach { argument ->
            visitor.load(array, TypeDescriptor.Object)
            pushInt(visitor, index++)
            emitBoxed(visitor, argument, context)
            visitor.arrayStore(TypeDescriptor.Object)
        }
        when (target) {
            is StaticCall -> {
                for (position in 0 until count) {
                    pushObject(visitor, array, position)
                }
                visitor.newObject(InternalName(DONE_CONT))
                visitor.dup()
                visitor.invokeSpecial(Refs.doneContInit)
                visitor.invokeStatic(InternalName(JvmNames.module(namespace(target.name))), local(target.name), cpsMethodDescriptor(count))
            }
            is MethodCall -> {
                pushObject(visitor, array, 0)
                visitor.checkCastInternal(internal(target.traitOwner ?: target.owner))
                for (position in 1 until count) {
                    pushObject(visitor, array, position)
                }
                visitor.newObject(InternalName(DONE_CONT))
                visitor.dup()
                visitor.invokeSpecial(Refs.doneContInit)
                if (target.traitOwner != null) {
                    visitor.invokeInterface(InternalName(internal(target.traitOwner)), JvmNames.methodName(target.name), cpsMethodDescriptor(count - 1))
                } else {
                    visitor.invokeVirtual(InternalName(internal(target.owner)), JvmNames.methodName(target.name), cpsMethodDescriptor(count - 1))
                }
            }
            is SuperCall -> {
                pushObject(visitor, array, 0)
                visitor.checkCastInternal(internal(superOwner(target)))
                for (position in 1 until count) {
                    pushObject(visitor, array, position)
                }
                visitor.newObject(InternalName(DONE_CONT))
                visitor.dup()
                visitor.invokeSpecial(Refs.doneContInit)
                visitor.invokeSpecial(InternalName(internal(superOwner(target))), JvmNames.methodName(target.name), cpsMethodDescriptor(count - 1), isInterface = target.traitOwner != null)
            }
            is FunctionCall -> {
                emitBoxed(visitor, target.callee, context)
                visitor.checkCastInternal(NATSU_CPS_FUNCTION)
                visitor.load(array, TypeDescriptor.Object)
                visitor.newObject(InternalName(DONE_CONT))
                visitor.dup()
                visitor.invokeSpecial(Refs.doneContInit)
                visitor.invokeInterface(Refs.cpsFunctionInvoke)
            }
            else -> throw JvmBackendException("Target has no direct CPS bridge (TODO)")
        }
        visitor.invokeStatic(Refs.run)
    }

    private fun emitDirectInvocation(
        visitor: CodeEmitter,
        target: CallTarget,
        arguments: List<Atom>,
        context: Context,
        span: Span? = null,
        rawResult: Boolean = false,
    ) {
        if (targetAbi(target) == Abi.CPS) {
            emitDirectCpsInvocation(visitor, target, arguments, context)
            return
        }
        when (target) {
            is StaticCall -> {
                val signature = functions[target.name]
                emitArguments(visitor, arguments, signature?.params, erased = false, context)
                val descriptor = signature?.let { directDescriptor(it.params, it.resultType) }
                    ?: methodDescriptor(arguments.size)
                visitor.invokeStatic(InternalName(JvmNames.module(namespace(target.name))), local(target.name), descriptor)
                if (!rawResult) boxReturn(visitor, signature?.resultType)
            }
            is BuiltinCall -> emitBuiltin(visitor, target, arguments, context, span)
            is ClassConstruction -> {
                val internal = internal(target.name)
                visitor.newObject(InternalName(internal))
                visitor.dup()
                arguments.forEach { emitBoxed(visitor, it, context) }
                visitor.invokeSpecial(InternalName(internal), "<init>", constructorDescriptor(arguments.size))
            }
            is ExposeCall -> {
                val internal = internal(target.name)
                arguments.forEach { emitBoxed(visitor, it, context) }
                visitor.invokeStatic(InternalName(internal), "create", methodDescriptor(arguments.size))
            }
            is ExposeLiteralCall -> {
                val literal = target.literal
                val internal = internal(literal.owner)
                exposeLiteralClass(literal)
                visitor.newObject(InternalName(internal))
                visitor.dup()
                emitArray(visitor, literal.captures, context)
                arguments.forEach { emitBoxed(visitor, it, context) }
                visitor.invokeSpecial(InternalName(internal), "<init>", MethodDescriptor.void(listOf(Types.Objects) + List(literal.params.size) { Types.Object }))
            }
            is EnumConstruction -> {
                arguments.forEach { emitBoxed(visitor, it, context) }
                val info = enumCase(target.enumName, target.tag)
                visitor.invokeStatic(InternalName(internal(info.enumName)), local(info.case.name), methodDescriptor(arguments.size))
            }
            is MethodCall -> {
                val owner = target.traitOwner ?: target.owner
                val signature = methodSignature(owner, target.name)
                val erased = isErased(owner, target.name)
                emitBoxed(visitor, target.receiver, context)
                visitor.checkCastInternal(internal(owner))
                emitArguments(visitor, arguments, signature?.params, erased, context)
                val descriptor = callDescriptor(owner, target.name, signature, arguments.size)
                if (target.traitOwner != null) {
                    visitor.invokeInterface(InternalName(internal(owner)), JvmNames.methodName(target.name), descriptor)
                } else {
                    visitor.invokeVirtual(InternalName(internal(owner)), JvmNames.methodName(target.name), descriptor)
                }
                if (!erased && !rawResult) boxReturn(visitor, signature?.resultType)
            }
            is SuperCall -> {
                val owner = superOwner(target)
                val signatureOwner = target.traitOwner ?: owner
                val signature = methodSignature(signatureOwner, target.name)
                val erased = isErased(signatureOwner, target.name)
                emitSelf(visitor, context)
                emitArguments(visitor, arguments, signature?.params, erased, context)
                val descriptor = callDescriptor(signatureOwner, target.name, signature, arguments.size)
                visitor.invokeSpecial(InternalName(internal(owner)), JvmNames.methodName(target.name), descriptor, isInterface = target.traitOwner != null)
                if (!erased && !rawResult) boxReturn(visitor, signature?.resultType)
            }
            is FunctionCall -> {
                emitBoxed(visitor, target.callee, context)
                if (target.abi == Abi.DIRECT) {
                    visitor.checkCastInternal(NATSU_FUNCTION)
                    emitArray(visitor, arguments, context)
                    visitor.invokeInterface(Refs.functionInvoke)
                } else {
                    visitor.checkCastInternal(NATSU_CPS_FUNCTION)
                    emitArray(visitor, arguments, context)
                    visitor.newObject(InternalName(DONE_CONT))
                    visitor.dup()
                    visitor.invokeSpecial(Refs.doneContInit)
                    visitor.invokeInterface(Refs.cpsFunctionInvoke)
                    visitor.invokeStatic(Refs.run)
                }
            }
        }
    }

    private fun emitArguments(
        visitor: CodeEmitter,
        arguments: List<Atom>,
        parameters: List<CpsParam>?,
        erased: Boolean,
        context: Context,
    ) {
        arguments.forEachIndexed { index, atom ->
            if (erased) {
                emitBoxed(visitor, atom, context)
            } else {
                emitCallArgument(visitor, atom, parameters?.getOrNull(index), context)
            }
        }
    }

    private fun emitCallArgument(visitor: CodeEmitter, atom: Atom, parameter: CpsParam?, context: Context) {
        val kind = parameter?.let { if (it.byName) null else primitiveKind(it.type) }
        if (kind != null) emitRaw(visitor, atom, kind, context) else emitBoxed(visitor, atom, context)
    }

    private fun boxReturn(visitor: CodeEmitter, type: Type?) {
        val kind = type?.let { primitiveKind(it) } ?: return
        boxPrimitive(visitor, kind)
    }

    private fun emitContinuation(
        visitor: CodeEmitter,
        continuation: Cont,
        context: Context,
        valueMode: Boolean,
        rawKind: PrimitiveKind? = null,
    ) {
        when (continuation) {
            is ContLam -> {
                if (rawKind != null) {
                    val slot = context.primitiveTemporary(rawKind)
                    context.slots[continuation.param] = context.temporary()
                    context.primitiveSlots[continuation.param] = slot
                    context.primitiveKinds[continuation.param] = rawKind
                    emitPrimitiveStore(visitor, rawKind, slot)
                    context.boxedNames.remove(continuation.param)
                } else {
                    visitor.store(context.allocate(continuation.param), TypeDescriptor.Object)
                    context.boxedNames.add(continuation.param)
                }
                emitTerm(visitor, continuation.body, context, valueMode)
            }
            is ContVar ->
                throw JvmBackendException("Continuation variables need the CPS ABI, which is not implemented yet (TODO)")
        }
    }

    private fun enumCase(enumName: String, tag: Int): CaseInfo =
        enumCases.values.firstOrNull { it.enumName == enumName && it.tag == tag }
            ?: throw JvmBackendException("Unknown enum constructor '$enumName#$tag' (TODO)")

    private fun emitBuiltin(
        visitor: CodeEmitter,
        target: BuiltinCall,
        arguments: List<Atom>,
        context: Context,
        span: Span?,
    ) {
        val builtin = Builtins.byName[target.name]
            ?: throw JvmBackendException("Unknown builtin '${target.name}'", span)
        if (arguments.size != builtin.arity) {
            throw JvmBackendException("Builtin '${target.name}' expects ${builtin.arity} argument(s)", span)
        }
        arguments.forEach { emitBoxed(visitor, it, context) }
        if (builtin.withSpan) emitSpan(visitor, span, context.namespace)
        visitor.invokeStatic(builtinRef(builtin))
        normalizeBoxedInteger(visitor, target.type)
    }

    private fun builtinRef(builtin: Builtin): MethodRef {
        val params = List(builtin.arity) { Types.Object } +
            if (builtin.withSpan) listOf(Types.String, Types.Int, Types.Int) else emptyList()
        return MethodRef(InternalName(RUNTIME), builtin.name, MethodDescriptor.of(Types.Object, params))
    }

    private fun emitAtom(visitor: CodeEmitter, atom: Atom, context: Context) {
        when (atom) {
            is UnitAtom -> visitor.pushNull()
            is IntAtom -> pushLong(visitor, normalizeIntegerConstant(atom.type, atom.value))
            is DoubleAtom -> visitor.push(atom.value)
            is BoolAtom -> visitor.push(if (atom.value) 1 else 0)
            is CharAtom -> pushInt(visitor, atom.value.code)
            is StringAtom -> emitString(visitor, atom, context)
            is VarAtom -> emitVariable(visitor, atom, context)
            is GlobalAtom -> {
                emitGlobal(visitor, atom)
                unboxIfPrimitive(visitor, atom.type)
            }
            is ObjectAtom -> {
                val internal = objectInternal(atom.objectName)
                visitor.getStatic(InternalName(internal), "INSTANCE", InternalName(internal).toTypeDescriptor())
            }
            is ExposeAtom -> {
                val internal = internal(atom.exposeName)
                visitor.getStatic(InternalName(internal), "INSTANCE", InternalName(internal).toTypeDescriptor())
            }
            is ObjectLiteralAtom -> {
                val internal = internal(atom.literal.owner)
                objectLiteralClass(atom.literal)
                visitor.newObject(InternalName(internal))
                visitor.dup()
                emitArray(visitor, atom.literal.captures, context)
                atom.literal.parentArguments.forEach { emitBoxed(visitor, it, context) }
                visitor.invokeSpecial(InternalName(internal), "<init>", MethodDescriptor.void(listOf(Types.Objects) + List(atom.literal.parentArguments.size) { Types.Object }))
            }
            is ExposeLiteralAtom -> {
                val internal = internal(atom.literal.owner)
                exposeLiteralClass(atom.literal)
                visitor.newObject(InternalName(internal))
                visitor.dup()
                emitArray(visitor, atom.literal.captures, context)
                visitor.invokeSpecial(InternalName(internal), "<init>", MethodDescriptor.void(Types.Objects))
            }
            is SelfAtom -> emitSelf(visitor, context)
            is StateGetAtom -> {
                visitor.push(atom.name)
                emitSpan(visitor, atom.span, context.namespace)
                visitor.invokeStatic(Refs.stateGet)
                unboxIfPrimitive(visitor, atom.type)
            }
            is ClosureAtom -> {
                val closureContext = closureClass(atom.closure, context)
                val name = closureContext.className ?: throw JvmBackendException("Missing closure owner (TODO)")
                val self = atom.closure.selfName != null
                visitor.newObject(InternalName(name))
                visitor.dup()
                emitCaptureEnv(visitor, context, closureContext)
                visitor.invokeSpecial(InternalName(name), "<init>", MethodDescriptor.void(Types.Objects))
                if (self) {
                    val temporary = context.temporary()
                    visitor.store(temporary, TypeDescriptor.Object)
                    visitor.load(temporary, TypeDescriptor.Object)
                    visitor.load(temporary, TypeDescriptor.Object)
                    visitor.putField(InternalName(name), "self", closureInterfaceDescriptor(atom.closure.abi))
                    visitor.load(temporary, TypeDescriptor.Object)
                }
            }
            is LazyAtom -> {
                val closureContext = closureClass(atom.closure, context)
                val name = closureContext.className ?: throw JvmBackendException("Missing closure owner (TODO)")
                val temporary = context.temporary()
                visitor.newObject(InternalName(name))
                visitor.dup()
                emitCaptureEnv(visitor, context, closureContext)
                visitor.invokeSpecial(InternalName(name), "<init>", MethodDescriptor.void(Types.Objects))
                visitor.store(temporary, TypeDescriptor.Object)
                visitor.newObject(InternalName("dev/natsu/backend/runtime/LazyValue"))
                visitor.dup()
                visitor.load(temporary, TypeDescriptor.Object)
                visitor.invokeSpecial(InternalName("dev/natsu/backend/runtime/LazyValue"), "<init>", MethodDescriptor.void(Types.NatsuCpsFunction))
            }
            is ForceAtom -> {
                emitBoxed(visitor, atom.value, context)
                visitor.invokeStatic(Refs.forceValue)
                unboxIfPrimitive(visitor, atom.type)
            }
            is TupleAtom -> emitTuple(visitor, atom, context)
            is EnumAtom -> {
                atom.arguments.forEach { emitBoxed(visitor, it, context) }
                val info = enumCase(atom.enumName, atom.tag)
                visitor.invokeStatic(InternalName(internal(info.enumName)), local(info.case.name), methodDescriptor(atom.arguments.size))
            }
            is FieldAtom -> {
                emitBoxed(visitor, atom.receiver, context)
                visitor.checkCastInternal(internal(atom.owner))
                visitor.getField(InternalName(internal(atom.owner)), atom.name, Types.Object)
                unboxIfPrimitive(visitor, atom.type)
            }
            is IndexAtom -> {
                emitBoxed(visitor, atom.receiver, context)
                visitor.checkCastInternal("[Ljava/lang/Object;")
                pushInt(visitor, atom.index)
                visitor.arrayLoad(TypeDescriptor.Object)
                unboxIfPrimitive(visitor, atom.type)
            }
            is PrimAtom -> emitPrim(visitor, atom, context)
            is BoxAtom -> emitBoxed(visitor, atom.value, context)
            is UnboxAtom -> {
                val kind = primitiveKind(atom.type)
                if (kind != null) {
                    emitRaw(visitor, atom.value, kind, context)
                } else {
                    emitBoxed(visitor, atom.value, context)
                }
            }
            is CastAtom -> {
                emitBoxed(visitor, atom.value, context)
                val name = typeName(atom.type)
                if (name != null && (name in classes || name in traits || name in enums)) {
                    visitor.checkCastInternal(internal(name))
                }
            }
        }
    }

    private fun emitVariable(visitor: CodeEmitter, atom: VarAtom, context: Context) {
        val kind = primitiveKind(atom.type)
        val slot = context.primitiveSlots[atom.name]
        if (kind != null && slot != null && context.primitiveKinds[atom.name] == kind && atom.name !in context.boxedNames) {
            emitPrimitiveSlotLoad(visitor, kind, slot)
            return
        }
        loadBoxed(visitor, atom.name, context)
        if (kind != null) emitUnbox(visitor, kind)
    }

    // Loads a variable as a boxed object, boxing the raw slot on demand. The box is never cached: a
    // cached box stored inside a branch would be read by a sibling branch that never stored it.
    private fun loadBoxed(visitor: CodeEmitter, name: String, context: Context) {
        val kind = context.primitiveKinds[name]
        val rawSlot = context.primitiveSlots[name]
        val slot = context.slots[name] ?: throw JvmBackendException("Unknown local '$name' (TODO)")
        if (kind != null && rawSlot != null && name !in context.boxedNames) {
            emitPrimitiveSlotLoad(visitor, kind, rawSlot)
            boxPrimitive(visitor, kind)
            return
        }
        visitor.load(slot, TypeDescriptor.Object)
    }

    private fun emitBoxed(visitor: CodeEmitter, atom: Atom, context: Context) {
        if (atom is VarAtom || atom is BoxAtom) {
            if (atom is VarAtom) {
                loadBoxed(visitor, atom.name, context)
            } else {
                emitAtom(visitor, atom, context)
            }
            return
        }
        if (atom is GlobalAtom || atom is FieldAtom || atom is IndexAtom ||
            atom is StateGetAtom || atom is ForceAtom
        ) {
            emitStoredObject(visitor, atom, context)
            return
        }
        val kind = primitiveKind(atom.type)
        emitAtom(visitor, atom, context)
        if (kind != null) boxPrimitive(visitor, kind)
    }

    private fun emitStoredObject(visitor: CodeEmitter, atom: Atom, context: Context) {
        when (atom) {
            is GlobalAtom -> emitGlobal(visitor, atom)
            is FieldAtom -> {
                emitBoxed(visitor, atom.receiver, context)
                visitor.checkCastInternal(internal(atom.owner))
                visitor.getField(InternalName(internal(atom.owner)), atom.name, Types.Object)
            }
            is IndexAtom -> {
                emitBoxed(visitor, atom.receiver, context)
                visitor.checkCastInternal("[Ljava/lang/Object;")
                pushInt(visitor, atom.index)
                visitor.arrayLoad(TypeDescriptor.Object)
            }
            is StateGetAtom -> {
                visitor.push(atom.name)
                emitSpan(visitor, atom.span, context.namespace)
                visitor.invokeStatic(Refs.stateGet)
            }
            is ForceAtom -> {
                emitBoxed(visitor, atom.value, context)
                visitor.invokeStatic(Refs.forceValue)
            }
            else -> throw JvmBackendException("Atom is not stored as an object (TODO)")
        }
    }

    private fun emitRaw(visitor: CodeEmitter, atom: Atom, kind: PrimitiveKind, context: Context) {
        if (atom is VarAtom) {
            val slot = context.primitiveSlots[atom.name]
            if (slot != null && context.primitiveKinds[atom.name] == kind) {
                emitPrimitiveSlotLoad(visitor, kind, slot)
            } else {
                visitor.load(context.slot(atom.name), TypeDescriptor.Object)
                emitUnbox(visitor, kind)
            }
            return
        }
        if (atom is BoxAtom) {
            emitAtom(visitor, atom, context)
            emitUnbox(visitor, kind)
            return
        }
        if (primitiveKind(atom.type) == kind) {
            emitAtom(visitor, atom, context)
            return
        }
        emitBoxed(visitor, atom, context)
        emitUnbox(visitor, kind)
    }

    private fun emitCondition(visitor: CodeEmitter, atom: Atom, context: Context) {
        if (primitiveKind(atom.type) == PrimitiveKind.BOOLEAN) {
            emitRaw(visitor, atom, PrimitiveKind.BOOLEAN, context)
        } else {
            emitBoxed(visitor, atom, context)
            emitBooleanTest(visitor)
        }
    }

    private fun unboxIfPrimitive(visitor: CodeEmitter, type: Type) {
        val kind = primitiveKind(type) ?: return
        emitUnbox(visitor, kind)
    }

    private fun emitGlobal(visitor: CodeEmitter, atom: GlobalAtom) {
        enumCases[atom.name]?.let { info ->
            if (info.case.fields.isNotEmpty()) throw JvmBackendException("Cannot use '${atom.name}' as a value (TODO)")
            visitor.invokeStatic(InternalName(internal(info.enumName)), local(info.case.name), MethodDescriptor.of(Types.Object))
            return
        }
        val (namespace, name) = JvmNames.split(atom.name)
        if (atom.name !in valueNames) throw JvmBackendException("Unknown value '${atom.name}' (TODO)")
        visitor.getStatic(InternalName(JvmNames.module(namespace)), name, Types.Object)
    }

    private fun emitTuple(visitor: CodeEmitter, atom: TupleAtom, context: Context) {
        pushInt(visitor, atom.elements.size)
        visitor.newArray(TypeDescriptor.Object)
        atom.elements.forEachIndexed { index, element ->
            visitor.dup()
            pushInt(visitor, index)
            emitBoxed(visitor, element, context)
            visitor.arrayStore(TypeDescriptor.Object)
        }
    }

    private fun emitString(visitor: CodeEmitter, atom: StringAtom, context: Context) {
        if (atom.parts.size == 1 && atom.parts[0] is TextPart) {
            visitor.push((atom.parts[0] as TextPart).text)
            return
        }
        visitor.newObject(InternalName("java/lang/StringBuilder"))
        visitor.dup()
        visitor.invokeSpecial(InternalName("java/lang/StringBuilder"), "<init>", MethodDescriptor.VoidNoArgs)
        atom.parts.forEach { part ->
            when (part) {
                is TextPart -> {
                    visitor.push(part.text)
                    visitor.invokeVirtual(InternalName("java/lang/StringBuilder"), "append", MethodDescriptor.of(Types.StringBuilder, Types.String))
                }
                is InterpolationPart -> {
                    emitBoxed(visitor, part.atom, context)
                    visitor.invokeStatic(Refs.render)
                    visitor.invokeVirtual(InternalName("java/lang/StringBuilder"), "append", MethodDescriptor.of(Types.StringBuilder, Types.String))
                }
            }
        }
        visitor.invokeVirtual(InternalName("java/lang/StringBuilder"), "toString", MethodDescriptor.of(Types.String))
    }

    private enum class PrimitiveKind { INT, DOUBLE, BOOLEAN, CHAR, BYTE, SHORT }

    private fun primitiveKind(type: Type): PrimitiveKind? = when (typeName(type)) {
        "Byte", "Short", "Int", "Long" -> PrimitiveKind.INT
        "Double", "Float" -> PrimitiveKind.DOUBLE
        "Bool" -> PrimitiveKind.BOOLEAN
        "Char" -> PrimitiveKind.CHAR
        else -> null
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

    private fun normalizeIntegerConstant(type: Type?, value: Long): Long = when (integerTypeName(type)) {
        "Byte" -> value.toByte().toLong()
        "Short" -> value.toShort().toLong()
        "Int" -> value.toInt().toLong()
        else -> value
    }

    private fun normalizePrimitiveInteger(visitor: CodeEmitter, type: Type?) {
        val method = when (integerTypeName(type)) {
            "Byte" -> "truncateByte"
            "Short" -> "truncateShort"
            "Int" -> "truncateInt"
            else -> return
        }
        visitor.invokeStatic(InternalName(RUNTIME), method, MethodDescriptor.of(Types.Long, Types.Long))
    }

    private fun normalizeBoxedInteger(visitor: CodeEmitter, type: Type?) {
        val method = when (integerTypeName(type)) {
            "Byte" -> "truncateByte"
            "Short" -> "truncateShort"
            "Int" -> "truncateInt"
            else -> return
        }
        emitUnbox(visitor, PrimitiveKind.INT)
        visitor.invokeStatic(InternalName(RUNTIME), method, MethodDescriptor.of(Types.Long, Types.Long))
        boxPrimitive(visitor, PrimitiveKind.INT)
    }

    private fun emitUnbox(visitor: CodeEmitter, kind: PrimitiveKind) {
        when (kind) {
            PrimitiveKind.INT -> {
                visitor.checkCastInternal("java/lang/Long")
                visitor.invokeVirtual(InternalName("java/lang/Long"), "longValue", MethodDescriptor.of(Types.Long))
            }
            PrimitiveKind.DOUBLE -> {
                visitor.checkCastInternal("java/lang/Double")
                visitor.invokeVirtual(InternalName("java/lang/Double"), "doubleValue", MethodDescriptor.of(Types.Double))
            }
            PrimitiveKind.BOOLEAN -> {
                visitor.checkCastInternal("java/lang/Boolean")
                visitor.invokeVirtual(InternalName("java/lang/Boolean"), "booleanValue", MethodDescriptor.of(Types.Boolean))
            }
            PrimitiveKind.CHAR -> {
                visitor.checkCastInternal("java/lang/Character")
                visitor.invokeVirtual(Refs.characterCharValue)
            }
            PrimitiveKind.BYTE -> {
                visitor.checkCastInternal("java/lang/Byte")
                visitor.invokeVirtual(Refs.byteValue)
            }
            PrimitiveKind.SHORT -> {
                visitor.checkCastInternal("java/lang/Short")
                visitor.invokeVirtual(Refs.shortValue)
            }
        }
    }

    private fun emitPrimitiveStore(visitor: CodeEmitter, kind: PrimitiveKind, slot: Int) {
        visitor.store(slot, primitiveType(kind))
    }

    private fun emitPrimitiveSlotLoad(visitor: CodeEmitter, kind: PrimitiveKind, slot: Int) {
        visitor.load(slot, primitiveType(kind))
    }

    private fun preparePrimitiveLocals(visitor: CodeEmitter, term: Term, context: Context) {
        val kinds = linkedMapOf<String, PrimitiveKind>()
        val conflicts = linkedSetOf<String>()
        collectPrimitiveLets(term, kinds, conflicts)
        kinds.keys.removeAll(conflicts)
        kinds.keys.removeAll(context.slots.keys)
        kinds.forEach { (name, kind) ->
            val slot = context.primitiveTemporary(kind)
            when (kind) {
                PrimitiveKind.INT -> visitor.push(0L)
                PrimitiveKind.DOUBLE -> visitor.push(0.0)
                else -> visitor.push(0)
            }
            emitPrimitiveStore(visitor, kind, slot)
            context.primitiveSlots[name] = slot
            context.primitiveKinds[name] = kind
        }
    }

    private fun collectPrimitiveLets(
        term: Term,
        kinds: MutableMap<String, PrimitiveKind>,
        conflicts: MutableSet<String>,
    ) {
        when (term) {
            is LetTerm -> {
                val kind = primitiveKind(term.atom.type)
                if (kind == null) {
                    conflicts.add(term.name)
                } else {
                    val previous = kinds.put(term.name, kind)
                    if (previous != null && previous != kind) conflicts.add(term.name)
                }
                collectPrimitiveLets(term.body, kinds, conflicts)
            }
            is IfTerm -> {
                collectPrimitiveLets(term.thenTerm, kinds, conflicts)
                collectPrimitiveLets(term.elseTerm, kinds, conflicts)
            }
            is MatchTerm -> term.branches.forEach { branch ->
                collectPatternBindings(branch.pattern, conflicts)
                branch.guard?.let { collectPrimitiveLets(it, kinds, conflicts) }
                collectPrimitiveLets(branch.body, kinds, conflicts)
            }
            is HandleTerm -> collectPrimitiveLets(term.body, kinds, conflicts)
            is StateLetTerm -> {
                collectPrimitiveLets(term.initial, kinds, conflicts)
                collectPrimitiveLets(term.body, kinds, conflicts)
            }
            is StateSetTerm -> collectPrimitiveLets(term.continuation, kinds, conflicts)
            is CallTerm -> {
                val continuation = term.continuation
                if (continuation is ContLam) collectPrimitiveLets(continuation.body, kinds, conflicts)
            }
            else -> Unit
        }
    }

    private fun collectPatternBindings(pattern: PatternTerm?, conflicts: MutableSet<String>) {
        when (pattern) {
            null -> Unit
            is VariablePatternTerm -> conflicts.add(pattern.name)
            is TuplePatternTerm -> pattern.elements.forEach { collectPatternBindings(it, conflicts) }
            is ConstructorPatternTerm -> pattern.arguments.forEach { collectPatternBindings(it, conflicts) }
            is OrPatternTerm -> pattern.alternatives.forEach { collectPatternBindings(it, conflicts) }
            is LiteralPatternTerm -> Unit
            is WildcardPatternTerm -> Unit
        }
    }

    private fun bindPrimitiveParameters(visitor: CodeEmitter, params: List<CpsParam>, context: Context) {
        params.forEach { parameter ->
            if (parameter.byName) return@forEach
            val kind = primitiveKind(parameter.type) ?: return@forEach
            val slot = context.primitiveTemporary(kind)
            visitor.load(context.slot(parameter.name), TypeDescriptor.Object)
            emitUnbox(visitor, kind)
            emitPrimitiveStore(visitor, kind, slot)
            context.primitiveSlots[parameter.name] = slot
            context.primitiveKinds[parameter.name] = kind
            context.boxedNames.add(parameter.name)
        }
    }

    private fun bindDirectParameters(visitor: CodeEmitter, params: List<CpsParam>, context: Context) {
        var slot = if (context.instance) 1 else 0
        params.forEach { parameter ->
            val kind = if (parameter.byName) null else primitiveKind(parameter.type)
            context.slots[parameter.name] = slot
            if (kind == null) {
                slot += 1
            } else {
                context.primitiveSlots[parameter.name] = slot
                context.primitiveKinds[parameter.name] = kind
                slot += primitiveWords(kind)
            }
        }
        context.nextSlot = slot
        params.forEach { parameter ->
            if (parameter.byName) return@forEach
            val kind = context.primitiveKinds[parameter.name] ?: return@forEach
            val objectSlot = context.temporary()
            emitPrimitiveSlotLoad(visitor, kind, context.primitiveSlots.getValue(parameter.name))
            boxPrimitive(visitor, kind)
            visitor.store(objectSlot, TypeDescriptor.Object)
            context.slots[parameter.name] = objectSlot
            context.boxedNames.add(parameter.name)
        }
    }

    private fun primitiveWords(kind: PrimitiveKind): Int = when (kind) {
        PrimitiveKind.INT, PrimitiveKind.DOUBLE -> 2
        PrimitiveKind.BOOLEAN, PrimitiveKind.CHAR, PrimitiveKind.BYTE, PrimitiveKind.SHORT -> 1
    }

    private fun directDescriptor(params: List<CpsParam>, resultType: Type): MethodDescriptor =
        MethodDescriptor.of(typeDescriptor(resultType), params.map { parameterDescriptor(it) })

    private fun parameterDescriptor(parameter: CpsParam): TypeDescriptor =
        if (parameter.byName) Types.Object else typeDescriptor(parameter.type)

    private fun typeDescriptor(type: Type): TypeDescriptor = when (val kind = primitiveKind(type)) {
        PrimitiveKind.INT -> Types.Long
        PrimitiveKind.DOUBLE -> Types.Double
        PrimitiveKind.BOOLEAN -> Types.Boolean
        PrimitiveKind.CHAR -> Types.Char
        PrimitiveKind.BYTE -> Types.Byte
        PrimitiveKind.SHORT -> Types.Short
        null -> Types.Object
    }

    private fun emitPrimitiveLoad(visitor: CodeEmitter, atom: Atom, kind: PrimitiveKind, context: Context) =
        emitRaw(visitor, atom, kind, context)

    private fun boxPrimitive(visitor: CodeEmitter, kind: PrimitiveKind) {
        when (kind) {
            PrimitiveKind.INT -> visitor.invokeStatic(InternalName("java/lang/Long"), "valueOf", MethodDescriptor.of(Types.BoxedLong, Types.Long))
            PrimitiveKind.DOUBLE -> visitor.invokeStatic(InternalName("java/lang/Double"), "valueOf", MethodDescriptor.of(Types.BoxedDouble, Types.Double))
            PrimitiveKind.BOOLEAN -> visitor.invokeStatic(InternalName("java/lang/Boolean"), "valueOf", MethodDescriptor.of(Types.BoxedBoolean, Types.Boolean))
            PrimitiveKind.CHAR -> visitor.invokeStatic(Refs.characterValueOf)
            PrimitiveKind.BYTE -> visitor.invokeStatic(Refs.byteValueOf)
            PrimitiveKind.SHORT -> visitor.invokeStatic(Refs.shortValueOf)
        }
    }

    private fun emitBooleanJump(visitor: CodeEmitter, condition: Condition) {
        val isTrue = Label()
        val end = Label()
        visitor.jumpIf(condition, isTrue)
        visitor.push(0)
        visitor.goto(end)
        visitor.markLabel(isTrue)
        visitor.push(1)
        visitor.markLabel(end)
    }

    private fun compareCondition(operator: BinaryOperator): Condition = when (operator) {
        BinaryOperator.EQUAL -> Condition.EqZero
        BinaryOperator.NOT_EQUAL -> Condition.NeZero
        BinaryOperator.LESS -> Condition.LtZero
        BinaryOperator.LESS_EQUAL -> Condition.LeZero
        BinaryOperator.GREATER -> Condition.GtZero
        BinaryOperator.GREATER_EQUAL -> Condition.GeZero
        else -> throw IllegalArgumentException("not a comparison")
    }

    private fun emitPrimitiveBinary(visitor: CodeEmitter, atom: PrimAtom, context: Context): Boolean {
        val operator = (atom.operator as? BinaryOperatorPrim)?.operator ?: return false
        if (atom.arguments.size != 2) return false
        val left = atom.arguments[0]
        val right = atom.arguments[1]
        val kind = primitiveKind(left.type) ?: return false
        if (primitiveKind(right.type) != kind) {
            return false
        }
        if (kind == PrimitiveKind.CHAR || kind == PrimitiveKind.BYTE || kind == PrimitiveKind.SHORT) {
            return false
        }
        if (operator == BinaryOperator.DIVIDE || operator == BinaryOperator.REMAINDER) {
            return false
        }
        val comparison = operator in setOf(
            BinaryOperator.EQUAL,
            BinaryOperator.NOT_EQUAL,
            BinaryOperator.LESS,
            BinaryOperator.LESS_EQUAL,
            BinaryOperator.GREATER,
            BinaryOperator.GREATER_EQUAL,
        )
        if (comparison && typeName(atom.type) != "Bool") return false
        if (!comparison && primitiveKind(atom.type) != kind) return false
        if (kind == PrimitiveKind.BOOLEAN && !comparison &&
            operator != BinaryOperator.AND &&
            operator != BinaryOperator.OR
        ) {
            return false
        }
        if (kind != PrimitiveKind.BOOLEAN &&
            (operator == BinaryOperator.AND || operator == BinaryOperator.OR)
        ) {
            return false
        }

        emitPrimitiveLoad(visitor, left, kind, context)
        emitPrimitiveLoad(visitor, right, kind, context)
        when (kind) {
            PrimitiveKind.INT -> {
                when {
                    comparison -> {
                        visitor.compareLong()
                        emitBooleanJump(visitor, compareCondition(operator))
                    }
                    operator == BinaryOperator.ADD -> visitor.add(TypeDescriptor.Long)
                    operator == BinaryOperator.SUBTRACT -> visitor.sub(TypeDescriptor.Long)
                    operator == BinaryOperator.MULTIPLY -> visitor.mul(TypeDescriptor.Long)
                    operator == BinaryOperator.BIT_AND -> visitor.bitAnd(TypeDescriptor.Long)
                    operator == BinaryOperator.BIT_OR -> visitor.bitOr(TypeDescriptor.Long)
                    else -> return false
                }
            }
            PrimitiveKind.DOUBLE -> {
                when {
                    comparison -> {
                        visitor.compareDouble(true)
                        emitBooleanJump(visitor, compareCondition(operator))
                    }
                    operator == BinaryOperator.ADD -> visitor.add(TypeDescriptor.Double)
                    operator == BinaryOperator.SUBTRACT -> visitor.sub(TypeDescriptor.Double)
                    operator == BinaryOperator.MULTIPLY -> visitor.mul(TypeDescriptor.Double)
                    else -> return false
                }
            }
            PrimitiveKind.BOOLEAN -> {
                when (operator) {
                    BinaryOperator.EQUAL -> emitBooleanJump(visitor, Condition.IntEq)
                    BinaryOperator.NOT_EQUAL -> emitBooleanJump(visitor, Condition.IntNe)
                    BinaryOperator.AND -> visitor.bitAnd(TypeDescriptor.Int)
                    BinaryOperator.OR -> visitor.bitOr(TypeDescriptor.Int)
                    else -> return false
                }
            }
            else -> return false
        }
        normalizePrimitiveInteger(visitor, atom.type)
        return true
    }

    private fun emitPrimitiveUnary(visitor: CodeEmitter, atom: PrimAtom, context: Context): Boolean {
        val operator = (atom.operator as? UnaryOperatorPrim)?.operator ?: return false
        if (atom.arguments.size != 1) return false
        val value = atom.arguments[0]
        val kind = primitiveKind(value.type) ?: return false
        if (kind == PrimitiveKind.CHAR || kind == PrimitiveKind.BYTE || kind == PrimitiveKind.SHORT) return false
        when (operator) {
            UnaryOperator.NEGATE -> {
                if (kind == PrimitiveKind.BOOLEAN || primitiveKind(atom.type) != kind) return false
                emitPrimitiveLoad(visitor, value, kind, context)
                if (kind == PrimitiveKind.INT) visitor.neg(TypeDescriptor.Long) else visitor.neg(TypeDescriptor.Double)
            }
            UnaryOperator.NOT -> {
                if (kind != PrimitiveKind.BOOLEAN) return false
                emitPrimitiveLoad(visitor, value, kind, context)
                visitor.push(1)
                visitor.bitXor(TypeDescriptor.Int)
            }
            else -> return false
        }
        normalizePrimitiveInteger(visitor, atom.type)
        return true
    }

    private fun emitPrim(visitor: CodeEmitter, atom: PrimAtom, context: Context) {
        if (emitPrimitiveBinary(visitor, atom, context)) return
        if (emitPrimitiveUnary(visitor, atom, context)) return
        val method = when (val operator = atom.operator) {
            is BinaryOperatorPrim -> when (operator.operator) {
                BinaryOperator.ADD -> "add"
                BinaryOperator.SUBTRACT -> "subtract"
                BinaryOperator.MULTIPLY -> "multiply"
                BinaryOperator.DIVIDE -> "divide"
                BinaryOperator.REMAINDER -> "remainder"
                BinaryOperator.BIT_AND -> "bitAnd"
                BinaryOperator.BIT_OR -> "bitOr"
                BinaryOperator.AND -> "and"
                BinaryOperator.OR -> "or"
                BinaryOperator.EQUAL -> "equal"
                BinaryOperator.NOT_EQUAL -> "notEqual"
                BinaryOperator.LESS -> "less"
                BinaryOperator.LESS_EQUAL -> "lessEqual"
                BinaryOperator.GREATER -> "greater"
                BinaryOperator.GREATER_EQUAL -> "greaterEqual"
            }
            is UnaryOperatorPrim -> when (operator.operator) {
                UnaryOperator.NOT -> "not"
                UnaryOperator.NEGATE -> "negate"
                UnaryOperator.POSITIVE -> "positive"
            }
        }
        atom.arguments.forEach { emitBoxed(visitor, it, context) }
        visitor.invokeStatic(InternalName(RUNTIME), method, methodDescriptor(atom.arguments.size))
        unboxIfPrimitive(visitor, atom.type)
        normalizePrimitiveInteger(visitor, atom.type)
    }

    private fun emitBooleanTest(visitor: CodeEmitter) {
        visitor.checkCastInternal("java/lang/Boolean")
        visitor.invokeVirtual(InternalName("java/lang/Boolean"), "booleanValue", MethodDescriptor.of(Types.Boolean))
    }

    private fun pushLong(visitor: CodeEmitter, value: Long) {
        visitor.push(value)
    }

    private fun emitSpan(visitor: CodeEmitter, span: Span?, module: String?) {
        if (module == null) visitor.pushNull() else visitor.push(module)
        pushInt(visitor, span?.start ?: 0)
        pushInt(visitor, span?.end ?: 0)
    }

    private fun pushInt(visitor: CodeEmitter, value: Int) {
        visitor.push(value)
    }

    private fun typeName(type: Type): String? = when (val pruned = TypeOps.prune(type)) {
        is TConst -> pruned.name
        is TApp -> (pruned.const as? TConst)?.name
        else -> null
    }

    private fun methodDescriptor(parameters: Int): MethodDescriptor =
        MethodDescriptor.of(Types.Object, List(parameters) { Types.Object })

    private fun constructorDescriptor(parameters: Int): MethodDescriptor =
        MethodDescriptor.void(List(parameters) { Types.Object })
}

private object Types {
    val Void: TypeDescriptor = TypeDescriptor.Void
    val Object: TypeDescriptor = TypeDescriptor.Object
    val String: TypeDescriptor = TypeDescriptor.String
    val Boolean: TypeDescriptor = TypeDescriptor.Boolean
    val Int: TypeDescriptor = TypeDescriptor.Int
    val Long: TypeDescriptor = TypeDescriptor.Long
    val Double: TypeDescriptor = TypeDescriptor.Double
    val Char: TypeDescriptor = TypeDescriptor.Char
    val Byte: TypeDescriptor = TypeDescriptor.Byte
    val Short: TypeDescriptor = TypeDescriptor.Short
    val Objects: TypeDescriptor = TypeDescriptor.Object.arrayOf()
    val Strings: TypeDescriptor = TypeDescriptor.String.arrayOf()
    val Map: TypeDescriptor = TypeDescriptor("Ljava/util/Map;")
    val BoxedBoolean: TypeDescriptor = TypeDescriptor("Ljava/lang/Boolean;")
    val BoxedLong: TypeDescriptor = TypeDescriptor("Ljava/lang/Long;")
    val BoxedDouble: TypeDescriptor = TypeDescriptor("Ljava/lang/Double;")
    val BoxedByte: TypeDescriptor = TypeDescriptor("Ljava/lang/Byte;")
    val BoxedShort: TypeDescriptor = TypeDescriptor("Ljava/lang/Short;")
    val BoxedCharacter: TypeDescriptor = TypeDescriptor("Ljava/lang/Character;")
    val StringBuilder: TypeDescriptor = TypeDescriptor("Ljava/lang/StringBuilder;")
    val Step: TypeDescriptor = TypeDescriptor("Ldev/natsu/backend/runtime/Step;")
    val Cont: TypeDescriptor = TypeDescriptor("Ldev/natsu/backend/runtime/Cont;")
    val Frame: TypeDescriptor = TypeDescriptor("Ldev/natsu/backend/runtime/HandlerFrame;")
    val Thunk: TypeDescriptor = TypeDescriptor("Ldev/natsu/backend/runtime/Thunk;")
    val ActionBody: TypeDescriptor = TypeDescriptor("Ldev/natsu/backend/runtime/ActionBody;")
    val NatsuFunction: TypeDescriptor = TypeDescriptor("Ldev/natsu/backend/runtime/NatsuFunction;")
    val NatsuCpsFunction: TypeDescriptor = TypeDescriptor("Ldev/natsu/backend/runtime/NatsuCpsFunction;")
}

private object Refs {
    private fun runtime(name: String, descriptor: MethodDescriptor): MethodRef =
        MethodRef(InternalName("dev/natsu/backend/runtime/NatsuRuntime"), name, descriptor)

    val run: MethodRef = runtime("run", MethodDescriptor.of(Types.Object, Types.Step))
    val runHandle: MethodRef = runtime("runHandle", MethodDescriptor.of(Types.Object, Types.Frame, Types.ActionBody))
    val handle: MethodRef = runtime("handle", MethodDescriptor.of(Types.Step, Types.Frame, Types.ActionBody))
    val call: MethodRef = runtime("call", MethodDescriptor.of(Types.Step, Types.Cont, Types.Object))
    val perform: MethodRef = runtime(
        "perform",
        MethodDescriptor.of(
            Types.Step,
            listOf(Types.String, Types.Objects, Types.Cont, Types.String, Types.Int, Types.Int),
        ),
    )
    val resume: MethodRef = runtime("resume", MethodDescriptor.of(Types.Step, Types.Frame, Types.Cont, Types.Cont, Types.Object))
    val stateGet: MethodRef = runtime("stateGet", MethodDescriptor.of(Types.Object, Types.String, Types.String, Types.Int, Types.Int))
    val stateSet: MethodRef = runtime(
        "stateSet",
        MethodDescriptor.of(
            Types.Void,
            listOf(Types.String, Types.Object, Types.String, Types.Int, Types.Int),
        ),
    )
    val statePush: MethodRef = runtime("statePush", MethodDescriptor.void(Types.String, Types.Object))
    val statePop: MethodRef = runtime("statePop", MethodDescriptor.void(Types.String))
    val currentHandlers: MethodRef = runtime("currentHandlers", MethodDescriptor.of(Types.Frame))
    val forceValue: MethodRef = runtime("forceValue", MethodDescriptor.of(Types.Object, Types.Object))
    val noMatch: MethodRef = runtime("noMatch", MethodDescriptor.of(Types.Object, Types.String, Types.Int, Types.Int))
    val noMatchStep: MethodRef = runtime("noMatchStep", MethodDescriptor.of(Types.Step, Types.String, Types.Int, Types.Int))
    val moreThunk: MethodRef = runtime("moreThunk", MethodDescriptor.of(Types.Step, Types.Thunk))
    val equal: MethodRef = runtime("equal", MethodDescriptor.of(Types.Object, Types.Object, Types.Object))
    val valuesEqual: MethodRef = runtime("valuesEqual", MethodDescriptor.of(Types.Boolean, Types.Object, Types.Object))
    val render: MethodRef = runtime("render", MethodDescriptor.of(Types.String, Types.Object))

    val contInit: MethodRef = MethodRef(InternalName("dev/natsu/backend/runtime/Cont"), "<init>", MethodDescriptor.void(Types.Frame, Types.Cont))
    val contNext: FieldRef = FieldRef(InternalName("dev/natsu/backend/runtime/Cont"), "next", Types.Cont)
    val doneContInit: MethodRef = MethodRef(InternalName("dev/natsu/backend/runtime/DoneCont"), "<init>", MethodDescriptor.VoidNoArgs)
    val frameInit: MethodRef = MethodRef(
        InternalName("dev/natsu/backend/runtime/HandlerFrame"),
        "<init>",
        MethodDescriptor.void(Types.Map, Types.Frame, Types.Cont, Types.Boolean),
    )
    val handlerExitInit: MethodRef = MethodRef(
        InternalName("dev/natsu/backend/runtime/HandlerExit"),
        "<init>",
        MethodDescriptor.void(Types.Frame),
    )
    val stateExitInit: MethodRef = MethodRef(
        InternalName("dev/natsu/backend/runtime/StateExitCont"),
        "<init>",
        MethodDescriptor.void(Types.String, Types.Frame, Types.Cont),
    )
    val throwInit: MethodRef = MethodRef(
        InternalName("dev/natsu/backend/runtime/NatsuThrow"),
        "<init>",
        MethodDescriptor.void(Types.Object, Types.String, Types.Int, Types.Int),
    )
    val lazyInit: MethodRef = MethodRef(
        InternalName("dev/natsu/backend/runtime/LazyValue"),
        "<init>",
        MethodDescriptor.void(Types.NatsuCpsFunction),
    )

    val cpsFunctionInvoke: MethodRef = MethodRef(
        InternalName("dev/natsu/backend/runtime/NatsuCpsFunction"),
        "invoke",
        MethodDescriptor.of(Types.Step, Types.Objects, Types.Cont),
        isInterface = true,
    )
    val functionInvoke: MethodRef = MethodRef(
        InternalName("dev/natsu/backend/runtime/NatsuFunction"),
        "invoke",
        MethodDescriptor.of(Types.Object, Types.Objects),
        isInterface = true,
    )

    val stringBuilderInit: MethodRef = MethodRef(
        InternalName("java/lang/StringBuilder"),
        "<init>",
        MethodDescriptor.VoidNoArgs,
    )
    val stringBuilderAppend: MethodRef = MethodRef(
        InternalName("java/lang/StringBuilder"),
        "append",
        MethodDescriptor.of(Types.StringBuilder, Types.String),
    )
    val stringBuilderToString: MethodRef = MethodRef(
        InternalName("java/lang/StringBuilder"),
        "toString",
        MethodDescriptor.of(Types.String),
    )
    val booleanValueOf: MethodRef = MethodRef(
        InternalName("java/lang/Boolean"),
        "valueOf",
        MethodDescriptor.of(Types.BoxedBoolean, Types.Boolean),
    )
    val booleanValue: MethodRef = MethodRef(
        InternalName("java/lang/Boolean"),
        "booleanValue",
        MethodDescriptor.of(Types.Boolean),
    )
    val longValueOf: MethodRef = MethodRef(
        InternalName("java/lang/Long"),
        "valueOf",
        MethodDescriptor.of(Types.BoxedLong, Types.Long),
    )
    val longValue: MethodRef = MethodRef(
        InternalName("java/lang/Long"),
        "longValue",
        MethodDescriptor.of(Types.Long),
    )
    val doubleValueOf: MethodRef = MethodRef(
        InternalName("java/lang/Double"),
        "valueOf",
        MethodDescriptor.of(Types.BoxedDouble, Types.Double),
    )
    val doubleValue: MethodRef = MethodRef(
        InternalName("java/lang/Double"),
        "doubleValue",
        MethodDescriptor.of(Types.Double),
    )
    val characterValueOf: MethodRef = MethodRef(
        InternalName("java/lang/Character"),
        "valueOf",
        MethodDescriptor.of(Types.BoxedCharacter, Types.Char),
    )
    val characterCharValue: MethodRef = MethodRef(
        InternalName("java/lang/Character"),
        "charValue",
        MethodDescriptor.of(Types.Char),
    )
    val byteValueOf: MethodRef = MethodRef(
        InternalName("java/lang/Byte"),
        "valueOf",
        MethodDescriptor.of(Types.BoxedByte, Types.Byte),
    )
    val byteValue: MethodRef = MethodRef(
        InternalName("java/lang/Byte"),
        "byteValue",
        MethodDescriptor.of(Types.Byte),
    )
    val shortValueOf: MethodRef = MethodRef(
        InternalName("java/lang/Short"),
        "valueOf",
        MethodDescriptor.of(Types.BoxedShort, Types.Short),
    )
    val shortValue: MethodRef = MethodRef(
        InternalName("java/lang/Short"),
        "shortValue",
        MethodDescriptor.of(Types.Short),
    )
    val linkedHashMapInit: MethodRef = MethodRef(
        InternalName("java/util/LinkedHashMap"),
        "<init>",
        MethodDescriptor.VoidNoArgs,
    )
}
