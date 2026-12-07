package dev.natsu.core

import dev.natsu.syntax.BinaryOperator
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.Span
import dev.natsu.syntax.UnaryOperator
import dev.natsu.type.Row
import dev.natsu.type.RowVar
import dev.natsu.type.TVar
import dev.natsu.type.Type

sealed interface CExpr {
    val type: Type
    val span: Span
}

sealed interface CAtom {
    val type: Type
    val span: Span
}

data class CUnitAtom(override val type: Type, override val span: Span) : CAtom

data class CIntAtom(val value: Long, override val type: Type, override val span: Span) : CAtom

data class CDoubleAtom(val value: Double, override val type: Type, override val span: Span) : CAtom

data class CBoolAtom(val value: Boolean, override val type: Type, override val span: Span) : CAtom

data class CCharAtom(val value: Char, override val type: Type, override val span: Span) : CAtom

data class CStringAtom(val parts: List<CStringPart>, override val type: Type, override val span: Span) : CAtom

data class CVarAtom(val name: String, override val type: Type, override val span: Span) : CAtom

data class CLambdaAtom(val params: List<CParam>,
                       val body: CExpr,
                       override val type: Type,
                       override val span: Span) : CAtom

sealed interface CStringPart

data class CTextPart(val text: String) : CStringPart

data class CInterpolationPart(val atom: CAtom) : CStringPart

data class CAtomExpr(val atom: CAtom) : CExpr {
    override val type: Type get() = atom.type
    override val span: Span get() = atom.span
}

data class CBinding(val name: String, val value: CExpr)

data class CLet(val name: String,
                val value: CExpr,
                val body: CExpr,
                override val span: Span) : CExpr {
    override val type: Type get() = body.type
}

data class CSeq(val head: CExpr, val tail: CExpr, override val span: Span) : CExpr {
    override val type: Type get() = tail.type
}

data class CIf(val condition: CAtom,
               val thenBranch: CExpr,
               val elseBranch: CExpr,
               override val type: Type,
               override val span: Span) : CExpr

data class CApply(val callee: CAtom,
                  val arguments: List<CAtom>,
                  override val type: Type,
                  override val span: Span) : CExpr

data class CTuple(val elements: List<CAtom>, override val type: Type, override val span: Span) : CExpr

data class CSelect(val receiver: CAtom,
                   val name: String,
                   override val type: Type,
                   override val span: Span) : CExpr

data class CIndex(val receiver: CAtom,
                  val index: Int,
                  override val type: Type,
                  override val span: Span) : CExpr

data class CUnary(val operator: UnaryOperator,
                  val operand: CAtom,
                  override val type: Type,
                  override val span: Span) : CExpr

data class CBinary(val operator: BinaryOperator,
                   val left: CAtom,
                   val right: CAtom,
                   override val type: Type,
                   override val span: Span) : CExpr

data class CMatch(val scrutinee: CAtom,
                  val branches: List<CMatchBranch>,
                  override val type: Type,
                  override val span: Span) : CExpr

data class CMatchBranch(val pattern: Pattern?,
                        val guard: CExpr?,
                        val body: CExpr,
                        val span: Span)

data class CHandle(val action: CExpr, val clauses: List<CHandlerClause>, override val type: Type, override val span: Span) : CExpr

data class CHandlerClause(val operation: String,
                          val params: List<String>,
                          val body: CExpr,
                          val span: Span)

data class CThrow(val value: CAtom, override val type: Type, override val span: Span) : CExpr

data class CCatch(val action: CExpr,
                  val binding: String,
                  val handler: CExpr,
                  override val type: Type,
                  override val span: Span) : CExpr

data class CStateGet(val name: String, override val type: Type, override val span: Span) : CExpr

data class CStateSet(val name: String,
                     val value: CAtom,
                     override val type: Type,
                     override val span: Span) : CExpr

data class CStateLet(val name: String,
                     val initial: CExpr,
                     val body: CExpr,
                     override val span: Span) : CExpr {
    override val type: Type get() = body.type
}

data class CParam(val name: String, val type: Type)

data class CFunction(val name: String,
                     val typeParams: List<TVar>,
                     val rowParams: List<RowVar>,
                     val params: List<CParam>,
                     val resultType: Type,
                     val row: Row,
                     val body: CExpr,
                     val span: Span)

data class CLetFun(val name: String,
                   val typeParams: List<TVar>,
                   val rowParams: List<RowVar>,
                   val params: List<CParam>,
                   val resultType: Type,
                   val row: Row,
                   val body: CExpr,
                   val rest: CExpr,
                   override val span: Span) : CExpr {
    override val type: Type get() = rest.type
}

data class CValue(val name: String, val value: CExpr, val type: Type, val span: Span)