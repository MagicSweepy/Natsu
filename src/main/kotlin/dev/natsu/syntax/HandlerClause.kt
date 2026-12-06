package dev.natsu.syntax

data class HandlerClause(val operation: String,
                         val params: List<String>,
                         val body: Expr,
                         override val span: Span) : ASTNode