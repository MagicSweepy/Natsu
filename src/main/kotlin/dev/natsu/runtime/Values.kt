package dev.natsu.runtime

import dev.natsu.core.CExpr

sealed interface MethodReceiver

data object VUnit : Value

data class VInt(val value: Long) : Value

data class VDouble(val value: Double) : Value

data class VBool(val value: Boolean) : Value

data class VChar(val value: Char) : Value

data class VString(val value: String) : Value

data class VTuple(val fields: List<Value>) : Value

data class VCtor(val tag: Int, val fields: List<Value>) : Value, MethodReceiver

class VClosure(val params: List<RuntimeParameter>,
               val body: CExpr,
               val env: Env,
               val selfName: String? = null) : Value

class VBuiltin(val name: String,
               val arity: Int,
               val body: (List<Value>) -> Value) : Value

class VOperation(val name: String, val arity: Int) : Value

class VResume(val continuation: Cont,
              val handlers: HandlerStack,
              val frame: HandlerFrame) : Value

class VConstructor(val name: String,
                   val tag: Int?,
                   val arity: Int,
                   val construct: (List<Value>) -> Value) : Value

class VThunk(val expression: CExpr,
             val env: Env,
             var forced: Value? = null,
             var forcing: Boolean = false) : Value

class VByName(val expression: CExpr, val env: Env) : Value

class VStateBinding(val key: String, val name: String) : Value

class VInstance(val runtime: ClassRuntime,
                val fields: Map<String, Value>,
                val baseEnv: Env? = null) : Value, MethodReceiver

class VSuper(val receiver: MethodReceiver,
             val owner: MethodOwner,
             val traitName: String?) : Value

class VOwner(val owner: MethodOwner) : Value

class VMethodRef(val receiver: VInstance, val name: String) : Value

class VObject(val fields: Map<String, Value>,
              val methodNames: Set<String>,
              val traits: List<TraitRuntime>,
              val baseEnv: Env) : Value, MethodReceiver

class VObjectMethodRef(val receiver: VObject, val name: String) : Value

class VEnumMethodRef(val receiver: VCtor, val name: String) : Value

class VDict(val fields: Map<String, Value>) : Value

class VClass(val runtime: ClassRuntime, val companion: Map<String, Value>) : Value

class VExposeFactory(val params: List<RuntimeParameter>,
                     val members: Map<String, ExposeMember>,
                     val env: Env) : Value