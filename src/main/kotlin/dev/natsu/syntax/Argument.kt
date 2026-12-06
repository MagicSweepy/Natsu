package dev.natsu.syntax

data class Argument(val name: String?, val value: Expr, override val span: Span) : ASTNode