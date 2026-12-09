package dev.natsu.backend.ir

import dev.natsu.syntax.Span
import dev.natsu.type.Type

data class UnitAtom(override val type: Type) : Atom

data class IntAtom(val value: Long, override val type: Type) : Atom

data class DoubleAtom(val value: Double, override val type: Type) : Atom

data class BoolAtom(val value: Boolean, override val type: Type) : Atom

data class CharAtom(val value: Char, override val type: Type) : Atom

data class StringAtom(val parts: List<StringPart>, override val type: Type) : Atom

data class VarAtom(val name: String, override val type: Type) : Atom

data class GlobalAtom(val name: String, override val type: Type) : Atom

data class ObjectAtom(val objectName: String, override val type: Type) : Atom

data class ExposeAtom(val exposeName: String, override val type: Type) : Atom

data class ExposeLiteralAtom(val literal: CpsExposeLiteral, override val type: Type) : Atom

data class ObjectLiteralAtom(val literal: CpsObjectLiteral, override val type: Type) : Atom

data class SelfAtom(override val type: Type) : Atom

data class TupleAtom(val elements: List<Atom>, override val type: Type) : Atom

data class EnumAtom(val enumName: String,
                    val tag: Int,
                    val arguments: List<Atom>,
                    override val type: Type) : Atom

data class FieldAtom(val receiver: Atom,
                     val owner: String,
                     val name: String,
                     override val type: Type) : Atom

data class IndexAtom(val receiver: Atom, val index: Int, override val type: Type) : Atom

data class ForceAtom(val value: Atom, override val type: Type) : Atom

data class StateGetAtom(val name: String, override val type: Type, val span: Span? = null) : Atom

data class LazyAtom(val closure: CpsClosure) : Atom {
    override val type: Type get() = closure.type
}