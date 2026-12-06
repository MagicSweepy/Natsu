package dev.natsu.syntax

data class KindParam(val variance: Variance, override val span: Span) : ASTNode