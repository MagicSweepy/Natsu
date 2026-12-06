package dev.natsu.syntax

data class StateHandler(val initial: Expr, override val span: Span) : ASTNode