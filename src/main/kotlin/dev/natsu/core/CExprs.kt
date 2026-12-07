package dev.natsu.core

import dev.natsu.syntax.BinaryOperator
import dev.natsu.syntax.Span
import dev.natsu.syntax.UnaryOperator
import dev.natsu.type.Type

data class CAtomExpr(val atom: CAtom) : CExpr {
    override val type: Type get() = atom.type
    override val span: Span get() = atom.span
}

data class CLet(val name: String, val value: CExpr, val body: CExpr, override val span: Span) : CExpr {
    override val type: Type get() = body.type
}

data class CLazyLet(val name: String, val value: CExpr, val body: CExpr, override val span: Span) : CExpr {
    override val type: Type get() = body.type
}

data class CLetPattern(val pattern: CPattern, val value: CExpr, val body: CExpr, override val span: Span) : CExpr {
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
                  val arguments: List<CArgument>,
                  override val type: Type,
                  override val span: Span) : CExpr

data class CTuple(val elements: List<CAtom>,
                  override val type: Type,
                  override val span: Span) : CExpr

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

data class CMatchBranch(val pattern: CPattern?,
                        val guard: CExpr?,
                        val body: CExpr,
                        val span: Span)

data class CHandle(val action: CExpr,
                   val clauses: List<CHandlerClause>,
                   override val type: Type,
                   override val span: Span) : CExpr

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

data class CForce(val target: CAtom, override val type: Type, override val span: Span) : CExpr

data class CObjectLiteral(val name: String,
                          val parent: CParentClass?,
                          val fields: List<CField>,
                          val methods: List<CMethod>,
                          override val type: Type,
                          override val span: Span) : CExpr

data class CExposeLiteral(val name: String,
                          val params: List<CParam>,
                          val hasParameterList: Boolean,
                          val members: List<CMethod>,
                          val targetType: Type,
                          override val type: Type,
                          override val span: Span) : CExpr