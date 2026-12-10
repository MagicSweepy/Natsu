package dev.natsu.backend

import dev.natsu.backend.ir.Abi
import dev.natsu.backend.ir.Atom
import dev.natsu.backend.ir.BinaryOperatorPrim
import dev.natsu.backend.ir.BoolAtom
import dev.natsu.backend.ir.BoxAtom
import dev.natsu.backend.ir.BuiltinCall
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
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes.AALOAD
import org.objectweb.asm.Opcodes.AASTORE
import org.objectweb.asm.Opcodes.ACC_ABSTRACT
import org.objectweb.asm.Opcodes.ACC_FINAL
import org.objectweb.asm.Opcodes.ACC_INTERFACE
import org.objectweb.asm.Opcodes.ACC_PRIVATE
import org.objectweb.asm.Opcodes.ACC_PUBLIC
import org.objectweb.asm.Opcodes.ACC_STATIC
import org.objectweb.asm.Opcodes.ACC_SUPER
import org.objectweb.asm.Opcodes.ACONST_NULL
import org.objectweb.asm.Opcodes.ALOAD
import org.objectweb.asm.Opcodes.ANEWARRAY
import org.objectweb.asm.Opcodes.ARETURN
import org.objectweb.asm.Opcodes.ARRAYLENGTH
import org.objectweb.asm.Opcodes.ASTORE
import org.objectweb.asm.Opcodes.ATHROW
import org.objectweb.asm.Opcodes.CHECKCAST
import org.objectweb.asm.Opcodes.DUP
import org.objectweb.asm.Opcodes.GETFIELD
import org.objectweb.asm.Opcodes.GETSTATIC
import org.objectweb.asm.Opcodes.GOTO
import org.objectweb.asm.Opcodes.ICONST_0
import org.objectweb.asm.Opcodes.ICONST_1
import org.objectweb.asm.Opcodes.ICONST_M1
import org.objectweb.asm.Opcodes.IFEQ
import org.objectweb.asm.Opcodes.IFGE
import org.objectweb.asm.Opcodes.IFGT
import org.objectweb.asm.Opcodes.IFLE
import org.objectweb.asm.Opcodes.IFLT
import org.objectweb.asm.Opcodes.IFNE
import org.objectweb.asm.Opcodes.IF_ACMPEQ
import org.objectweb.asm.Opcodes.IF_ICMPEQ
import org.objectweb.asm.Opcodes.IF_ICMPNE
import org.objectweb.asm.Opcodes.IAND
import org.objectweb.asm.Opcodes.IOR
import org.objectweb.asm.Opcodes.IXOR
import org.objectweb.asm.Opcodes.LADD
import org.objectweb.asm.Opcodes.LAND
import org.objectweb.asm.Opcodes.LCMP
import org.objectweb.asm.Opcodes.LMUL
import org.objectweb.asm.Opcodes.LNEG
import org.objectweb.asm.Opcodes.LOR
import org.objectweb.asm.Opcodes.LSUB
import org.objectweb.asm.Opcodes.DADD
import org.objectweb.asm.Opcodes.DCMPG
import org.objectweb.asm.Opcodes.DMUL
import org.objectweb.asm.Opcodes.DNEG
import org.objectweb.asm.Opcodes.DSUB
import org.objectweb.asm.Opcodes.DCONST_0
import org.objectweb.asm.Opcodes.DLOAD
import org.objectweb.asm.Opcodes.DRETURN
import org.objectweb.asm.Opcodes.DSTORE
import org.objectweb.asm.Opcodes.LLOAD
import org.objectweb.asm.Opcodes.LRETURN
import org.objectweb.asm.Opcodes.LSTORE
import org.objectweb.asm.Opcodes.ISTORE
import org.objectweb.asm.Opcodes.ILOAD
import org.objectweb.asm.Opcodes.INSTANCEOF
import org.objectweb.asm.Opcodes.INVOKEINTERFACE
import org.objectweb.asm.Opcodes.INVOKESPECIAL
import org.objectweb.asm.Opcodes.INVOKESTATIC
import org.objectweb.asm.Opcodes.INVOKEVIRTUAL
import org.objectweb.asm.Opcodes.IRETURN
import org.objectweb.asm.Opcodes.LCONST_0
import org.objectweb.asm.Opcodes.LCONST_1
import org.objectweb.asm.Opcodes.NEW
import org.objectweb.asm.Opcodes.POP
import org.objectweb.asm.Opcodes.PUTFIELD
import org.objectweb.asm.Opcodes.PUTSTATIC
import org.objectweb.asm.Opcodes.RETURN
import org.objectweb.asm.Opcodes.V1_8

class JvmCodegen(private val program: CpsProgram) {
    private data class CaseInfo(val enumName: String, val tag: Int, val case: CpsEnumCase)

