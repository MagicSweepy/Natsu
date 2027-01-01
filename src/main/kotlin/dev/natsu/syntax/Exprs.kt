package dev.natsu.syntax

data class IntLiteralExpr(val raw: String, override val span: Span) : Expr {
    val value: Long?
        get() = raw.replace("_", "").toLongOrNull()
}

data class FloatLiteralExpr(val raw: String, override val span: Span) : Expr {
    val value: Double?
        get() = raw.replace("_", "").toDoubleOrNull()
}

data class BoolLiteralExpr(val value: Boolean, override val span: Span) : Expr

data class CharLiteralExpr(val value: Char, override val span: Span) : Expr

data class StringLiteralExpr(val parts: List<StringPart>, override val span: Span) : Expr

data class UnitLiteralExpr(override val span: Span) : Expr

data class VariableExpr(val name: String, override val span: Span) : Expr

data class SuperExpr(val traitName: String?, override val span: Span) : Expr

data class FieldAccessExpr(val receiver: Expr, val name: String, override val span: Span) : Expr

data class CallExpr(val callee: Expr, val arguments: List<Argument>, override val span: Span) : Expr

data class UnaryExpr(val operator: UnaryOperator, val operand: Expr, override val span: Span) : Expr

data class BinaryExpr(val left: Expr, val operator: BinaryOperator, val right: Expr, override val span: Span) : Expr

data class InfixExpr(val name: String,
                     val nameSpan: Span,
                     val left: Expr,
                     val right: Expr,
                     override val span: Span) : Expr

data class AssignExpr(val target: Expr, val value: Expr, override val span: Span) : Expr

data class BlockExpr(val statements: List<BlockStatement>, override val span: Span) : Expr

data class IfExpr(val condition: Expr, val thenBranch: Expr, val elseBranch: Expr?, override val span: Span) : Expr

data class LambdaExpr(val params: List<LambdaParameter>,
                      val body: Expr,
                      override val span: Span,
                      val implicitParams: Boolean = false) : Expr

data class HandleExpr(val action: Expr, val clauses: List<HandlerClause>, override val span: Span) : Expr

data class ThrowExpr(val value: Expr, override val span: Span) : Expr

data class CatchExpr(val action: Expr, val binding: String, val handler: Expr, override val span: Span) : Expr

data class MatchExpr(val scrutinee: Expr, val branches: List<MatchBranch>, override val span: Span) : Expr

data class TupleExpr(val elements: List<Expr>, override val span: Span) : Expr

data class TupleIndexExpr(val receiver: Expr, val index: Int, override val span: Span) : Expr