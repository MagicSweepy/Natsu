package dev.natsu.backend.ir

import dev.natsu.type.Type

data class StaticCall(val name: String, val abi: Abi, override val type: Type) : CallTarget

data class BuiltinCall(val name: String, override val type: Type) : CallTarget

data class ClassConstruction(val name: String, override val type: Type) : CallTarget

data class EnumConstruction(val enumName: String, val tag: Int, override val type: Type) : CallTarget

data class MethodCall(val receiver: Atom,
                      val owner: String,
                      val traitOwner: String?,
                      val name: String,
                      override val type: Type) : CallTarget

data class FunctionCall(val callee: Atom, val abi: Abi, override val type: Type) : CallTarget

data class ExposeCall(val name: String, override val type: Type) : CallTarget

data class ExposeLiteralCall(val literal: CpsExposeLiteral, override val type: Type) : CallTarget

data class SuperCall(val enclosing: String,
                     val traitOwner: String?,
                     val name: String,
                     override val type: Type) : CallTarget