    private data class ModuleDecl(val namespace: String,
                                  val functions: List<CpsFunction>,
                                  val values: List<CpsValue>)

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
        const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
        const val RUNTIME = "dev/natsu/backend/runtime/NatsuRuntime"
        const val STEP = "dev/natsu/backend/runtime/Step"
        const val STEP_DESCRIPTOR = "Ldev/natsu/backend/runtime/Step;"
        const val CONT = "dev/natsu/backend/runtime/Cont"
        const val CONT_DESCRIPTOR = "Ldev/natsu/backend/runtime/Cont;"
        const val FRAME = "dev/natsu/backend/runtime/HandlerFrame"
        const val FRAME_DESCRIPTOR = "Ldev/natsu/backend/runtime/HandlerFrame;"
        const val ACTION = "dev/natsu/backend/runtime/ActionBody"
        const val CLAUSE = "dev/natsu/backend/runtime/HandlerClause"
        const val THROW = "dev/natsu/backend/runtime/NatsuThrow"
        const val DONE_CONT = "dev/natsu/backend/runtime/DoneCont"
        const val NATSU_FUNCTION = "dev/natsu/backend/runtime/NatsuFunction"
        const val NATSU_CPS_FUNCTION = "dev/natsu/backend/runtime/NatsuCpsFunction"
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
            is ReturnTerm   -> walkAtom(term.atom)
            is LetTerm      -> { walkAtom(term.atom); walkTerm(term.body) }
            is IfTerm       -> { walkAtom(term.condition); walkTerm(term.thenTerm); walkTerm(term.elseTerm) }
            is MatchTerm    -> {
                walkAtom(term.scrutinee)
                term.branches.forEach { branch ->
                    branch.guard?.let { walkTerm(it) }
                    walkTerm(branch.body)
                }
            }
            is CallTerm     -> { walkTarget(term.target); term.arguments.forEach { walkAtom(it) }; walkCont(term.continuation) }
            is PerformTerm  -> { term.arguments.forEach { walkAtom(it) }; walkCont(term.continuation) }
            is ResumeTerm   -> { walkAtom(term.argument); walkCont(term.continuation) }
            is HandleTerm   -> {
                walkTerm(term.action)
                term.clauses.forEach { walkTerm(it.body) }
                walkTerm(term.body)
            }
            is ThrowTerm    -> walkAtom(term.value)
            is StateLetTerm -> { walkTerm(term.initial); walkTerm(term.body) }
            is StateSetTerm -> { walkAtom(term.value); walkTerm(term.continuation) }
        }
    }

    private fun walkCont(continuation: Cont) {
        if (continuation is ContLam) walkTerm(continuation.body)
    }

    private fun walkTarget(target: CallTarget) {
        when (target) {
            is MethodCall        -> walkAtom(target.receiver)
            is FunctionCall      -> walkAtom(target.callee)
            is ExposeLiteralCall -> registerExposeLiteral(target.literal)
            else                 -> Unit
        }
    }

    private fun walkAtom(atom: Atom) {
        when (atom) {
            is PrimAtom          -> atom.arguments.forEach { walkAtom(it) }
            is TupleAtom         -> atom.elements.forEach { walkAtom(it) }
            is EnumAtom          -> atom.arguments.forEach { walkAtom(it) }
            is FieldAtom         -> walkAtom(atom.receiver)
            is IndexAtom         -> walkAtom(atom.receiver)
            is ForceAtom         -> walkAtom(atom.value)
            is BoxAtom           -> walkAtom(atom.value)
            is UnboxAtom         -> walkAtom(atom.value)
            is CastAtom          -> walkAtom(atom.value)
            is StringAtom        -> atom.parts.forEach { part -> if (part is InterpolationPart) walkAtom(part.atom) }
            is ClosureAtom       -> walkTerm(atom.closure.body)
            is LazyAtom          -> walkTerm(atom.closure.body)
            is ObjectLiteralAtom -> registerObjectLiteral(atom.literal)
            is ExposeLiteralAtom -> registerExposeLiteral(atom.literal)
            else                 -> Unit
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
        return null
    }

    private fun isErased(owner: String, name: String): Boolean {
        val key = resolvedMethodKey(owner, name) ?: return false
        return key in erasedMethods
    }

    private fun callDescriptor(owner: String,
                               name: String,
                               signature: CpsMethodSignature?,
                               arity: Int): String {
        if (signature == null) return methodDescriptor(arity)
        return if (isErased(owner, name)) methodDescriptor(signature.params.size)
               else directDescriptor(signature.params, signature.resultType)
    }

    private fun methodDescriptorFor(owner: String, method: CpsMethod): String {
        if (method.abi == Abi.CPS) return cpsMethodDescriptor(method.params.size)
        val key = methodKey(owner, method.name)
        return if (key in erasedMethods) methodDescriptor(method.params.size)
               else directDescriptor(method.params, method.resultType)
    }

    private fun methodSignature(owner: String, name: String): CpsMethodSignature? {
        methodSignatures[methodKey(owner, name)]?.let { return it }
        var current = classes[owner]?.parent?.name ?: objectDeclaration(owner)?.parent?.name
        while (current != null) {
            methodSignatures[methodKey(current, name)]?.let { return it }
            current = classes[current]?.parent?.name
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
        traits[owner]?.methods?.firstOrNull { it.name == name }?.let { return it.abi }
        enums[owner]?.methods?.firstOrNull { it.name == name }?.let { return it.abi }
        return Abi.DIRECT
    }

    private fun moduleDeclarations(): List<ModuleDecl> {
        val declarations = linkedMapOf<String, ModuleDecl>()
        fun add(namespace: String) {
            declarations.getOrPut(namespace) {
                ModuleDecl(namespace,
                           program.functions.filter { JvmNames.split(it.name).first == namespace },
                           program.values.filter { JvmNames.split(it.name).first == namespace })
            }
        }
        program.functions.forEach { add(JvmNames.split(it.name).first) }
        program.values.forEach { add(JvmNames.split(it.name).first) }
        return declarations.values.toList()
    }

    private fun internal(qualified: String): String = JvmNames.type(qualified)

    private fun local(qualified: String): String = JvmNames.split(qualified).second

    private fun namespace(qualified: String): String = JvmNames.split(qualified).first

    private fun writer(): ClassWriter = object : ClassWriter(COMPUTE_FRAMES or COMPUTE_MAXS) {
        override fun getCommonSuperClass(type1: String, type2: String): String = OBJECT
    }

    private fun classBytes(declaration: CpsClass): ByteArray {
        val internal = internal(declaration.name)
        val superName = declaration.parent?.let { internal(it.name) } ?: OBJECT
        val writer = writer()
        val flags = ACC_PUBLIC or ACC_SUPER or (if (declaration.abstractMethods.isNotEmpty()) ACC_ABSTRACT else 0)
        writer.visit(V1_8, flags, internal, null, superName, declaration.traits.map { internal(it) }.toTypedArray())
        declaration.fields.forEach { field ->
            writer.visitField(ACC_PUBLIC, field.name, OBJECT_DESCRIPTOR, null, null).visitEnd()
        }
        declaration.constructorFields.forEach { field ->
            writer.visitField(ACC_PUBLIC, field.name, OBJECT_DESCRIPTOR, null, null).visitEnd()
        }
        emitConstructor(writer, declaration)
        declaration.methods.forEach { method ->
            val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = 1)
            instanceMethod(writer, method, context)
        }
        declaration.abstractMethods.forEach { signature -> abstractMethod(writer, declaration.name, signature) }
        if (declaration.methods.none { it.name == "toString" }) classToString(writer, declaration.name)
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun classToString(writer: ClassWriter, name: String) {
        val visitor = writer.visitMethod(ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null)
        visitor.visitCode()
        visitor.visitLdcInsn("<" + JvmNames.split(name).second + ">")
        visitor.visitInsn(ARETURN)
        visitor.visitMaxs(0, 0)
        visitor.visitEnd()
    }

    private fun abstractMethod(writer: ClassWriter, owner: String, signature: CpsMethodSignature) {
        val descriptor = if (signature.abi == Abi.CPS) cpsMethodDescriptor(signature.params.size)
                         else if (methodKey(owner, signature.name) in erasedMethods) methodDescriptor(signature.params.size)
                         else directDescriptor(signature.params, signature.resultType)
        writer.visitMethod(ACC_PUBLIC or ACC_ABSTRACT, signature.name, descriptor, null, null).visitEnd()
    }

    private fun emitConstructor(writer: ClassWriter, declaration: CpsClass) {
        val parameters = declaration.params.size
        val visitor = writer.visitMethod(ACC_PUBLIC, "<init>", constructorDescriptor(parameters), null, null)
        visitor.visitCode()
        visitor.visitVarInsn(ALOAD, 0)
        val parent = declaration.parent
        if (parent != null) {
            val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = parameters + 1)
            context.bindParameters(declaration.params)
            parent.arguments.forEach { emitTerm(visitor, it, context, valueMode = true) }
            visitor.visitMethodInsn(INVOKESPECIAL, internal(parent.name), "<init>", constructorDescriptor(parent.arguments.size), false)
        } else {
            visitor.visitMethodInsn(INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        }
        val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = parameters + 1)
        context.bindParameters(declaration.params)
        declaration.params.forEachIndexed { index, parameter ->
            if (declaration.constructorFields.any { it.name == parameter.name }) {
                visitor.visitVarInsn(ALOAD, 0)
                visitor.visitVarInsn(ALOAD, index + 1)
                visitor.visitFieldInsn(PUTFIELD, internal(declaration.name), parameter.name, OBJECT_DESCRIPTOR)
            }
        }
        declaration.fields.forEach { field ->
            visitor.visitVarInsn(ALOAD, 0)
            emitTerm(visitor, field.initializer, context, valueMode = true)
            visitor.visitFieldInsn(PUTFIELD, internal(declaration.name), field.name, OBJECT_DESCRIPTOR)
        }
        visitor.visitInsn(RETURN)
        visitor.visitMaxs(0, 0)
        visitor.visitEnd()
    }

    private fun traitBytes(declaration: CpsTrait): ByteArray {
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_INTERFACE or ACC_ABSTRACT, internal(declaration.name), null, OBJECT, null)
        declaration.methods.forEach { method ->
            val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = method.params.size + 1)
            context.bindParameters(method.params)
            instanceMethod(writer, method, context)
        }
        declaration.abstractMethods.forEach { signature -> abstractMethod(writer, declaration.name, signature) }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun enumBytes(declaration: CpsEnum): ByteArray {
        val internal = internal(declaration.name)
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, internal, null, OBJECT, declaration.traits.map { internal(it) }.toTypedArray())
        writer.visitField(ACC_PUBLIC, "tag", "I", null, null).visitEnd()
        writer.visitField(ACC_PUBLIC, "fields", "[Ljava/lang/Object;", null, null).visitEnd()

        val constructor = writer.visitMethod(ACC_PRIVATE, "<init>", "(I[Ljava/lang/Object;)V", null, null)
        constructor.visitCode()
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitMethodInsn(INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitVarInsn(ILOAD, 1)
        constructor.visitFieldInsn(PUTFIELD, internal, "tag", "I")
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitVarInsn(ALOAD, 2)
        constructor.visitFieldInsn(PUTFIELD, internal, "fields", "[Ljava/lang/Object;")
        constructor.visitInsn(RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()

        declaration.cases.forEach { case ->
            val visitor = writer.visitMethod(ACC_PUBLIC or ACC_STATIC, local(case.name), methodDescriptor(case.fields.size), null, null)
            visitor.visitCode()
            visitor.visitTypeInsn(NEW, internal)
            visitor.visitInsn(DUP)
            pushInt(visitor, case.tag)
            pushInt(visitor, case.fields.size)
            visitor.visitTypeInsn(ANEWARRAY, OBJECT)
            case.fields.forEachIndexed { index, _ ->
                visitor.visitInsn(DUP)
                pushInt(visitor, index)
                visitor.visitVarInsn(ALOAD, index)
                visitor.visitInsn(AASTORE)
            }
            visitor.visitMethodInsn(INVOKESPECIAL, internal, "<init>", "(I[Ljava/lang/Object;)V", false)
            visitor.visitInsn(ARETURN)
            visitor.visitMaxs(0, 0)
            visitor.visitEnd()
        }
        declaration.methods.forEach { method ->
            val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = method.params.size + 1)
            context.bindParameters(method.params)
            instanceMethod(writer, method, context)
        }
        enumToString(writer, internal, declaration)
        enumEquals(writer, internal, declaration)
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun enumEquals(writer: ClassWriter, internal: String, declaration: CpsEnum) {
        if (declaration.methods.any { it.name == "equals" }) return
        val visitor = writer.visitMethod(ACC_PUBLIC, "equals", "(Ljava/lang/Object;)Z", null, null)
        visitor.visitCode()
        val same = Label()
        val fail = Label()
        visitor.visitVarInsn(ALOAD, 0)
        visitor.visitVarInsn(ALOAD, 1)
        visitor.visitJumpInsn(IF_ACMPEQ, same)
        visitor.visitVarInsn(ALOAD, 1)
        visitor.visitTypeInsn(INSTANCEOF, internal)
        visitor.visitJumpInsn(IFEQ, fail)
        visitor.visitVarInsn(ALOAD, 1)
        visitor.visitTypeInsn(CHECKCAST, internal)
        visitor.visitVarInsn(ASTORE, 2)
        visitor.visitVarInsn(ALOAD, 0)
        visitor.visitFieldInsn(GETFIELD, internal, "tag", "I")
        visitor.visitVarInsn(ALOAD, 2)
        visitor.visitFieldInsn(GETFIELD, internal, "tag", "I")
        visitor.visitJumpInsn(IF_ICMPNE, fail)
        visitor.visitVarInsn(ALOAD, 0)
        visitor.visitFieldInsn(GETFIELD, internal, "fields", "[Ljava/lang/Object;")
        visitor.visitVarInsn(ALOAD, 2)
        visitor.visitFieldInsn(GETFIELD, internal, "fields", "[Ljava/lang/Object;")
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "valuesEqual", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false)
        visitor.visitInsn(IRETURN)
        visitor.visitLabel(same)
        visitor.visitInsn(ICONST_1)
        visitor.visitInsn(IRETURN)
        visitor.visitLabel(fail)
        visitor.visitInsn(ICONST_0)
        visitor.visitInsn(IRETURN)
        visitor.visitMaxs(0, 0)
        visitor.visitEnd()
    }

    private fun enumToString(writer: ClassWriter, internal: String, declaration: CpsEnum) {
        if (declaration.methods.any { it.name == "toString" }) return
        val visitor = writer.visitMethod(ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null)
        visitor.visitCode()
        declaration.cases.forEach { case ->
            val next = Label()
            visitor.visitVarInsn(ALOAD, 0)
            visitor.visitFieldInsn(GETFIELD, internal, "tag", "I")
            pushInt(visitor, case.tag)
            visitor.visitJumpInsn(IF_ICMPNE, next)
            if (case.fields.isEmpty()) {
                visitor.visitLdcInsn(local(case.name))
                visitor.visitInsn(ARETURN)
            } else {
                visitor.visitTypeInsn(NEW, "java/lang/StringBuilder")
                visitor.visitInsn(DUP)
                visitor.visitMethodInsn(INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "()V", false)
                appendString(visitor, local(case.name))
                appendString(visitor, "(")
                case.fields.forEachIndexed { index, _ ->
                    if (index > 0) appendString(visitor, ", ")
                    visitor.visitVarInsn(ALOAD, 0)
                    visitor.visitFieldInsn(GETFIELD, internal, "fields", "[Ljava/lang/Object;")
                    pushInt(visitor, index)
                    visitor.visitInsn(AALOAD)
                    visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "render", "(Ljava/lang/Object;)Ljava/lang/String;", false)
                    visitor.visitMethodInsn(INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false)
                }
                appendString(visitor, ")")
                visitor.visitMethodInsn(INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false)
                visitor.visitInsn(ARETURN)
            }
            visitor.visitLabel(next)
        }
        visitor.visitLdcInsn("?")
        visitor.visitInsn(ARETURN)
        visitor.visitMaxs(0, 0)
        visitor.visitEnd()
    }

    private fun appendString(visitor: MethodVisitor, text: String) {
        visitor.visitLdcInsn(text)
        visitor.visitMethodInsn(INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false)
    }

    private fun startTailrec(visitor: MethodVisitor,
                             context: Context,
                             name: String,
                             params: List<CpsParam>) {
        val start = Label()
        context.tailrecStart = start
        context.tailrecName = name
        context.tailrecParams = params.map { it.name }
        visitor.visitLabel(start)
    }

    private fun isSelfTailCall(term: CallTerm, context: Context): Boolean {
        val name = context.tailrecName ?: return false
        val target = term.target
        val selfCall = when (target) {
            is StaticCall   -> target.name == name || local(target.name) == name
            is MethodCall   -> target.receiver is SelfAtom && target.name == name
            is FunctionCall -> target.callee is VarAtom && target.callee.name == name
            else            -> false
        }
        if (!selfCall) return false
        val continuation = term.continuation as? ContLam ?: return false
        val body = continuation.body as? ReturnTerm ?: return false
        val atom = body.atom as? VarAtom ?: return false
        return atom.name == continuation.param
    }

    private fun emitTailCall(visitor: MethodVisitor, term: CallTerm, context: Context) {
        val start = context.tailrecStart ?: return
        val temporaries = term.arguments.map { context.temporary() }
        term.arguments.forEachIndexed { index, argument ->
            emitBoxed(visitor, argument, context)
            visitor.visitVarInsn(ASTORE, temporaries[index])
        }
        context.tailrecParams.forEachIndexed { index, parameter ->
            visitor.visitVarInsn(ALOAD, temporaries[index])
            visitor.visitVarInsn(ASTORE, context.slot(parameter))
        }
        context.tailrecParams.forEach { parameter ->
            val kind = context.primitiveKinds[parameter] ?: return@forEach
            visitor.visitVarInsn(ALOAD, context.slot(parameter))
            emitUnbox(visitor, kind)
            emitPrimitiveStore(visitor, kind, context.primitiveSlots.getValue(parameter))
        }
        visitor.visitJumpInsn(GOTO, start)
    }

    private fun instanceMethod(writer: ClassWriter, method: CpsMethod, context: Context) {
        if (method.abi == Abi.CPS) {
            cpsInstanceMethod(writer, method, context.className ?: throw JvmBackendException("Missing owner for '${method.name}'"))
            return
        }
        val visitor = writer.visitMethod(ACC_PUBLIC, method.name,
                                         methodDescriptorFor(context.className ?: method.name, method), null, null)
        visitor.visitCode()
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
        visitor.visitMaxs(0, 0)
        visitor.visitEnd()
    }

    private fun cpsInstanceMethod(writer: ClassWriter, method: CpsMethod, owner: String) {
        val visitor = writer.visitMethod(ACC_PUBLIC, method.name, cpsMethodDescriptor(method.params.size), null, null)
        visitor.visitCode()
        val context = cpsContext(owner, method.params, instance = true)
        if (context.selfSlot >= 0) {
            visitor.visitVarInsn(ALOAD, 0)
            visitor.visitVarInsn(ASTORE, context.selfSlot)
        }
        if (method.tailrec) startTailrec(visitor, context, method.name, method.params)
        emitCpsTerm(visitor, method.body, context)
        visitor.visitMaxs(0, 0)
        visitor.visitEnd()
    }

    private fun objectLiteralClass(literal: CpsObjectLiteral) {
        val internal = internal(literal.owner)
        if (generated.containsKey(internal)) return
        val superName = literal.parent?.let { internal(it) } ?: OBJECT
        literal.parent?.let { localParents[literal.owner] = it }
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, internal, null, superName, null)
        literal.captures.indices.forEach { index ->
            writer.visitField(ACC_PUBLIC, "c$index", OBJECT_DESCRIPTOR, null, null).visitEnd()
        }
        literal.fields.forEach { field ->
            writer.visitField(ACC_PUBLIC, field.name, OBJECT_DESCRIPTOR, null, null).visitEnd()
        }
        val descriptor = "([Ljava/lang/Object;" + OBJECT_DESCRIPTOR.repeat(literal.parentArguments.size) + ")V"
        val constructor = writer.visitMethod(ACC_PUBLIC, "<init>", descriptor, null, null)
        constructor.visitCode()
        constructor.visitVarInsn(ALOAD, 0)
        literal.parentArguments.indices.forEach { index -> constructor.visitVarInsn(ALOAD, index + 2) }
        if (literal.parent != null) {
            constructor.visitMethodInsn(INVOKESPECIAL,
                                        internal(literal.parent),
                                        "<init>",
                                        constructorDescriptor(literal.parentArguments.size),
                                        false)
        } else {
            constructor.visitMethodInsn(INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        }
        literal.captures.indices.forEach { index ->
            constructor.visitVarInsn(ALOAD, 0)
            constructor.visitVarInsn(ALOAD, 1)
            pushInt(constructor, index)
            constructor.visitInsn(AALOAD)
            constructor.visitFieldInsn(PUTFIELD, internal, "c$index", OBJECT_DESCRIPTOR)
        }
        val context = Context(literal.owner, instance = true, slots = mutableMapOf(), nextSlot = 1)
        literal.fields.forEach { field ->
            constructor.visitVarInsn(ALOAD, 0)
            emitTerm(constructor, field.initializer, context, valueMode = true)
            constructor.visitFieldInsn(PUTFIELD, internal, field.name, OBJECT_DESCRIPTOR)
        }
        constructor.visitInsn(RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()
        literal.methods.forEach { method ->
            methodAbis[methodKey(literal.owner, method.name)] = method.abi
            val methodContext = Context(literal.owner, instance = true, slots = mutableMapOf(), nextSlot = 1)
            instanceMethod(writer, method, methodContext)
        }
        literal.parent?.let { localParents[literal.owner] = it }
        writer.visitEnd()
        generated[internal] = writer.toByteArray()
    }

    private fun exposeLiteralClass(literal: CpsExposeLiteral) {
        val internal = internal(literal.owner)
        if (generated.containsKey(internal)) return
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, internal, null, OBJECT, arrayOf(internal(literal.target)))
        literal.captures.indices.forEach { index ->
            writer.visitField(ACC_PUBLIC, "c$index", OBJECT_DESCRIPTOR, null, null).visitEnd()
        }
        literal.params.forEach { parameter ->
            writer.visitField(ACC_PUBLIC, parameter.name, OBJECT_DESCRIPTOR, null, null).visitEnd()
        }
        val constructor = writer.visitMethod(ACC_PUBLIC,
                                             "<init>",
                                             "([Ljava/lang/Object;" + OBJECT_DESCRIPTOR.repeat(literal.params.size) + ")V",
                                             null,
                                             null)
        constructor.visitCode()
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitMethodInsn(INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        literal.captures.indices.forEach { index ->
            constructor.visitVarInsn(ALOAD, 0)
            constructor.visitVarInsn(ALOAD, 1)
            pushInt(constructor, index)
            constructor.visitInsn(AALOAD)
            constructor.visitFieldInsn(PUTFIELD, internal, "c$index", OBJECT_DESCRIPTOR)
        }
        literal.params.indices.forEach { index ->
            constructor.visitVarInsn(ALOAD, 0)
            constructor.visitVarInsn(ALOAD, index + 2)
            constructor.visitFieldInsn(PUTFIELD, internal, literal.params[index].name, OBJECT_DESCRIPTOR)
        }
        constructor.visitInsn(RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()
        literal.members.forEach { member ->
            methodAbis[methodKey(literal.owner, member.name)] = member.abi
            val context = Context(literal.owner, instance = true, slots = mutableMapOf(), nextSlot = 1)
            instanceMethod(writer, member, context)
        }
        writer.visitEnd()
        generated[internal] = writer.toByteArray()
    }

    private fun exposeBytes(declaration: CpsExpose): ByteArray {
        val internal = internal(declaration.name)
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, internal, null, OBJECT, arrayOf(internal(declaration.target)))
        declaration.params.forEach { parameter ->
            writer.visitField(ACC_PUBLIC, parameter.name, OBJECT_DESCRIPTOR, null, null).visitEnd()
        }
        val constructor = writer.visitMethod(ACC_PUBLIC, "<init>", constructorDescriptor(declaration.params.size), null, null)
        constructor.visitCode()
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitMethodInsn(INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        declaration.params.forEachIndexed { index, parameter ->
            constructor.visitVarInsn(ALOAD, 0)
            constructor.visitVarInsn(ALOAD, index + 1)
            constructor.visitFieldInsn(PUTFIELD, internal, parameter.name, OBJECT_DESCRIPTOR)
        }
        constructor.visitInsn(RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()
        declaration.members.forEach { member ->
            val context = Context(declaration.name, instance = true, slots = mutableMapOf(), nextSlot = 1)
            instanceMethod(writer, member, context)
        }
        val factory = declaration.params.isNotEmpty() || declaration.hasParameterList
        if (factory) {
            val create = writer.visitMethod(ACC_PUBLIC or ACC_STATIC, "create", methodDescriptor(declaration.params.size), null, null)
            create.visitCode()
            create.visitTypeInsn(NEW, internal)
            create.visitInsn(DUP)
            declaration.params.indices.forEach { index -> create.visitVarInsn(ALOAD, index) }
            create.visitMethodInsn(INVOKESPECIAL, internal, "<init>", constructorDescriptor(declaration.params.size), false)
            create.visitInsn(ARETURN)
            create.visitMaxs(0, 0)
            create.visitEnd()
        } else {
            writer.visitField(ACC_PUBLIC or ACC_STATIC or ACC_FINAL, "INSTANCE", "L${internal};", null, null).visitEnd()
            val clinit = writer.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null)
            clinit.visitCode()
            clinit.visitTypeInsn(NEW, internal)
            clinit.visitInsn(DUP)
            clinit.visitMethodInsn(INVOKESPECIAL, internal, "<init>", "()V", false)
            clinit.visitFieldInsn(PUTSTATIC, internal, "INSTANCE", "L${internal};")
            clinit.visitInsn(RETURN)
            clinit.visitMaxs(0, 0)
            clinit.visitEnd()
        }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun objectOwner(name: String): String = "$name\$Object"

    private fun objectInternal(name: String): String = internal(objectOwner(name))

    private fun objectBytes(declaration: CpsObject): ByteArray {
        val internal = objectInternal(declaration.name)
        val superName = declaration.parent?.let { internal(it.name) } ?: OBJECT
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, internal, null, superName, declaration.traits.map { internal(it) }.toTypedArray())
        writer.visitField(ACC_PUBLIC or ACC_STATIC or ACC_FINAL, "INSTANCE", "L${internal};", null, null).visitEnd()
        declaration.fields.forEach { field ->
            writer.visitField(ACC_PUBLIC, field.name, OBJECT_DESCRIPTOR, null, null).visitEnd()
        }
        val constructor = writer.visitMethod(ACC_PRIVATE, "<init>", "()V", null, null)
        constructor.visitCode()
        constructor.visitVarInsn(ALOAD, 0)
        val context = Context(objectOwner(declaration.name), instance = true, slots = mutableMapOf(), nextSlot = 1)
        val parent = declaration.parent
        if (parent != null) {
            parent.arguments.forEach { argument ->
                emitTerm(constructor, argument, Context(objectOwner(declaration.name), instance = true, slots = mutableMapOf(), nextSlot = 1), valueMode = true)
            }
            constructor.visitMethodInsn(INVOKESPECIAL, internal(parent.name), "<init>", constructorDescriptor(parent.arguments.size), false)
        } else {
            constructor.visitMethodInsn(INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        }
        declaration.fields.forEach { field ->
            constructor.visitVarInsn(ALOAD, 0)
            emitTerm(constructor, field.initializer, context, valueMode = true)
            constructor.visitFieldInsn(PUTFIELD, internal, field.name, OBJECT_DESCRIPTOR)
        }
        constructor.visitInsn(RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()
        declaration.methods.forEach { method ->
            val methodContext = Context(objectOwner(declaration.name), instance = true, slots = mutableMapOf(), nextSlot = 1)
            instanceMethod(writer, method, methodContext)
        }
        val clinit = writer.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null)
        clinit.visitCode()
        clinit.visitTypeInsn(NEW, internal)
        clinit.visitInsn(DUP)
        clinit.visitMethodInsn(INVOKESPECIAL, internal, "<init>", "()V", false)
        clinit.visitFieldInsn(PUTSTATIC, internal, "INSTANCE", "L${internal};")
        clinit.visitInsn(RETURN)
        clinit.visitMaxs(0, 0)
        clinit.visitEnd()
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun moduleBytes(declaration: ModuleDecl): ByteArray {
        val internal = JvmNames.module(declaration.namespace)
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, internal, null, OBJECT, null)
        declaration.values.forEach { value ->
            if (value.pattern == null) {
                writer.visitField(ACC_PUBLIC or ACC_STATIC, local(value.name), OBJECT_DESCRIPTOR, null, null).visitEnd()
            } else {
                value.bindings.forEach { binding ->
                    writer.visitField(ACC_PUBLIC or ACC_STATIC, local(binding), OBJECT_DESCRIPTOR, null, null).visitEnd()
                }
            }
        }
        if (declaration.values.isNotEmpty()) {
            val visitor = writer.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null)
            visitor.visitCode()
            val context = Context(internal, instance = false, slots = mutableMapOf(), nextSlot = 0)
            declaration.values.forEach { value ->
                if (value.pattern == null) {
                    emitTerm(visitor, value.initializer, context, valueMode = true)
                    visitor.visitFieldInsn(PUTSTATIC, internal, local(value.name), OBJECT_DESCRIPTOR)
                } else {
                    emitTerm(visitor, value.initializer, context, valueMode = true)
                    val temporary = context.temporary()
                    visitor.visitVarInsn(ASTORE, temporary)
                    val fail = Label()
                    val end = Label()
                    emitPattern(visitor, value.pattern, context, temporary, fail)
                    value.bindings.forEach { binding ->
                        visitor.visitVarInsn(ALOAD, context.slot(binding))
                        visitor.visitFieldInsn(PUTSTATIC, internal, local(binding), OBJECT_DESCRIPTOR)
                    }
                    visitor.visitJumpInsn(GOTO, end)
                    visitor.visitLabel(fail)
                    emitSpan(visitor, value.span, context.namespace)
                    visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "noMatch", "(Ljava/lang/String;II)Ljava/lang/Object;", false)
                    visitor.visitInsn(POP)
                    visitor.visitLabel(end)
                }
            }
            visitor.visitInsn(RETURN)
            visitor.visitMaxs(0, 0)
            visitor.visitEnd()
        }
        declaration.functions.forEach { function ->
            if (function.abi == Abi.CPS) {
                val visitor = writer.visitMethod(ACC_PUBLIC or ACC_STATIC, local(function.name), cpsMethodDescriptor(function.params.size), null, null)
                visitor.visitCode()
                val context = cpsContext(internal, function.params, instance = false)
                if (function.tailrec) startTailrec(visitor, context, local(function.name), function.params)
                emitCpsTerm(visitor, function.body, context)
                visitor.visitMaxs(0, 0)
                visitor.visitEnd()
            } else {
                val visitor = writer.visitMethod(ACC_PUBLIC or ACC_STATIC, local(function.name), directDescriptor(function.params, function.resultType), null, null)
                visitor.visitCode()
                val context = Context(internal, instance = false, slots = mutableMapOf(), nextSlot = 0)
                context.resultKind = primitiveKind(function.resultType)
                bindDirectParameters(visitor, function.params, context)
                preparePrimitiveLocals(visitor, function.body, context)
                if (function.tailrec) startTailrec(visitor, context, local(function.name), function.params)
                emitTerm(visitor, function.body, context, valueMode = false)
                visitor.visitMaxs(0, 0)
                visitor.visitEnd()
            }
        }
        val main = declaration.functions.firstOrNull { local(it.name) == "main" && it.params.isEmpty() }
        if (main != null) {
            val visitor = writer.visitMethod(ACC_PUBLIC or ACC_STATIC, "main", "([Ljava/lang/String;)V", null, null)
            visitor.visitCode()
            if (main.abi == Abi.CPS) {
                visitor.visitTypeInsn(NEW, DONE_CONT)
                visitor.visitInsn(DUP)
                visitor.visitMethodInsn(INVOKESPECIAL, DONE_CONT, "<init>", "()V", false)
                visitor.visitMethodInsn(INVOKESTATIC, internal, "main", cpsMethodDescriptor(0), false)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "run", "(${STEP_DESCRIPTOR})Ljava/lang/Object;", false)
            } else {
                visitor.visitMethodInsn(INVOKESTATIC, internal, "main", methodDescriptor(0), false)
            }
            visitor.visitInsn(POP)
            visitor.visitInsn(RETURN)
            visitor.visitMaxs(0, 0)
            visitor.visitEnd()
        }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private inner class Context(val className: String?,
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
                                var envSize: Int = 0) {
        val namespace: String? = JvmNames.namespaceOf(className)
        val primitiveSlots = mutableMapOf<String, Int>()
        val primitiveKinds = mutableMapOf<String, PrimitiveKind>()
        fun bindParameters(params: List<CpsParam>) {
            params.forEachIndexed { index, parameter ->
                slots[parameter.name] = if (instance) index + 1 else index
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
    }

    private fun emitTerm(visitor: MethodVisitor, term: Term, context: Context, valueMode: Boolean) {
        when (term) {
            is ReturnTerm     -> {
                val kind = context.resultKind
                if (!valueMode && kind != null) {
                    emitRaw(visitor, term.atom, kind, context)
                    visitor.visitInsn(returnOpcode(kind))
                } else {
                    emitBoxed(visitor, term.atom, context)
                    if (!valueMode) visitor.visitInsn(ARETURN)
                }
            }
            is LetTerm        -> {
                val kind = context.primitiveKinds[term.name]
                val atomKind = primitiveKind(term.atom.type)
                if (kind != null && atomKind == kind) {
                    val primitive = context.primitiveSlots.getValue(term.name)
                    emitRaw(visitor, term.atom, kind, context)
                    emitPrimitiveStore(visitor, kind, primitive)
                    emitPrimitiveSlotLoad(visitor, kind, primitive)
                    boxPrimitive(visitor, kind)
                    visitor.visitVarInsn(ASTORE, context.allocate(term.name))
                } else {
                    emitBoxed(visitor, term.atom, context)
                    visitor.visitVarInsn(ASTORE, context.allocate(term.name))
                    context.primitiveSlots.remove(term.name)
                    context.primitiveKinds.remove(term.name)
                }
                emitTerm(visitor, term.body, context, valueMode)
            }
            is IfTerm         -> emitIf(visitor, term, context, valueMode)
            is MatchTerm      -> emitMatch(visitor, term, context, valueMode)
            is CallTerm       -> {
                if (!valueMode && isSelfTailCall(term, context)) {
                    emitTailCall(visitor, term, context)
                } else {
                    emitDirectInvocation(visitor, term.target, term.arguments, context, term.span)
                    emitContinuation(visitor, term.continuation, context, valueMode)
                }
            }
            is HandleTerm     -> {
                emitHandleDirect(visitor, term, context)
                visitor.visitVarInsn(ASTORE, context.allocate(term.result))
                emitTerm(visitor, term.body, context, valueMode)
            }
            is StateLetTerm   -> emitStateLetDirect(visitor, term, context, valueMode)
            is StateSetTerm   -> {
                visitor.visitLdcInsn(term.name)
                emitBoxed(visitor, term.value, context)
                emitSpan(visitor, term.span, context.namespace)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "stateSet", "(Ljava/lang/String;${OBJECT_DESCRIPTOR}Ljava/lang/String;II)V", false)
                emitTerm(visitor, term.continuation, context, valueMode)
            }
            is ThrowTerm      -> emitThrow(visitor, term, context)
            is PerformTerm    -> throw JvmBackendException("Effect operation in a direct expression (TODO)")
            is ResumeTerm     -> throw JvmBackendException("resume in a direct expression (TODO)")
        }
    }

    private fun emitReturnValue(visitor: MethodVisitor, context: Context) {
        val kind = context.resultKind
        if (kind != null) {
            emitUnbox(visitor, kind)
            visitor.visitInsn(returnOpcode(kind))
        } else {
            visitor.visitInsn(ARETURN)
        }
    }

    private fun emitStateLetDirect(visitor: MethodVisitor, term: StateLetTerm, context: Context, valueMode: Boolean) {
        if (needsCps(term.initial) || needsCps(term.body))
            throw JvmBackendException("Effectful state blocks are not implemented in direct code yet (TODO)")
        emitTerm(visitor, term.initial, context, valueMode = true)
        val initial = context.temporary()
        visitor.visitVarInsn(ASTORE, initial)
        visitor.visitLdcInsn(term.name)
        visitor.visitVarInsn(ALOAD, initial)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "statePush", "(Ljava/lang/String;${OBJECT_DESCRIPTOR})V", false)
        emitTerm(visitor, term.body, context, valueMode = true)
        val result = context.temporary()
        visitor.visitVarInsn(ASTORE, result)
        visitor.visitLdcInsn(term.name)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "statePop", "(Ljava/lang/String;)V", false)
        visitor.visitVarInsn(ALOAD, result)
        if (!valueMode) emitReturnValue(visitor, context)
    }

    private fun needsCps(term: Term): Boolean = when (term) {
        is ReturnTerm    -> false
        is LetTerm       -> needsCps(term.body)
        is IfTerm        -> needsCps(term.thenTerm) || needsCps(term.elseTerm)
        is MatchTerm     -> term.branches.any { (it.guard?.let(::needsCps) == true) || needsCps(it.body) }
        is CallTerm      -> targetAbi(term.target) == Abi.CPS
        is PerformTerm   -> true
        is ResumeTerm    -> true
        is ThrowTerm     -> false
        is HandleTerm    -> false
        is StateLetTerm  -> needsCps(term.initial) || needsCps(term.body)
        is StateSetTerm  -> needsCps(term.continuation)
    }

    private fun emitIf(visitor: MethodVisitor, term: IfTerm, context: Context, valueMode: Boolean) {
        val elseLabel = Label()
        val end = Label()
        emitCondition(visitor, term.condition, context)
        visitor.visitJumpInsn(IFEQ, elseLabel)
        emitTerm(visitor, term.thenTerm, context, valueMode)
        if (valueMode) visitor.visitJumpInsn(GOTO, end)
        visitor.visitLabel(elseLabel)
        emitTerm(visitor, term.elseTerm, context, valueMode)
        if (valueMode) visitor.visitLabel(end)
    }

    private fun emitMatch(visitor: MethodVisitor, term: MatchTerm, context: Context, valueMode: Boolean) {
        val scrutinee = context.temporary()
        emitBoxed(visitor, term.scrutinee, context)
        visitor.visitVarInsn(ASTORE, scrutinee)
        val end = Label()
        term.branches.forEach { branch ->
            val next = Label()
            branch.pattern?.let { emitPattern(visitor, it, context, scrutinee, next) }
            branch.guard?.let { guard ->
                emitTerm(visitor, guard, context, valueMode = true)
                emitBooleanTest(visitor)
                visitor.visitJumpInsn(IFEQ, next)
            }
            emitTerm(visitor, branch.body, context, valueMode)
            if (valueMode) visitor.visitJumpInsn(GOTO, end)
            visitor.visitLabel(next)
        }
        emitSpan(visitor, term.span, context.namespace)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "noMatch", "(Ljava/lang/String;II)Ljava/lang/Object;", false)
        if (!valueMode) emitReturnValue(visitor, context)
        if (valueMode) visitor.visitLabel(end)
    }

    private fun emitPattern(visitor: MethodVisitor,
                            pattern: PatternTerm,
                            context: Context,
                            slot: Int,
                            fail: Label) {
        when (pattern) {
            WildcardPatternTerm      -> Unit
            is VariablePatternTerm   -> {
                visitor.visitVarInsn(ALOAD, slot)
                visitor.visitVarInsn(ASTORE, context.allocate(pattern.name))
            }
            is LiteralPatternTerm    -> {
                visitor.visitVarInsn(ALOAD, slot)
                emitBoxed(visitor, pattern.atom, context)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "equal", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false)
                emitBooleanTest(visitor)
                visitor.visitJumpInsn(IFEQ, fail)
            }
            is TuplePatternTerm       -> emitTuplePattern(visitor, pattern, context, slot, fail)
            is OrPatternTerm          -> emitOrPattern(visitor, pattern, context, slot, fail)
            is ConstructorPatternTerm -> emitConstructorPattern(visitor, pattern, context, slot, fail)
        }
    }

    private fun emitTuplePattern(visitor: MethodVisitor,
                                 pattern: TuplePatternTerm,
                                 context: Context,
                                 slot: Int,
                                 fail: Label) {
        val array = context.temporary()
        visitor.visitVarInsn(ALOAD, slot)
        visitor.visitTypeInsn(CHECKCAST, "[Ljava/lang/Object;")
        visitor.visitVarInsn(ASTORE, array)
        visitor.visitVarInsn(ALOAD, array)
        visitor.visitInsn(ARRAYLENGTH)
        pushInt(visitor, pattern.elements.size)
        visitor.visitJumpInsn(IF_ICMPNE, fail)
        pattern.elements.forEachIndexed { index, element ->
            val child = context.temporary()
            visitor.visitVarInsn(ALOAD, array)
            pushInt(visitor, index)
            visitor.visitInsn(AALOAD)
            visitor.visitVarInsn(ASTORE, child)
            emitPattern(visitor, element, context, child, fail)
        }
    }

    private fun emitConstructorPattern(visitor: MethodVisitor,
                                       pattern: ConstructorPatternTerm,
                                       context: Context,
                                       slot: Int,
                                       fail: Label) {
        val internal = internal(pattern.enumName)
        visitor.visitVarInsn(ALOAD, slot)
        visitor.visitTypeInsn(CHECKCAST, internal)
        visitor.visitFieldInsn(GETFIELD, internal, "tag", "I")
        pushInt(visitor, pattern.tag)
        visitor.visitJumpInsn(IF_ICMPNE, fail)
        val fields = context.temporary()
        visitor.visitVarInsn(ALOAD, slot)
        visitor.visitTypeInsn(CHECKCAST, internal)
        visitor.visitFieldInsn(GETFIELD, internal, "fields", "[Ljava/lang/Object;")
        visitor.visitVarInsn(ASTORE, fields)
        pattern.arguments.forEachIndexed { index, argument ->
            val child = context.temporary()
            visitor.visitVarInsn(ALOAD, fields)
            pushInt(visitor, index)
            visitor.visitInsn(AALOAD)
            visitor.visitVarInsn(ASTORE, child)
            emitPattern(visitor, argument, context, child, fail)
        }
    }

    private fun emitOrPattern(visitor: MethodVisitor,
                              pattern: OrPatternTerm,
                              context: Context,
                              slot: Int,
                              fail: Label) {
        if (pattern.alternatives.isEmpty()) {
            visitor.visitJumpInsn(GOTO, fail)
            return
        }
        val done = Label()
        pattern.alternatives.dropLast(1).forEach { alternative ->
            val next = Label()
            emitPattern(visitor, alternative, context, slot, next)
            visitor.visitJumpInsn(GOTO, done)
            visitor.visitLabel(next)
        }
        emitPattern(visitor, pattern.alternatives.last(), context, slot, fail)
        visitor.visitLabel(done)
    }

