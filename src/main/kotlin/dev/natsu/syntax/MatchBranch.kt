package dev.natsu.syntax

data class MatchBranch(val pattern: Pattern?,
                       val guard: Expr?,
                       val body: Expr,
                       override val span: Span) : ASTNode
