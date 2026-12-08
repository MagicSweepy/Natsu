package dev.natsu.backend.ir

import dev.natsu.syntax.BinaryOperator
import dev.natsu.syntax.UnaryOperator
import dev.natsu.type.Type

data class BinaryOperatorPrim(val operator: BinaryOperator) : PrimOperator

data class UnaryOperatorPrim(val operator: UnaryOperator) : PrimOperator

data class PrimAtom(val operator: PrimOperator, val arguments: List<Atom>, override val type: Type) : Atom

data class BoxAtom(val value: Atom, override val type: Type) : Atom

data class UnboxAtom(val value: Atom, override val type: Type) : Atom

data class CastAtom(val value: Atom, override val type: Type) : Atom