private fun cpsContext(className: String?, params: List<CpsParam>, instance: Boolean): Context {
        val context = Context(className, instance, mutableMapOf(), params.size + if (instance) 1 else 0)
        context.bindParameters(params)
        context.contSlot = if (instance) params.size + 1 else params.size
        context.nextSlot = context.contSlot + 1
        if (instance) context.bindSelf()
        return context
    }

    private fun cpsMethodDescriptor(parameters: Int): String
        = "(" + OBJECT_DESCRIPTOR.repeat(parameters) + CONT_DESCRIPTOR + ")" + STEP_DESCRIPTOR

    private fun emitCpsTerm(visitor: MethodVisitor, term: Term, context: Context) {
        when (term) {
            is ReturnTerm     -> {
                visitor.visitVarInsn(ALOAD, context.contSlot)
                emitBoxed(visitor, term.atom, context)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "call", "(${CONT_DESCRIPTOR}${OBJECT_DESCRIPTOR})${STEP_DESCRIPTOR}", false)
                visitor.visitInsn(ARETURN)
            }
            is LetTerm        -> {
                emitBoxed(visitor, term.atom, context)
                visitor.visitVarInsn(ASTORE, context.allocate(term.name))
                emitCpsTerm(visitor, term.body, context)
            }
            is IfTerm         -> {
                val elseLabel = Label()
                emitCondition(visitor, term.condition, context)
                visitor.visitJumpInsn(IFEQ, elseLabel)
                emitCpsTerm(visitor, term.thenTerm, context)
                visitor.visitLabel(elseLabel)
                emitCpsTerm(visitor, term.elseTerm, context)
            }
            is MatchTerm      -> emitCpsMatch(visitor, term, context)
            is CallTerm       -> if (isSelfTailCall(term, context)) emitTailCall(visitor, term, context)
                                 else emitCpsCall(visitor, term, context)
            is PerformTerm    -> {
                visitor.visitLdcInsn(term.operation)
                emitArray(visitor, term.arguments, context)
                emitCpsContinuation(visitor, term.continuation, context)
                emitSpan(visitor, term.span, context.namespace)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "perform", "(Ljava/lang/String;[Ljava/lang/Object;${CONT_DESCRIPTOR}Ljava/lang/String;II)${STEP_DESCRIPTOR}", false)
                visitor.visitInsn(ARETURN)
            }
            is ResumeTerm     -> {
                visitor.visitVarInsn(ALOAD, context.frameSlot)
                visitor.visitTypeInsn(CHECKCAST, FRAME)
                visitor.visitVarInsn(ALOAD, context.resumeSlot)
                visitor.visitTypeInsn(CHECKCAST, CONT)
                emitCpsContinuation(visitor, term.continuation, context)
                emitBoxed(visitor, term.argument, context)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "resume", "(${FRAME_DESCRIPTOR}${CONT_DESCRIPTOR}${CONT_DESCRIPTOR}${OBJECT_DESCRIPTOR})${STEP_DESCRIPTOR}", false)
                visitor.visitInsn(ARETURN)
            }
            is ThrowTerm      -> {
                visitor.visitLdcInsn("\$throw")
                emitArray(visitor, listOf(term.value), context)
                visitor.visitVarInsn(ALOAD, context.contSlot)
                emitSpan(visitor, term.span, context.namespace)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "perform", "(Ljava/lang/String;[Ljava/lang/Object;${CONT_DESCRIPTOR}Ljava/lang/String;II)${STEP_DESCRIPTOR}", false)
                visitor.visitInsn(ARETURN)
            }
            is HandleTerm     -> emitCpsHandle(visitor, term, context)
            is StateLetTerm   -> emitCpsStateLet(visitor, term, context)
            is StateSetTerm   -> {
                visitor.visitLdcInsn(term.name)
                emitBoxed(visitor, term.value, context)
                emitSpan(visitor, term.span, context.namespace)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "stateSet", "(Ljava/lang/String;${OBJECT_DESCRIPTOR}Ljava/lang/String;II)V", false)
                emitCpsTerm(visitor, term.continuation, context)
            }
        }
    }

    private fun emitCpsMatch(visitor: MethodVisitor, term: MatchTerm, context: Context) {
        val scrutinee = context.temporary()
        emitBoxed(visitor, term.scrutinee, context)
        visitor.visitVarInsn(ASTORE, scrutinee)
        term.branches.forEach { branch ->
            val next = Label()
            branch.pattern?.let { emitPattern(visitor, it, context, scrutinee, next) }
            branch.guard?.let { guard ->
                emitCpsValueTerm(visitor, guard, context)
                emitBooleanTest(visitor)
                visitor.visitJumpInsn(IFEQ, next)
            }
            emitCpsTerm(visitor, branch.body, context)
            visitor.visitLabel(next)
        }
        emitSpan(visitor, term.span, context.namespace)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "noMatchStep", "(Ljava/lang/String;II)${STEP_DESCRIPTOR}", false)
        visitor.visitInsn(ARETURN)
    }

    private fun emitCpsCall(visitor: MethodVisitor, term: CallTerm, context: Context) {
        if (targetAbi(term.target) == Abi.DIRECT) {
            emitDirectInvocation(visitor, term.target, term.arguments, context, term.span)
            emitCpsValueContinuation(visitor, term.continuation, context)
        } else if (term.target is FunctionCall) {
            val target = term.target
            emitBoxed(visitor, target.callee, context)
            visitor.visitTypeInsn(CHECKCAST, NATSU_CPS_FUNCTION)
            emitArray(visitor, term.arguments, context)
            emitCpsContinuation(visitor, term.continuation, context)
            visitor.visitMethodInsn(INVOKEINTERFACE,
                                    NATSU_CPS_FUNCTION,
                                    "invoke",
                                    "([Ljava/lang/Object;${CONT_DESCRIPTOR})${STEP_DESCRIPTOR}",
                                    true)
            visitor.visitInsn(ARETURN)
        } else {
            emitCpsInvocation(visitor, term.target, term.arguments, term.continuation, context)
            visitor.visitInsn(ARETURN)
        }
    }

    private fun targetAbi(target: CallTarget): Abi = when (target) {
        is StaticCall -> target.abi
        is MethodCall -> methodAbi(target.owner, target.name)
        is SuperCall  -> target.traitOwner?.let { methodAbi(it, target.name) } ?: methodAbi(target.enclosing, target.name)
        is FunctionCall -> target.abi
        else          -> Abi.DIRECT
    }

    private fun emitCpsInvocation(visitor: MethodVisitor,
                                  target: CallTarget,
                                  arguments: List<Atom>,
                                  continuation: Cont,
                                  context: Context) {
        val receiver = when (target) {
            is MethodCall -> target.receiver
            is SuperCall  -> null
            else          -> null
        }
        val hasReceiver = target is MethodCall || target is SuperCall
        val count = arguments.size + if (hasReceiver) 1 else 0
        val cont = context.temporary()
        emitCpsContinuation(visitor, continuation, context)
        visitor.visitVarInsn(ASTORE, cont)
        val thunkContext = thunkClass(target, count, context)
        val name = thunkContext.className ?: throw JvmBackendException("Missing thunk owner (TODO)")
        visitor.visitTypeInsn(NEW, name)
        visitor.visitInsn(DUP)
        if (count <= 2) {
            val smallConstructor = "(" + OBJECT_DESCRIPTOR.repeat(count) + CONT_DESCRIPTOR + ")V"
            if (target is MethodCall && receiver != null) {
                emitBoxed(visitor, receiver, context)
            } else if (target is SuperCall) {
                emitSelf(visitor, context)
            }
            arguments.forEach { emitBoxed(visitor, it, context) }
            visitor.visitVarInsn(ALOAD, cont)
            visitor.visitMethodInsn(INVOKESPECIAL, name, "<init>", smallConstructor, false)
        } else {
            val array = context.temporary()
            pushInt(visitor, count)
            visitor.visitTypeInsn(ANEWARRAY, OBJECT)
            visitor.visitVarInsn(ASTORE, array)
            var index = 0
            if (target is MethodCall && receiver != null) {
                visitor.visitVarInsn(ALOAD, array)
                pushInt(visitor, 0)
                emitBoxed(visitor, receiver, context)
                visitor.visitInsn(AASTORE)
                index = 1
            } else if (target is SuperCall) {
                visitor.visitVarInsn(ALOAD, array)
                pushInt(visitor, 0)
                emitSelf(visitor, context)
                visitor.visitInsn(AASTORE)
                index = 1
            }
            arguments.forEach { argument ->
                visitor.visitVarInsn(ALOAD, array)
                pushInt(visitor, index)
                emitBoxed(visitor, argument, context)
                visitor.visitInsn(AASTORE)
                index++
            }
            visitor.visitVarInsn(ALOAD, array)
            visitor.visitVarInsn(ALOAD, cont)
            visitor.visitMethodInsn(INVOKESPECIAL, name, "<init>", "([Ljava/lang/Object;${CONT_DESCRIPTOR})V", false)
        }
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "moreThunk", "(Ldev/natsu/backend/runtime/Thunk;)${STEP_DESCRIPTOR}", false)
        visitor.visitInsn(ARETURN)
    }

    private fun thunkClass(target: CallTarget, count: Int, enclosing: Context): Context {
        val owner = enclosing.className ?: throw JvmBackendException("Missing thunk owner (TODO)")
        val name = "$owner\$thunk${generatedCounter++}"
        val small = count <= 2
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, name, null, OBJECT, arrayOf("dev/natsu/backend/runtime/Thunk"))
        if (small) {
            repeat(count) { index -> writer.visitField(ACC_PRIVATE, "a$index", OBJECT_DESCRIPTOR, null, null).visitEnd() }
        } else {
            writer.visitField(ACC_PRIVATE, "args", "[Ljava/lang/Object;", null, null).visitEnd()
        }
        writer.visitField(ACC_PRIVATE, "cont", CONT_DESCRIPTOR, null, null).visitEnd()
        val descriptor = if (small) "(" + OBJECT_DESCRIPTOR.repeat(count) + CONT_DESCRIPTOR + ")V"
                         else "([Ljava/lang/Object;${CONT_DESCRIPTOR})V"
        val constructor = writer.visitMethod(ACC_PUBLIC, "<init>", descriptor, null, null)
        constructor.visitCode()
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitMethodInsn(INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        if (small) {
            repeat(count) { index ->
                constructor.visitVarInsn(ALOAD, 0)
                constructor.visitVarInsn(ALOAD, index + 1)
                constructor.visitFieldInsn(PUTFIELD, name, "a$index", OBJECT_DESCRIPTOR)
            }
            constructor.visitVarInsn(ALOAD, 0)
            constructor.visitVarInsn(ALOAD, count + 1)
        } else {
            constructor.visitVarInsn(ALOAD, 0)
            constructor.visitVarInsn(ALOAD, 1)
            constructor.visitFieldInsn(PUTFIELD, name, "args", "[Ljava/lang/Object;")
            constructor.visitVarInsn(ALOAD, 0)
            constructor.visitVarInsn(ALOAD, 2)
        }
        constructor.visitFieldInsn(PUTFIELD, name, "cont", CONT_DESCRIPTOR)
        constructor.visitInsn(RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()
        val visitor = writer.visitMethod(ACC_PUBLIC, "run", "()${STEP_DESCRIPTOR}", null, null)
        visitor.visitCode()
        val array = if (small) -1 else 1
        val cont = if (small) 1 else 2
        if (!small) {
            visitor.visitVarInsn(ALOAD, 0)
            visitor.visitFieldInsn(GETFIELD, name, "args", "[Ljava/lang/Object;")
            visitor.visitVarInsn(ASTORE, array)
        }
        visitor.visitVarInsn(ALOAD, 0)
        visitor.visitFieldInsn(GETFIELD, name, "cont", CONT_DESCRIPTOR)
        visitor.visitVarInsn(ASTORE, cont)
        fun push(index: Int) {
            if (small) {
                visitor.visitVarInsn(ALOAD, 0)
                visitor.visitFieldInsn(GETFIELD, name, "a$index", OBJECT_DESCRIPTOR)
            } else {
                pushObject(visitor, array, index)
            }
        }
        var index = 0
        if (target is MethodCall) {
            val receiverOwner = target.traitOwner ?: target.owner
            push(index)
            visitor.visitTypeInsn(CHECKCAST, internal(receiverOwner))
            index = 1
        } else if (target is SuperCall) {
            val superName = superOwner(target)
            push(index)
            visitor.visitTypeInsn(CHECKCAST, internal(superName))
            index = 1
        }
        while (index < count) {
            push(index)
            index++
        }
        visitor.visitVarInsn(ALOAD, cont)
        when (target) {
            is StaticCall -> visitor.visitMethodInsn(INVOKESTATIC,
                                                     JvmNames.module(namespace(target.name)),
                                                     local(target.name),
                                                     cpsMethodDescriptor(count),
                                                     false)
            is MethodCall -> {
                val methodOwner = target.traitOwner ?: target.owner
                if (target.traitOwner != null) {
                    visitor.visitMethodInsn(INVOKEINTERFACE, internal(methodOwner), target.name, cpsMethodDescriptor(count - 1), true)
                } else {
                    visitor.visitMethodInsn(INVOKEVIRTUAL, internal(methodOwner), target.name, cpsMethodDescriptor(count - 1), false)
                }
            }
            is SuperCall  -> {
                val superName = superOwner(target)
                visitor.visitMethodInsn(INVOKESPECIAL, internal(superName), target.name, cpsMethodDescriptor(count - 1), target.traitOwner != null)
            }
            else          -> throw JvmBackendException("Target has no CPS ABI (TODO)")
        }
        visitor.visitInsn(ARETURN)
        visitor.visitMaxs(0, 0)
        visitor.visitEnd()
        writer.visitEnd()
        generated[name] = writer.toByteArray()
        return Context(name, false, mutableMapOf(), if (small) count + 2 else 3)
    }

    private fun pushObject(visitor: MethodVisitor, array: Int, index: Int) {
        visitor.visitVarInsn(ALOAD, array)
        pushInt(visitor, index)
        visitor.visitInsn(AALOAD)
    }

    private fun emitCpsValueContinuation(visitor: MethodVisitor, continuation: Cont, context: Context) {
        when (continuation) {
            is ContLam -> {
                visitor.visitVarInsn(ASTORE, context.allocate(continuation.param))
                emitCpsTerm(visitor, continuation.body, context)
            }
            is ContVar -> {
                val value = context.temporary()
                visitor.visitVarInsn(ASTORE, value)
                visitor.visitVarInsn(ALOAD, context.contSlot)
                visitor.visitVarInsn(ALOAD, value)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "call", "(${CONT_DESCRIPTOR}${OBJECT_DESCRIPTOR})${STEP_DESCRIPTOR}", false)
                visitor.visitInsn(ARETURN)
            }
        }
    }

    private fun emitCpsContinuation(visitor: MethodVisitor, continuation: Cont, context: Context) {
        when (continuation) {
            is ContVar -> visitor.visitVarInsn(ALOAD, context.contSlot)
            is ContLam -> {
                val contContext = continuationClass(continuation.body, continuation.param, context)
                val name = contContext.className ?: throw JvmBackendException("Missing continuation owner (TODO)")
                visitor.visitTypeInsn(NEW, name)
                visitor.visitInsn(DUP)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "currentHandlers", "()${FRAME_DESCRIPTOR}", false)
                visitor.visitVarInsn(ALOAD, context.contSlot)
                emitCaptureEnv(visitor, context, contContext)
                visitor.visitMethodInsn(INVOKESPECIAL, name, "<init>", "(${FRAME_DESCRIPTOR}${CONT_DESCRIPTOR}[Ljava/lang/Object;)V", false)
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
        val owner = enclosing.className ?: throw JvmBackendException("Missing continuation owner (TODO)")
        val name = "$owner\$cont${generatedCounter++}"
        val context = nestedContext(name, enclosing, 2)
        val captured = LinkedHashMap(context.slots)
        context.contSlot = context.temporary()
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, name, null, CONT, null)
        writer.visitField(ACC_PRIVATE, "env", "[Ljava/lang/Object;", null, null).visitEnd()
        val constructor = writer.visitMethod(ACC_PUBLIC, "<init>", "(${FRAME_DESCRIPTOR}${CONT_DESCRIPTOR}[Ljava/lang/Object;)V", null, null)
        constructor.visitCode()
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitVarInsn(ALOAD, 1)
        constructor.visitVarInsn(ALOAD, 2)
        constructor.visitMethodInsn(INVOKESPECIAL, CONT, "<init>", "(${FRAME_DESCRIPTOR}${CONT_DESCRIPTOR})V", false)
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitVarInsn(ALOAD, 3)
        constructor.visitFieldInsn(PUTFIELD, name, "env", "[Ljava/lang/Object;")
        constructor.visitInsn(RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()
        val visitor = writer.visitMethod(ACC_PUBLIC, "run", "(${OBJECT_DESCRIPTOR})${STEP_DESCRIPTOR}", null, null)
        visitor.visitCode()
        val env = context.temporary()
        visitor.visitVarInsn(ALOAD, 0)
        visitor.visitFieldInsn(GETFIELD, name, "env", "[Ljava/lang/Object;")
        visitor.visitVarInsn(ASTORE, env)
        captured.forEach { (_, slot) ->
            visitor.visitVarInsn(ALOAD, env)
            pushInt(visitor, slot - context.captureBase)
            visitor.visitInsn(AALOAD)
            visitor.visitVarInsn(ASTORE, slot)
        }
        visitor.visitVarInsn(ALOAD, 1)
        visitor.visitVarInsn(ASTORE, context.allocate(param))
        visitor.visitVarInsn(ALOAD, 0)
        visitor.visitFieldInsn(GETFIELD, CONT, "next", CONT_DESCRIPTOR)
        visitor.visitVarInsn(ASTORE, context.contSlot)
        emitCpsTerm(visitor, body, context)
        visitor.visitMaxs(0, 0)
        visitor.visitEnd()
        writer.visitEnd()
        generated[name] = writer.toByteArray()
        return context
    }

    private fun actionClass(term: Term, enclosing: Context): Context {
        val owner = enclosing.className ?: throw JvmBackendException("Missing action owner (TODO)")
        val name = "$owner\$action${generatedCounter++}"
        val context = nestedContext(name, enclosing, 2)
        val captured = LinkedHashMap(context.slots)
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, name, null, OBJECT, arrayOf(ACTION))
        writer.visitField(ACC_PRIVATE, "env", "[Ljava/lang/Object;", null, null).visitEnd()
        val constructor = writer.visitMethod(ACC_PUBLIC, "<init>", "([Ljava/lang/Object;)V", null, null)
        constructor.visitCode()
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitMethodInsn(INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitVarInsn(ALOAD, 1)
        constructor.visitFieldInsn(PUTFIELD, name, "env", "[Ljava/lang/Object;")
        constructor.visitInsn(RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()
        val visitor = writer.visitMethod(ACC_PUBLIC, "run", "(${CONT_DESCRIPTOR})${STEP_DESCRIPTOR}", null, null)
        visitor.visitCode()
        val env = context.temporary()
        visitor.visitVarInsn(ALOAD, 0)
        visitor.visitFieldInsn(GETFIELD, name, "env", "[Ljava/lang/Object;")
        visitor.visitVarInsn(ASTORE, env)
        captured.forEach { (_, slot) ->
            visitor.visitVarInsn(ALOAD, env)
            pushInt(visitor, slot - context.captureBase)
            visitor.visitInsn(AALOAD)
            visitor.visitVarInsn(ASTORE, slot)
        }
        context.contSlot = context.temporary()
        visitor.visitVarInsn(ALOAD, 1)
        visitor.visitVarInsn(ASTORE, context.contSlot)
        emitCpsTerm(visitor, term, context)
        visitor.visitMaxs(0, 0)
        visitor.visitEnd()
        writer.visitEnd()
        generated[name] = writer.toByteArray()
        return context
    }

    private fun clauseClass(clause: ClauseTerm, enclosing: Context): Context {
        val owner = enclosing.className ?: throw JvmBackendException("Missing clause owner (TODO)")
        val name = "$owner\$clause${generatedCounter++}"
        val context = nestedContext(name, enclosing, 4)
        val captured = LinkedHashMap(context.slots)
        val writer = writer()
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, name, null, OBJECT, arrayOf(CLAUSE))
        writer.visitField(ACC_PRIVATE, "env", "[Ljava/lang/Object;", null, null).visitEnd()
        val constructor = writer.visitMethod(ACC_PUBLIC, "<init>", "([Ljava/lang/Object;)V", null, null)
        constructor.visitCode()
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitMethodInsn(INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitVarInsn(ALOAD, 1)
        constructor.visitFieldInsn(PUTFIELD, name, "env", "[Ljava/lang/Object;")
        constructor.visitInsn(RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()
        val visitor = writer.visitMethod(ACC_PUBLIC, "invoke", "([Ljava/lang/Object;${CONT_DESCRIPTOR}${FRAME_DESCRIPTOR})${STEP_DESCRIPTOR}", null, null)
        visitor.visitCode()
        val env = context.temporary()
        visitor.visitVarInsn(ALOAD, 0)
        visitor.visitFieldInsn(GETFIELD, name, "env", "[Ljava/lang/Object;")
        visitor.visitVarInsn(ASTORE, env)
        captured.forEach { (_, slot) ->
            visitor.visitVarInsn(ALOAD, env)
            pushInt(visitor, slot - context.captureBase)
            visitor.visitInsn(AALOAD)
            visitor.visitVarInsn(ASTORE, slot)
        }
        context.contSlot = context.temporary()
        context.frameSlot = context.temporary()
        context.slots["\$frame"] = context.frameSlot
        captured["\$frame"] = context.frameSlot
        visitor.visitVarInsn(ALOAD, 3)
        visitor.visitVarInsn(ASTORE, context.frameSlot)
        visitor.visitTypeInsn(NEW, "dev/natsu/backend/runtime/HandlerExit")
        visitor.visitInsn(DUP)
        visitor.visitVarInsn(ALOAD, context.frameSlot)
        visitor.visitMethodInsn(INVOKESPECIAL, "dev/natsu/backend/runtime/HandlerExit", "<init>", "(${FRAME_DESCRIPTOR})V", false)
        visitor.visitVarInsn(ASTORE, context.contSlot)
        context.resumeSlot = context.temporary()
        context.slots["\$resume"] = context.resumeSlot
        captured["\$resume"] = context.resumeSlot
        visitor.visitVarInsn(ALOAD, 2)
        visitor.visitVarInsn(ASTORE, context.resumeSlot)
        context.envSize = context.nextSlot
        clause.params.forEachIndexed { index, parameter ->
            visitor.visitVarInsn(ALOAD, 1)
            pushInt(visitor, index)
            visitor.visitInsn(AALOAD)
            visitor.visitVarInsn(ASTORE, context.allocate(parameter))
        }
        emitCpsTerm(visitor, clause.body, context)
        visitor.visitMaxs(0, 0)
        visitor.visitEnd()
        writer.visitEnd()
        generated[name] = writer.toByteArray()
        return context
    }

    private fun emitCaptureEnv(visitor: MethodVisitor, current: Context, target: Context) {
        val base = target.captureBase
        pushInt(visitor, (target.envSize - base).coerceAtLeast(0))
        visitor.visitTypeInsn(ANEWARRAY, OBJECT)
        target.slots.forEach { (name, slot) ->
            if (slot >= target.envSize) return@forEach
            val source = current.slots[name]
            if (source != null) {
                visitor.visitInsn(DUP)
                pushInt(visitor, slot - base)
                visitor.visitVarInsn(ALOAD, source)
                visitor.visitInsn(AASTORE)
            } else if (name == "\$self" && current.instance) {
                visitor.visitInsn(DUP)
                pushInt(visitor, slot - base)
                visitor.visitVarInsn(ALOAD, 0)
                visitor.visitInsn(AASTORE)
            }
        }
    }

    private fun buildClauses(visitor: MethodVisitor, clauses: List<ClauseTerm>, context: Context): Int {
        val map = context.temporary()
        visitor.visitTypeInsn(NEW, "java/util/LinkedHashMap")
        visitor.visitInsn(DUP)
        visitor.visitMethodInsn(INVOKESPECIAL, "java/util/LinkedHashMap", "<init>", "()V", false)
        visitor.visitVarInsn(ASTORE, map)
        clauses.forEach { clause ->
            val clauseContext = clauseClass(clause, context)
            val name = clauseContext.className ?: throw JvmBackendException("Missing clause owner (TODO)")
            visitor.visitVarInsn(ALOAD, map)
            visitor.visitLdcInsn(clause.operation)
            visitor.visitTypeInsn(NEW, name)
            visitor.visitInsn(DUP)
            emitCaptureEnv(visitor, context, clauseContext)
            visitor.visitMethodInsn(INVOKESPECIAL, name, "<init>", "([Ljava/lang/Object;)V", false)
            visitor.visitMethodInsn(INVOKEVIRTUAL, "java/util/LinkedHashMap", "put", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false)
            visitor.visitInsn(POP)
        }
        return map
    }

    private fun emitCpsHandle(visitor: MethodVisitor, term: HandleTerm, context: Context) {        val map = buildClauses(visitor, term.clauses, context)
        val bodyContext = continuationClass(term.body, term.result, context)
        val bodyName = bodyContext.className ?: throw JvmBackendException("Missing continuation owner (TODO)")
        val actionContext = actionClass(term.action, context)
        val actionName = actionContext.className ?: throw JvmBackendException("Missing action owner (TODO)")
        visitor.visitTypeInsn(NEW, FRAME)
        visitor.visitInsn(DUP)
        visitor.visitVarInsn(ALOAD, map)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "currentHandlers", "()${FRAME_DESCRIPTOR}", false)
        visitor.visitTypeInsn(NEW, bodyName)
        visitor.visitInsn(DUP)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "currentHandlers", "()${FRAME_DESCRIPTOR}", false)
        visitor.visitVarInsn(ALOAD, context.contSlot)
        emitCaptureEnv(visitor, context, bodyContext)
        visitor.visitMethodInsn(INVOKESPECIAL, bodyName, "<init>", "(${FRAME_DESCRIPTOR}${CONT_DESCRIPTOR}[Ljava/lang/Object;)V", false)
        pushInt(visitor, if (term.singleShot) 1 else 0)
        visitor.visitMethodInsn(INVOKESPECIAL, FRAME, "<init>", "(Ljava/util/Map;${FRAME_DESCRIPTOR}${CONT_DESCRIPTOR}Z)V", false)
        visitor.visitTypeInsn(NEW, actionName)
        visitor.visitInsn(DUP)
        emitCaptureEnv(visitor, context, actionContext)
        visitor.visitMethodInsn(INVOKESPECIAL, actionName, "<init>", "([Ljava/lang/Object;)V", false)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "handle", "(${FRAME_DESCRIPTOR}Ldev/natsu/backend/runtime/ActionBody;)${STEP_DESCRIPTOR}", false)
        visitor.visitInsn(ARETURN)
    }

    private fun closureClass(closure: CpsClosure, enclosing: Context): Context {
        val owner = enclosing.className ?: throw JvmBackendException("Missing closure owner (TODO)")
        val name = "$owner\$fn${generatedCounter++}"
        val direct = closure.abi == Abi.DIRECT
        val context = nestedContext(name, enclosing, if (direct) 2 else 3)
        val captured = LinkedHashMap(context.slots)
        val writer = writer()
        val interfaces = if (direct) arrayOf(NATSU_FUNCTION) else arrayOf(NATSU_CPS_FUNCTION)
        writer.visit(V1_8, ACC_PUBLIC or ACC_SUPER, name, null, OBJECT, interfaces)
        writer.visitField(ACC_PRIVATE, "env", "[Ljava/lang/Object;", null, null).visitEnd()
        if (closure.selfName != null) {
            writer.visitField(ACC_PUBLIC, "self", closureInterfaceDescriptor(closure.abi), null, null).visitEnd()
        }
        val constructor = writer.visitMethod(ACC_PUBLIC, "<init>", "([Ljava/lang/Object;)V", null, null)
        constructor.visitCode()
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitMethodInsn(INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        constructor.visitVarInsn(ALOAD, 0)
        constructor.visitVarInsn(ALOAD, 1)
        constructor.visitFieldInsn(PUTFIELD, name, "env", "[Ljava/lang/Object;")
        constructor.visitInsn(RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()
        if (direct) {
            val visitor = writer.visitMethod(ACC_PUBLIC, "invoke", "([Ljava/lang/Object;)Ljava/lang/Object;", null, null)
            visitor.visitCode()
            restoreEnvironment(visitor, name, context, captured)
            bindArguments(visitor, closure.params, context, 1)
            bindPrimitiveParameters(visitor, closure.params, context)
            preparePrimitiveLocals(visitor, closure.body, context)
            bindSelfClosure(visitor, closure, context)
            if (closure.tailrec && closure.selfName != null) {
                startTailrec(visitor, context, closure.selfName, closure.params)
            }
            emitTerm(visitor, closure.body, context, valueMode = false)
            visitor.visitMaxs(0, 0)
            visitor.visitEnd()
        } else {
            val visitor = writer.visitMethod(ACC_PUBLIC, "invoke", "([Ljava/lang/Object;${CONT_DESCRIPTOR})${STEP_DESCRIPTOR}", null, null)
            visitor.visitCode()
            restoreEnvironment(visitor, name, context, captured)
            bindArguments(visitor, closure.params, context, 1)
            bindPrimitiveParameters(visitor, closure.params, context)
            preparePrimitiveLocals(visitor, closure.body, context)
            bindSelfClosure(visitor, closure, context)
            context.contSlot = context.temporary()
            visitor.visitVarInsn(ALOAD, 2)
            visitor.visitVarInsn(ASTORE, context.contSlot)
            emitCpsTerm(visitor, closure.body, context)
            visitor.visitMaxs(0, 0)
            visitor.visitEnd()
        }
        writer.visitEnd()
        generated[name] = writer.toByteArray()
        return context
    }

    private fun restoreEnvironment(visitor: MethodVisitor, name: String, context: Context, captured: Map<String, Int>) {
        val env = context.temporary()
        visitor.visitVarInsn(ALOAD, 0)
        visitor.visitFieldInsn(GETFIELD, name, "env", "[Ljava/lang/Object;")
        visitor.visitVarInsn(ASTORE, env)
        captured.forEach { (_, slot) ->
            visitor.visitVarInsn(ALOAD, env)
            pushInt(visitor, slot - context.captureBase)
            visitor.visitInsn(AALOAD)
            visitor.visitVarInsn(ASTORE, slot)
        }
    }

    private fun bindArguments(visitor: MethodVisitor, params: List<CpsParam>, context: Context, arraySlot: Int) {
        params.forEachIndexed { index, parameter ->
            visitor.visitVarInsn(ALOAD, arraySlot)
            pushInt(visitor, index)
            visitor.visitInsn(AALOAD)
            visitor.visitVarInsn(ASTORE, context.allocate(parameter.name))
        }
    }

    private fun bindSelfClosure(visitor: MethodVisitor, closure: CpsClosure, context: Context) {
        val name = closure.selfName ?: return
        val owner = context.className ?: return
        visitor.visitVarInsn(ALOAD, 0)
        visitor.visitFieldInsn(GETFIELD, owner, "self", closureInterfaceDescriptor(closure.abi))
        visitor.visitVarInsn(ASTORE, context.allocate(name))
    }

    private fun closureInterfaceDescriptor(abi: Abi): String =
        if (abi == Abi.DIRECT) "Ldev/natsu/backend/runtime/NatsuFunction;" else "Ldev/natsu/backend/runtime/NatsuCpsFunction;"

    private fun emitHandleDirect(visitor: MethodVisitor, term: HandleTerm, context: Context) {
        val map = buildClauses(visitor, term.clauses, context)
        val frame = context.temporary()
        visitor.visitTypeInsn(NEW, FRAME)
        visitor.visitInsn(DUP)
        visitor.visitVarInsn(ALOAD, map)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "currentHandlers", "()${FRAME_DESCRIPTOR}", false)
        visitor.visitTypeInsn(NEW, DONE_CONT)
        visitor.visitInsn(DUP)
        visitor.visitMethodInsn(INVOKESPECIAL, DONE_CONT, "<init>", "()V", false)
        pushInt(visitor, if (term.singleShot) 1 else 0)
        visitor.visitMethodInsn(INVOKESPECIAL, FRAME, "<init>", "(Ljava/util/Map;${FRAME_DESCRIPTOR}${CONT_DESCRIPTOR}Z)V", false)
        visitor.visitVarInsn(ASTORE, frame)
        val actionContext = actionClass(term.action, context)
        val actionName = actionContext.className ?: throw JvmBackendException("Missing action owner (TODO)")
        visitor.visitVarInsn(ALOAD, frame)
        visitor.visitTypeInsn(NEW, actionName)
        visitor.visitInsn(DUP)
        emitCaptureEnv(visitor, context, actionContext)
        visitor.visitMethodInsn(INVOKESPECIAL, actionName, "<init>", "([Ljava/lang/Object;)V", false)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "runHandle", "(${FRAME_DESCRIPTOR}Ldev/natsu/backend/runtime/ActionBody;)Ljava/lang/Object;", false)
    }

    private fun emitCpsStateLet(visitor: MethodVisitor, term: StateLetTerm, context: Context) {
        emitCpsValueTerm(visitor, term.initial, context)
        val initial = context.temporary()
        visitor.visitVarInsn(ASTORE, initial)
        visitor.visitLdcInsn(term.name)
        visitor.visitVarInsn(ALOAD, initial)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "statePush", "(Ljava/lang/String;${OBJECT_DESCRIPTOR})V", false)
        visitor.visitTypeInsn(NEW, "dev/natsu/backend/runtime/StateExitCont")
        visitor.visitInsn(DUP)
        visitor.visitLdcInsn(term.name)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "currentHandlers", "()${FRAME_DESCRIPTOR}", false)
        visitor.visitVarInsn(ALOAD, context.contSlot)
        visitor.visitMethodInsn(INVOKESPECIAL, "dev/natsu/backend/runtime/StateExitCont", "<init>", "(Ljava/lang/String;${FRAME_DESCRIPTOR}${CONT_DESCRIPTOR})V", false)
        visitor.visitVarInsn(ASTORE, context.contSlot)
        emitCpsTerm(visitor, term.body, context)
    }

    private fun emitCpsValueTerm(visitor: MethodVisitor, term: Term, context: Context) {
        when (term) {
            is ReturnTerm    -> emitBoxed(visitor, term.atom, context)
            is LetTerm       -> {
                emitBoxed(visitor, term.atom, context)
                visitor.visitVarInsn(ASTORE, context.allocate(term.name))
                emitCpsValueTerm(visitor, term.body, context)
            }
            is IfTerm        -> {
                val elseLabel = Label()
                val end = Label()
                emitCondition(visitor, term.condition, context)
                visitor.visitJumpInsn(IFEQ, elseLabel)
                emitCpsValueTerm(visitor, term.thenTerm, context)
                visitor.visitJumpInsn(GOTO, end)
                visitor.visitLabel(elseLabel)
                emitCpsValueTerm(visitor, term.elseTerm, context)
                visitor.visitLabel(end)
            }
            is MatchTerm     -> emitCpsValueMatch(visitor, term, context)
            is CallTerm      -> {
                if (targetAbi(term.target) != Abi.DIRECT) throw JvmBackendException("Effectful call in value position is not implemented yet (TODO)")
                emitDirectInvocation(visitor, term.target, term.arguments, context, term.span)
                when (val continuation = term.continuation) {
                    is ContLam -> {
                        visitor.visitVarInsn(ASTORE, context.allocate(continuation.param))
                        emitCpsValueTerm(visitor, continuation.body, context)
                    }
                    is ContVar -> throw JvmBackendException("Continuation variable in value position (TODO)")
                }
            }
            is StateSetTerm  -> {
                visitor.visitLdcInsn(term.name)
                emitBoxed(visitor, term.value, context)
                emitSpan(visitor, term.span, context.namespace)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "stateSet", "(Ljava/lang/String;${OBJECT_DESCRIPTOR}Ljava/lang/String;II)V", false)
                emitCpsValueTerm(visitor, term.continuation, context)
            }
            else             -> throw JvmBackendException("Effectful expression in value position is not implemented yet (TODO)")
        }
    }

    private fun emitCpsValueMatch(visitor: MethodVisitor, term: MatchTerm, context: Context) {
        val scrutinee = context.temporary()
        emitBoxed(visitor, term.scrutinee, context)
        visitor.visitVarInsn(ASTORE, scrutinee)
        val end = Label()
        term.branches.forEach { branch ->
            val next = Label()
            branch.pattern?.let { emitPattern(visitor, it, context, scrutinee, next) }
            branch.guard?.let { guard ->
                emitCpsValueTerm(visitor, guard, context)
                emitBooleanTest(visitor)
                visitor.visitJumpInsn(IFEQ, next)
            }
            emitCpsValueTerm(visitor, branch.body, context)
            visitor.visitJumpInsn(GOTO, end)
            visitor.visitLabel(next)
        }
        emitSpan(visitor, term.span, context.namespace)
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "noMatch", "(Ljava/lang/String;II)Ljava/lang/Object;", false)
        visitor.visitJumpInsn(GOTO, end)
        visitor.visitLabel(end)
    }

    private fun emitThrow(visitor: MethodVisitor, term: ThrowTerm, context: Context) {
        visitor.visitTypeInsn(NEW, THROW)
        visitor.visitInsn(DUP)
        emitBoxed(visitor, term.value, context)
        emitSpan(visitor, term.span, context.namespace)
        visitor.visitMethodInsn(INVOKESPECIAL, THROW, "<init>", "(${OBJECT_DESCRIPTOR}Ljava/lang/String;II)V", false)
        visitor.visitInsn(ATHROW)
    }

    private fun emitArray(visitor: MethodVisitor, arguments: List<Atom>, context: Context) {
        pushInt(visitor, arguments.size)
        visitor.visitTypeInsn(ANEWARRAY, OBJECT)
        arguments.forEachIndexed { index, argument ->
            visitor.visitInsn(DUP)
            pushInt(visitor, index)
            emitBoxed(visitor, argument, context)
            visitor.visitInsn(AASTORE)
        }
    }

    private fun emitSelf(visitor: MethodVisitor, context: Context) {
        if (context.selfSlot >= 0) visitor.visitVarInsn(ALOAD, context.selfSlot)
        else visitor.visitVarInsn(ALOAD, 0)
    }

    private val localParents = mutableMapOf<String, String>()

    private fun superOwner(target: SuperCall): String
        = target.traitOwner ?: classes[target.enclosing]?.parent?.name
            ?: localParents[target.enclosing]
            ?: throw JvmBackendException("Cannot resolve super for '${target.enclosing}' (TODO)")

    private fun emitDirectCpsInvocation(visitor: MethodVisitor,
                                        target: CallTarget,
                                        arguments: List<Atom>,
                                        context: Context) {
        val receiver = (target as? MethodCall)?.receiver
        val hasReceiver = target is MethodCall || target is SuperCall
        val count = arguments.size + if (hasReceiver) 1 else 0
        val array = context.temporary()
        pushInt(visitor, count)
        visitor.visitTypeInsn(ANEWARRAY, OBJECT)
        visitor.visitVarInsn(ASTORE, array)
        var index = 0
        if (target is MethodCall && receiver != null) {
            visitor.visitVarInsn(ALOAD, array)
            pushInt(visitor, 0)
            emitBoxed(visitor, receiver, context)
            visitor.visitInsn(AASTORE)
            index = 1
        } else if (target is SuperCall) {
            visitor.visitVarInsn(ALOAD, array)
            pushInt(visitor, 0)
            visitor.visitVarInsn(ALOAD, 0)
            visitor.visitInsn(AASTORE)
            index = 1
        }
        arguments.forEach { argument ->
            visitor.visitVarInsn(ALOAD, array)
            pushInt(visitor, index++)
            emitBoxed(visitor, argument, context)
            visitor.visitInsn(AASTORE)
        }
        when (target) {
            is StaticCall   -> {
                for (position in 0 until count) {
                    pushObject(visitor, array, position)
                }
                visitor.visitTypeInsn(NEW, DONE_CONT)
                visitor.visitInsn(DUP)
                visitor.visitMethodInsn(INVOKESPECIAL, DONE_CONT, "<init>", "()V", false)
                visitor.visitMethodInsn(INVOKESTATIC,
                                        JvmNames.module(namespace(target.name)),
                                        local(target.name),
                                        cpsMethodDescriptor(count),
                                        false)
            }
            is MethodCall   -> {
                pushObject(visitor, array, 0)
                visitor.visitTypeInsn(CHECKCAST, internal(target.traitOwner ?: target.owner))
                for (position in 1 until count) {
                    pushObject(visitor, array, position)
                }
                visitor.visitTypeInsn(NEW, DONE_CONT)
                visitor.visitInsn(DUP)
                visitor.visitMethodInsn(INVOKESPECIAL, DONE_CONT, "<init>", "()V", false)
                if (target.traitOwner != null) {
                    visitor.visitMethodInsn(INVOKEINTERFACE, internal(target.traitOwner), target.name, cpsMethodDescriptor(count - 1), true)
                } else {
                    visitor.visitMethodInsn(INVOKEVIRTUAL, internal(target.owner), target.name, cpsMethodDescriptor(count - 1), false)
                }
            }
            is SuperCall    -> {
                pushObject(visitor, array, 0)
                visitor.visitTypeInsn(CHECKCAST, internal(superOwner(target)))
                for (position in 1 until count) {
                    pushObject(visitor, array, position)
                }
                visitor.visitTypeInsn(NEW, DONE_CONT)
                visitor.visitInsn(DUP)
                visitor.visitMethodInsn(INVOKESPECIAL, DONE_CONT, "<init>", "()V", false)
                visitor.visitMethodInsn(INVOKESPECIAL, internal(superOwner(target)), target.name, cpsMethodDescriptor(count - 1), target.traitOwner != null)
            }
            is FunctionCall -> {
                emitBoxed(visitor, target.callee, context)
                visitor.visitTypeInsn(CHECKCAST, NATSU_CPS_FUNCTION)
                visitor.visitVarInsn(ALOAD, array)
                visitor.visitTypeInsn(NEW, DONE_CONT)
                visitor.visitInsn(DUP)
                visitor.visitMethodInsn(INVOKESPECIAL, DONE_CONT, "<init>", "()V", false)
                visitor.visitMethodInsn(INVOKEINTERFACE,
                                        NATSU_CPS_FUNCTION,
                                        "invoke",
                                        "([Ljava/lang/Object;${CONT_DESCRIPTOR})${STEP_DESCRIPTOR}",
                                        true)
            }
            else            -> throw JvmBackendException("Target has no direct CPS bridge (TODO)")
        }
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "run", "(${STEP_DESCRIPTOR})Ljava/lang/Object;", false)
    }

    private fun emitDirectInvocation(visitor: MethodVisitor,
                                     target: CallTarget,
                                     arguments: List<Atom>,
                                     context: Context,
                                     span: Span? = null) {
        if (targetAbi(target) == Abi.CPS) {
            emitDirectCpsInvocation(visitor, target, arguments, context)
            return
        }
        when (target) {
            is StaticCall         -> {
                val signature = functions[target.name]
                emitArguments(visitor, arguments, signature?.params, erased = false, context)
                val descriptor = signature?.let { directDescriptor(it.params, it.resultType) }
                    ?: methodDescriptor(arguments.size)
                visitor.visitMethodInsn(INVOKESTATIC,
                                        JvmNames.module(namespace(target.name)),
                                        local(target.name),
                                        descriptor,
                                        false)
                boxReturn(visitor, signature?.resultType)
            }
            is BuiltinCall        -> emitBuiltin(visitor, target, arguments, context, span)
            is ClassConstruction  -> {
                val internal = internal(target.name)
                visitor.visitTypeInsn(NEW, internal)
                visitor.visitInsn(DUP)
                arguments.forEach { emitBoxed(visitor, it, context) }
                visitor.visitMethodInsn(INVOKESPECIAL, internal, "<init>", constructorDescriptor(arguments.size), false)
            }
            is ExposeCall         -> {
                val internal = internal(target.name)
                arguments.forEach { emitBoxed(visitor, it, context) }
                visitor.visitMethodInsn(INVOKESTATIC, internal, "create", methodDescriptor(arguments.size), false)
            }
            is ExposeLiteralCall  -> {
                val literal = target.literal
                val internal = internal(literal.owner)
                exposeLiteralClass(literal)
                visitor.visitTypeInsn(NEW, internal)
                visitor.visitInsn(DUP)
                emitArray(visitor, literal.captures, context)
                arguments.forEach { emitBoxed(visitor, it, context) }
                visitor.visitMethodInsn(INVOKESPECIAL,
                                        internal,
                                        "<init>",
                                        "([Ljava/lang/Object;" + OBJECT_DESCRIPTOR.repeat(literal.params.size) + ")V",
                                        false)
            }
            is EnumConstruction   -> {
                arguments.forEach { emitBoxed(visitor, it, context) }
                val info = enumCase(target.enumName, target.tag)
                visitor.visitMethodInsn(INVOKESTATIC,
                                        internal(info.enumName),
                                        local(info.case.name),
                                        methodDescriptor(arguments.size),
                                        false)
            }
            is MethodCall         -> {
                val owner = target.traitOwner ?: target.owner
                val signature = methodSignature(owner, target.name)
                val erased = isErased(owner, target.name)
                emitBoxed(visitor, target.receiver, context)
                visitor.visitTypeInsn(CHECKCAST, internal(owner))
                emitArguments(visitor, arguments, signature?.params, erased, context)
                val descriptor = callDescriptor(owner, target.name, signature, arguments.size)
                if (target.traitOwner != null) {
                    visitor.visitMethodInsn(INVOKEINTERFACE, internal(owner), target.name, descriptor, true)
                } else {
                    visitor.visitMethodInsn(INVOKEVIRTUAL, internal(owner), target.name, descriptor, false)
                }
                if (!erased) boxReturn(visitor, signature?.resultType)
            }
            is SuperCall          -> {
                val owner = superOwner(target)
                val signatureOwner = target.traitOwner ?: owner
                val signature = methodSignature(signatureOwner, target.name)
                val erased = isErased(signatureOwner, target.name)
                emitSelf(visitor, context)
                emitArguments(visitor, arguments, signature?.params, erased, context)
                val descriptor = callDescriptor(signatureOwner, target.name, signature, arguments.size)
                visitor.visitMethodInsn(INVOKESPECIAL, internal(owner), target.name, descriptor, target.traitOwner != null)
                if (!erased) boxReturn(visitor, signature?.resultType)
            }
            is FunctionCall        -> {
                emitBoxed(visitor, target.callee, context)
                if (target.abi == Abi.DIRECT) {
                    visitor.visitTypeInsn(CHECKCAST, NATSU_FUNCTION)
                    emitArray(visitor, arguments, context)
                    visitor.visitMethodInsn(INVOKEINTERFACE, NATSU_FUNCTION, "invoke", "([Ljava/lang/Object;)Ljava/lang/Object;", true)
                } else {
                    visitor.visitTypeInsn(CHECKCAST, NATSU_CPS_FUNCTION)
                    emitArray(visitor, arguments, context)
                    visitor.visitTypeInsn(NEW, DONE_CONT)
                    visitor.visitInsn(DUP)
                    visitor.visitMethodInsn(INVOKESPECIAL, DONE_CONT, "<init>", "()V", false)
                    visitor.visitMethodInsn(INVOKEINTERFACE,
                                            NATSU_CPS_FUNCTION,
                                            "invoke",
                                            "([Ljava/lang/Object;${CONT_DESCRIPTOR})${STEP_DESCRIPTOR}",
                                            true)
                    visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "run", "(${STEP_DESCRIPTOR})Ljava/lang/Object;", false)
                }
            }
        }
    }

    private fun emitArguments(visitor: MethodVisitor,
                              arguments: List<Atom>,
                              parameters: List<CpsParam>?,
                              erased: Boolean,
                              context: Context) {
        arguments.forEachIndexed { index, atom ->
            if (erased) emitBoxed(visitor, atom, context)
            else emitCallArgument(visitor, atom, parameters?.getOrNull(index), context)
        }
    }

    private fun emitCallArgument(visitor: MethodVisitor, atom: Atom, parameter: CpsParam?, context: Context) {
        val kind = parameter?.let { if (it.byName) null else primitiveKind(it.type) }
        if (kind != null) emitRaw(visitor, atom, kind, context) else emitBoxed(visitor, atom, context)
    }

    private fun boxReturn(visitor: MethodVisitor, type: Type?) {
        val kind = type?.let { primitiveKind(it) } ?: return
        boxPrimitive(visitor, kind)
    }

    private fun emitContinuation(visitor: MethodVisitor, continuation: Cont, context: Context, valueMode: Boolean) {
        when (continuation) {
            is ContLam -> {
                visitor.visitVarInsn(ASTORE, context.allocate(continuation.param))
                emitTerm(visitor, continuation.body, context, valueMode)
            }
            is ContVar ->
                throw JvmBackendException("Continuation variables need the CPS ABI, which is not implemented yet (TODO)")
        }
    }

    private fun enumCase(enumName: String, tag: Int): CaseInfo
        = enumCases.values.firstOrNull { it.enumName == enumName && it.tag == tag }
            ?: throw JvmBackendException("Unknown enum constructor '$enumName#$tag' (TODO)")

    private fun emitBuiltin(visitor: MethodVisitor,
                            target: BuiltinCall,
                            arguments: List<Atom>,
                            context: Context,
                            span: Span?) {
        when (target.name) {
            "println" -> {
                arguments.forEach { emitBoxed(visitor, it, context) }
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "println", "(Ljava/lang/Object;)V", false)
                visitor.visitInsn(ACONST_NULL)
            }
            "print"   -> {
                arguments.forEach { emitBoxed(visitor, it, context) }
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "print", "(Ljava/lang/Object;)V", false)
                visitor.visitInsn(ACONST_NULL)
            }
            "readln"  -> visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "readln", "()Ljava/lang/String;", false)
            "panic"   -> {
                arguments.forEach { emitBoxed(visitor, it, context) }
                emitSpan(visitor, span, context.namespace)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "panic", "(Ljava/lang/Object;Ljava/lang/String;II)Ljava/lang/Object;", false)
            }
        }
    }

    private fun emitAtom(visitor: MethodVisitor, atom: Atom, context: Context) {
        when (atom) {
            is UnitAtom         -> visitor.visitInsn(ACONST_NULL)
            is IntAtom          -> pushLong(visitor, atom.value)
            is DoubleAtom       -> visitor.visitLdcInsn(atom.value)
            is BoolAtom         -> visitor.visitInsn(if (atom.value) ICONST_1 else ICONST_0)
            is CharAtom         -> {
                pushInt(visitor, atom.value.code)
                visitor.visitMethodInsn(INVOKESTATIC, "java/lang/Character", "valueOf", "(C)Ljava/lang/Character;", false)
            }
            is StringAtom       -> emitString(visitor, atom, context)
            is VarAtom          -> emitVariable(visitor, atom, context)
            is GlobalAtom       -> {
                emitGlobal(visitor, atom)
                unboxIfPrimitive(visitor, atom.type)
            }
            is ObjectAtom       -> {
                val internal = objectInternal(atom.objectName)
                visitor.visitFieldInsn(GETSTATIC, internal, "INSTANCE", "L${internal};")
            }
            is ExposeAtom       -> {
                val internal = internal(atom.exposeName)
                visitor.visitFieldInsn(GETSTATIC, internal, "INSTANCE", "L${internal};")
            }
            is ObjectLiteralAtom -> {
                val internal = internal(atom.literal.owner)
                objectLiteralClass(atom.literal)
                visitor.visitTypeInsn(NEW, internal)
                visitor.visitInsn(DUP)
                emitArray(visitor, atom.literal.captures, context)
                atom.literal.parentArguments.forEach { emitBoxed(visitor, it, context) }
                visitor.visitMethodInsn(INVOKESPECIAL,
                                        internal,
                                        "<init>",
                                        "([Ljava/lang/Object;" + OBJECT_DESCRIPTOR.repeat(atom.literal.parentArguments.size) + ")V",
                                        false)
            }
            is ExposeLiteralAtom -> {
                val internal = internal(atom.literal.owner)
                exposeLiteralClass(atom.literal)
                visitor.visitTypeInsn(NEW, internal)
                visitor.visitInsn(DUP)
                emitArray(visitor, atom.literal.captures, context)
                visitor.visitMethodInsn(INVOKESPECIAL, internal, "<init>", "([Ljava/lang/Object;)V", false)
            }
            is SelfAtom         -> emitSelf(visitor, context)
            is StateGetAtom     -> {
                visitor.visitLdcInsn(atom.name)
                emitSpan(visitor, atom.span, context.namespace)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "stateGet", "(Ljava/lang/String;Ljava/lang/String;II)Ljava/lang/Object;", false)
                unboxIfPrimitive(visitor, atom.type)
            }
            is ClosureAtom      -> {
                val closureContext = closureClass(atom.closure, context)
                val name = closureContext.className ?: throw JvmBackendException("Missing closure owner (TODO)")
                val self = atom.closure.selfName != null
                visitor.visitTypeInsn(NEW, name)
                visitor.visitInsn(DUP)
                emitCaptureEnv(visitor, context, closureContext)
                visitor.visitMethodInsn(INVOKESPECIAL, name, "<init>", "([Ljava/lang/Object;)V", false)
                if (self) {
                    val temporary = context.temporary()
                    visitor.visitVarInsn(ASTORE, temporary)
                    visitor.visitVarInsn(ALOAD, temporary)
                    visitor.visitVarInsn(ALOAD, temporary)
                    visitor.visitFieldInsn(PUTFIELD, name, "self", closureInterfaceDescriptor(atom.closure.abi))
                    visitor.visitVarInsn(ALOAD, temporary)
                }
            }
            is LazyAtom         -> {
                val closureContext = closureClass(atom.closure, context)
                val name = closureContext.className ?: throw JvmBackendException("Missing closure owner (TODO)")
                val temporary = context.temporary()
                visitor.visitTypeInsn(NEW, name)
                visitor.visitInsn(DUP)
                emitCaptureEnv(visitor, context, closureContext)
                visitor.visitMethodInsn(INVOKESPECIAL, name, "<init>", "([Ljava/lang/Object;)V", false)
                visitor.visitVarInsn(ASTORE, temporary)
                visitor.visitTypeInsn(NEW, "dev/natsu/backend/runtime/LazyValue")
                visitor.visitInsn(DUP)
                visitor.visitVarInsn(ALOAD, temporary)
                visitor.visitMethodInsn(INVOKESPECIAL,
                                        "dev/natsu/backend/runtime/LazyValue",
                                        "<init>",
                                        "(Ldev/natsu/backend/runtime/NatsuCpsFunction;)V",
                                        false)
            }
            is ForceAtom       -> {
                emitBoxed(visitor, atom.value, context)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "forceValue", "(Ljava/lang/Object;)Ljava/lang/Object;", false)
                unboxIfPrimitive(visitor, atom.type)
            }
            is TupleAtom        -> emitTuple(visitor, atom, context)
            is EnumAtom         -> {
                atom.arguments.forEach { emitBoxed(visitor, it, context) }
                val info = enumCase(atom.enumName, atom.tag)
                visitor.visitMethodInsn(INVOKESTATIC,
                                        internal(info.enumName),
                                        local(info.case.name),
                                        methodDescriptor(atom.arguments.size),
                                        false)
            }
            is FieldAtom        -> {
                emitBoxed(visitor, atom.receiver, context)
                visitor.visitTypeInsn(CHECKCAST, internal(atom.owner))
                visitor.visitFieldInsn(GETFIELD, internal(atom.owner), atom.name, OBJECT_DESCRIPTOR)
                unboxIfPrimitive(visitor, atom.type)
            }
            is IndexAtom        -> {
                emitBoxed(visitor, atom.receiver, context)
                visitor.visitTypeInsn(CHECKCAST, "[Ljava/lang/Object;")
                pushInt(visitor, atom.index)
                visitor.visitInsn(AALOAD)
                unboxIfPrimitive(visitor, atom.type)
            }
            is PrimAtom         -> emitPrim(visitor, atom, context)
            is BoxAtom          -> emitBoxed(visitor, atom.value, context)
            is UnboxAtom        -> {
                val kind = primitiveKind(atom.type)
                if (kind != null) emitRaw(visitor, atom.value, kind, context)
                else emitBoxed(visitor, atom.value, context)
            }
            is CastAtom         -> {
                emitBoxed(visitor, atom.value, context)
                val name = typeName(atom.type)
                if (name != null && (name in classes || name in traits || name in enums)) {
                    visitor.visitTypeInsn(CHECKCAST, internal(name))
                }
            }
        }
    }

    private fun emitVariable(visitor: MethodVisitor, atom: VarAtom, context: Context) {
        val kind = primitiveKind(atom.type)
        val slot = context.primitiveSlots[atom.name]
        if (kind != null && slot != null && context.primitiveKinds[atom.name] == kind) {
            emitPrimitiveSlotLoad(visitor, kind, slot)
            return
        }
        visitor.visitVarInsn(ALOAD, context.slot(atom.name))
        if (kind != null) emitUnbox(visitor, kind)
    }

    private fun emitBoxed(visitor: MethodVisitor, atom: Atom, context: Context) {
        if (atom is VarAtom || atom is BoxAtom) {
            if (atom is VarAtom) visitor.visitVarInsn(ALOAD, context.slot(atom.name))
            else emitAtom(visitor, atom, context)
            return
        }
        if (atom is GlobalAtom || atom is FieldAtom || atom is IndexAtom ||
            atom is StateGetAtom || atom is ForceAtom) {
            emitStoredObject(visitor, atom, context)
            return
        }
        val kind = primitiveKind(atom.type)
        emitAtom(visitor, atom, context)
        if (kind != null) boxPrimitive(visitor, kind)
    }

    private fun emitStoredObject(visitor: MethodVisitor, atom: Atom, context: Context) {
        when (atom) {
            is GlobalAtom   -> emitGlobal(visitor, atom)
            is FieldAtom    -> {
                emitBoxed(visitor, atom.receiver, context)
                visitor.visitTypeInsn(CHECKCAST, internal(atom.owner))
                visitor.visitFieldInsn(GETFIELD, internal(atom.owner), atom.name, OBJECT_DESCRIPTOR)
            }
            is IndexAtom    -> {
                emitBoxed(visitor, atom.receiver, context)
                visitor.visitTypeInsn(CHECKCAST, "[Ljava/lang/Object;")
                pushInt(visitor, atom.index)
                visitor.visitInsn(AALOAD)
            }
            is StateGetAtom -> {
                visitor.visitLdcInsn(atom.name)
                emitSpan(visitor, atom.span, context.namespace)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "stateGet", "(Ljava/lang/String;Ljava/lang/String;II)Ljava/lang/Object;", false)
            }
            is ForceAtom    -> {
                emitBoxed(visitor, atom.value, context)
                visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "forceValue", "(Ljava/lang/Object;)Ljava/lang/Object;", false)
            }
            else            -> throw JvmBackendException("Atom is not stored as an object (TODO)")
        }
    }

    private fun emitRaw(visitor: MethodVisitor, atom: Atom, kind: PrimitiveKind, context: Context) {
        if (atom is VarAtom) {
            val slot = context.primitiveSlots[atom.name]
            if (slot != null && context.primitiveKinds[atom.name] == kind) {
                emitPrimitiveSlotLoad(visitor, kind, slot)
            } else {
                visitor.visitVarInsn(ALOAD, context.slot(atom.name))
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

    private fun emitCondition(visitor: MethodVisitor, atom: Atom, context: Context) {
        if (primitiveKind(atom.type) == PrimitiveKind.BOOLEAN) {
            emitRaw(visitor, atom, PrimitiveKind.BOOLEAN, context)
        } else {
            emitBoxed(visitor, atom, context)
            emitBooleanTest(visitor)
        }
    }

    private fun unboxIfPrimitive(visitor: MethodVisitor, type: Type) {
        val kind = primitiveKind(type) ?: return
        emitUnbox(visitor, kind)
    }

    private fun emitGlobal(visitor: MethodVisitor, atom: GlobalAtom) {
        enumCases[atom.name]?.let { info ->
            if (info.case.fields.isNotEmpty()) throw JvmBackendException("Cannot use '${atom.name}' as a value (TODO)")
            visitor.visitMethodInsn(INVOKESTATIC, internal(info.enumName), local(info.case.name), "()Ljava/lang/Object;", false)
            return
        }
        val (namespace, name) = JvmNames.split(atom.name)
        if (atom.name !in valueNames) throw JvmBackendException("Unknown value '${atom.name}' (TODO)")
        visitor.visitFieldInsn(GETSTATIC, JvmNames.module(namespace), name, OBJECT_DESCRIPTOR)
    }

    private fun emitTuple(visitor: MethodVisitor, atom: TupleAtom, context: Context) {
        pushInt(visitor, atom.elements.size)
        visitor.visitTypeInsn(ANEWARRAY, OBJECT)
        atom.elements.forEachIndexed { index, element ->
            visitor.visitInsn(DUP)
            pushInt(visitor, index)
            emitBoxed(visitor, element, context)
            visitor.visitInsn(AASTORE)
        }
    }

    private fun emitString(visitor: MethodVisitor, atom: StringAtom, context: Context) {
        if (atom.parts.size == 1 && atom.parts[0] is TextPart) {
            visitor.visitLdcInsn((atom.parts[0] as TextPart).text)
            return
        }
        visitor.visitTypeInsn(NEW, "java/lang/StringBuilder")
        visitor.visitInsn(DUP)
        visitor.visitMethodInsn(INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "()V", false)
        atom.parts.forEach { part ->
            when (part) {
                is TextPart          -> {
                    visitor.visitLdcInsn(part.text)
                    visitor.visitMethodInsn(INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false)
                }
                is InterpolationPart -> {
                    emitBoxed(visitor, part.atom, context)
                    visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, "render", "(Ljava/lang/Object;)Ljava/lang/String;", false)
                    visitor.visitMethodInsn(INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false)
                }
            }
        }
        visitor.visitMethodInsn(INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false)
    }

    private enum class PrimitiveKind { INT, DOUBLE, BOOLEAN }

    private fun primitiveKind(type: Type): PrimitiveKind? = when (typeName(type)) {
        "Int", "Long"   -> PrimitiveKind.INT
        "Double", "Float" -> PrimitiveKind.DOUBLE
        "Bool"          -> PrimitiveKind.BOOLEAN
        else            -> null
    }

    private fun emitUnbox(visitor: MethodVisitor, kind: PrimitiveKind) {
        when (kind) {
            PrimitiveKind.INT     -> {
                visitor.visitTypeInsn(CHECKCAST, "java/lang/Long")
                visitor.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Long", "longValue", "()J", false)
            }
            PrimitiveKind.DOUBLE  -> {
                visitor.visitTypeInsn(CHECKCAST, "java/lang/Double")
                visitor.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Double", "doubleValue", "()D", false)
            }
            PrimitiveKind.BOOLEAN -> {
                visitor.visitTypeInsn(CHECKCAST, "java/lang/Boolean")
                visitor.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Boolean", "booleanValue", "()Z", false)
            }
        }
    }

    private fun emitPrimitiveStore(visitor: MethodVisitor, kind: PrimitiveKind, slot: Int) {
        when (kind) {
            PrimitiveKind.INT     -> visitor.visitVarInsn(LSTORE, slot)
            PrimitiveKind.DOUBLE  -> visitor.visitVarInsn(DSTORE, slot)
            PrimitiveKind.BOOLEAN -> visitor.visitVarInsn(ISTORE, slot)
        }
    }

    private fun emitPrimitiveSlotLoad(visitor: MethodVisitor, kind: PrimitiveKind, slot: Int) {
        when (kind) {
            PrimitiveKind.INT     -> visitor.visitVarInsn(LLOAD, slot)
            PrimitiveKind.DOUBLE  -> visitor.visitVarInsn(DLOAD, slot)
            PrimitiveKind.BOOLEAN -> visitor.visitVarInsn(ILOAD, slot)
        }
    }

    private fun preparePrimitiveLocals(visitor: MethodVisitor, term: Term, context: Context) {
        val kinds = linkedMapOf<String, PrimitiveKind>()
        val conflicts = linkedSetOf<String>()
        collectPrimitiveLets(term, kinds, conflicts)
        kinds.keys.removeAll(conflicts)
        kinds.keys.removeAll(context.slots.keys)
        kinds.forEach { (name, kind) ->
            val slot = context.primitiveTemporary(kind)
            when (kind) {
                PrimitiveKind.INT     -> visitor.visitInsn(LCONST_0)
                PrimitiveKind.DOUBLE  -> visitor.visitInsn(DCONST_0)
                PrimitiveKind.BOOLEAN -> visitor.visitInsn(ICONST_0)
            }
            emitPrimitiveStore(visitor, kind, slot)
            context.primitiveSlots[name] = slot
            context.primitiveKinds[name] = kind
        }
    }

    private fun collectPrimitiveLets(term: Term,
                                     kinds: MutableMap<String, PrimitiveKind>,
                                     conflicts: MutableSet<String>) {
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
            null                    -> Unit
            is VariablePatternTerm  -> conflicts.add(pattern.name)
            is TuplePatternTerm     -> pattern.elements.forEach { collectPatternBindings(it, conflicts) }
            is ConstructorPatternTerm -> pattern.arguments.forEach { collectPatternBindings(it, conflicts) }
            is OrPatternTerm        -> pattern.alternatives.forEach { collectPatternBindings(it, conflicts) }
            is LiteralPatternTerm   -> Unit
            is WildcardPatternTerm  -> Unit
        }
    }

    private fun bindPrimitiveParameters(visitor: MethodVisitor, params: List<CpsParam>, context: Context) {
        params.forEach { parameter ->
            if (parameter.byName) return@forEach
            val kind = primitiveKind(parameter.type) ?: return@forEach
            val slot = context.primitiveTemporary(kind)
            visitor.visitVarInsn(ALOAD, context.slot(parameter.name))
            emitUnbox(visitor, kind)
            emitPrimitiveStore(visitor, kind, slot)
            context.primitiveSlots[parameter.name] = slot
            context.primitiveKinds[parameter.name] = kind
        }
    }

    private fun bindDirectParameters(visitor: MethodVisitor, params: List<CpsParam>, context: Context) {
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
            visitor.visitVarInsn(ASTORE, objectSlot)
            context.slots[parameter.name] = objectSlot
        }
    }

    private fun primitiveWords(kind: PrimitiveKind): Int = when (kind) {
        PrimitiveKind.INT, PrimitiveKind.DOUBLE -> 2
        PrimitiveKind.BOOLEAN                   -> 1
    }

    private fun directDescriptor(params: List<CpsParam>, resultType: Type): String
        = params.joinToString("", "(", ")") { parameterDescriptor(it) } + typeDescriptor(resultType)

    private fun parameterDescriptor(parameter: CpsParam): String
        = if (parameter.byName) OBJECT_DESCRIPTOR else typeDescriptor(parameter.type)

    private fun typeDescriptor(type: Type): String = when (primitiveKind(type)) {
        PrimitiveKind.INT     -> "J"
        PrimitiveKind.DOUBLE  -> "D"
        PrimitiveKind.BOOLEAN -> "Z"
        null                  -> OBJECT_DESCRIPTOR
    }

    private fun returnOpcode(kind: PrimitiveKind): Int = when (kind) {
        PrimitiveKind.INT     -> LRETURN
        PrimitiveKind.DOUBLE  -> DRETURN
        PrimitiveKind.BOOLEAN -> IRETURN
    }

    private fun emitPrimitiveLoad(visitor: MethodVisitor, atom: Atom, kind: PrimitiveKind, context: Context)
        = emitRaw(visitor, atom, kind, context)

    private fun boxPrimitive(visitor: MethodVisitor, kind: PrimitiveKind) {
        when (kind) {
            PrimitiveKind.INT     -> visitor.visitMethodInsn(INVOKESTATIC, "java/lang/Long", "valueOf", "(J)Ljava/lang/Long;", false)
            PrimitiveKind.DOUBLE  -> visitor.visitMethodInsn(INVOKESTATIC, "java/lang/Double", "valueOf", "(D)Ljava/lang/Double;", false)
            PrimitiveKind.BOOLEAN -> visitor.visitMethodInsn(INVOKESTATIC, "java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;", false)
        }
    }

    private fun emitBooleanJump(visitor: MethodVisitor, opcode: Int) {
        val isTrue = Label()
        val end = Label()
        visitor.visitJumpInsn(opcode, isTrue)
        visitor.visitInsn(ICONST_0)
        visitor.visitJumpInsn(GOTO, end)
        visitor.visitLabel(isTrue)
        visitor.visitInsn(ICONST_1)
        visitor.visitLabel(end)
    }

    private fun compareOpcode(operator: BinaryOperator): Int = when (operator) {
        BinaryOperator.EQUAL         -> IFEQ
        BinaryOperator.NOT_EQUAL     -> IFNE
        BinaryOperator.LESS          -> IFLT
        BinaryOperator.LESS_EQUAL    -> IFLE
        BinaryOperator.GREATER       -> IFGT
        BinaryOperator.GREATER_EQUAL -> IFGE
        else                                          -> throw IllegalArgumentException("not a comparison")
    }

    private fun emitPrimitiveBinary(visitor: MethodVisitor, atom: PrimAtom, context: Context): Boolean {
        val operator = (atom.operator as? BinaryOperatorPrim)?.operator ?: return false
        if (atom.arguments.size != 2) return false
        val left = atom.arguments[0]
        val right = atom.arguments[1]
        val kind = primitiveKind(left.type) ?: return false
        if (primitiveKind(right.type) != kind)
            return false
        if (operator == BinaryOperator.DIVIDE || operator == BinaryOperator.REMAINDER)
            return false
        val comparison = operator in setOf(BinaryOperator.EQUAL,
                                           BinaryOperator.NOT_EQUAL,
                                           BinaryOperator.LESS,
                                           BinaryOperator.LESS_EQUAL,
                                           BinaryOperator.GREATER,
                                           BinaryOperator.GREATER_EQUAL)
        if (comparison && typeName(atom.type) != "Bool") return false
        if (!comparison && primitiveKind(atom.type) != kind) return false
        if (kind == PrimitiveKind.BOOLEAN && !comparison &&
            operator != BinaryOperator.AND &&
            operator != BinaryOperator.OR) return false
        if (kind != PrimitiveKind.BOOLEAN &&
            (operator == BinaryOperator.AND || operator == BinaryOperator.OR)) return false

        emitPrimitiveLoad(visitor, left, kind, context)
        emitPrimitiveLoad(visitor, right, kind, context)
        when (kind) {
            PrimitiveKind.INT     -> {
                when {
                    comparison                           -> {
                        visitor.visitInsn(LCMP)
                        emitBooleanJump(visitor, compareOpcode(operator))
                    }
                    operator == BinaryOperator.ADD       -> visitor.visitInsn(LADD)
                    operator == BinaryOperator.SUBTRACT  -> visitor.visitInsn(LSUB)
                    operator == BinaryOperator.MULTIPLY  -> visitor.visitInsn(LMUL)
                    operator == BinaryOperator.BIT_AND   -> visitor.visitInsn(LAND)
                    operator == BinaryOperator.BIT_OR    -> visitor.visitInsn(LOR)
                    else                                 -> return false
                }
            }
            PrimitiveKind.DOUBLE  -> {
                when {
                    comparison -> {
                        visitor.visitInsn(DCMPG)
                        emitBooleanJump(visitor, compareOpcode(operator))
                    }
                    operator == BinaryOperator.ADD       -> visitor.visitInsn(DADD)
                    operator == BinaryOperator.SUBTRACT  -> visitor.visitInsn(DSUB)
                    operator == BinaryOperator.MULTIPLY  -> visitor.visitInsn(DMUL)
                    else                                 -> return false
                }
            }
            PrimitiveKind.BOOLEAN -> {
                when (operator) {
                    BinaryOperator.EQUAL     -> emitBooleanJump(visitor, IF_ICMPEQ)
                    BinaryOperator.NOT_EQUAL -> emitBooleanJump(visitor, IF_ICMPNE)
                    BinaryOperator.AND       -> visitor.visitInsn(IAND)
                    BinaryOperator.OR        -> visitor.visitInsn(IOR)
                    else                     -> return false
                }
            }
        }
        return true
    }

    private fun emitPrimitiveUnary(visitor: MethodVisitor, atom: PrimAtom, context: Context): Boolean {
        val operator = (atom.operator as? UnaryOperatorPrim)?.operator ?: return false
        if (atom.arguments.size != 1) return false
        val value = atom.arguments[0]
        val kind = primitiveKind(value.type) ?: return false
        when (operator) {
            UnaryOperator.NEGATE -> {
                if (kind == PrimitiveKind.BOOLEAN || primitiveKind(atom.type) != kind) return false
                emitPrimitiveLoad(visitor, value, kind, context)
                if (kind == PrimitiveKind.INT) visitor.visitInsn(LNEG) else visitor.visitInsn(DNEG)
            }
            UnaryOperator.NOT -> {
                if (kind != PrimitiveKind.BOOLEAN) return false
                emitPrimitiveLoad(visitor, value, kind, context)
                visitor.visitInsn(ICONST_1)
                visitor.visitInsn(IXOR)
            }
            else -> return false
        }
        return true
    }

    private fun emitPrim(visitor: MethodVisitor, atom: PrimAtom, context: Context) {
        if (emitPrimitiveBinary(visitor, atom, context)) return
        if (emitPrimitiveUnary(visitor, atom, context)) return
        val method = when (val operator = atom.operator) {
            is BinaryOperatorPrim -> when (operator.operator) {
                BinaryOperator.ADD           -> "add"
                BinaryOperator.SUBTRACT      -> "subtract"
                BinaryOperator.MULTIPLY      -> "multiply"
                BinaryOperator.DIVIDE        -> "divide"
                BinaryOperator.REMAINDER     -> "remainder"
                BinaryOperator.BIT_AND       -> "bitAnd"
                BinaryOperator.BIT_OR        -> "bitOr"
                BinaryOperator.AND           -> "and"
                BinaryOperator.OR            -> "or"
                BinaryOperator.EQUAL         -> "equal"
                BinaryOperator.NOT_EQUAL     -> "notEqual"
                BinaryOperator.LESS          -> "less"
                BinaryOperator.LESS_EQUAL    -> "lessEqual"
                BinaryOperator.GREATER       -> "greater"
                BinaryOperator.GREATER_EQUAL -> "greaterEqual"
            }
            is UnaryOperatorPrim  -> when (operator.operator) {
                UnaryOperator.NOT      -> "not"
                UnaryOperator.NEGATE   -> "negate"
                UnaryOperator.POSITIVE -> "positive"
            }
        }
        atom.arguments.forEach { emitBoxed(visitor, it, context) }
        visitor.visitMethodInsn(INVOKESTATIC, RUNTIME, method, methodDescriptor(atom.arguments.size), false)
        unboxIfPrimitive(visitor, atom.type)
    }

    private fun emitBooleanTest(visitor: MethodVisitor) {
        visitor.visitTypeInsn(CHECKCAST, "java/lang/Boolean")
        visitor.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Boolean", "booleanValue", "()Z", false)
    }

    private fun pushLong(visitor: MethodVisitor, value: Long) {
        when (value) {
            0L    -> visitor.visitInsn(LCONST_0)
            1L    -> visitor.visitInsn(LCONST_1)
            else  -> visitor.visitLdcInsn(value)
        }
    }

    private fun emitSpan(visitor: MethodVisitor, span: Span?, module: String?) {
        if (module == null) visitor.visitInsn(ACONST_NULL) else visitor.visitLdcInsn(module)
        pushInt(visitor, span?.start ?: 0)
        pushInt(visitor, span?.end ?: 0)
    }

    private fun pushInt(visitor: MethodVisitor, value: Int) {
        when (value) {
            -1   -> visitor.visitInsn(ICONST_M1)
            0    -> visitor.visitInsn(ICONST_0)
            1    -> visitor.visitInsn(ICONST_1)
            in 2..5 -> visitor.visitInsn(ICONST_0 + value)
            else -> visitor.visitLdcInsn(value)
        }
    }

    private fun typeName(type: Type): String? = when (val pruned = TypeOps.prune(type)) {
        is TConst -> pruned.name
        is TApp   -> (pruned.const as? TConst)?.name
        else      -> null
    }

    private fun methodDescriptor(parameters: Int): String
        = "(" + OBJECT_DESCRIPTOR.repeat(parameters) + ")Ljava/lang/Object;"

    private fun constructorDescriptor(parameters: Int): String
        = "(" + OBJECT_DESCRIPTOR.repeat(parameters) + ")V"
}
