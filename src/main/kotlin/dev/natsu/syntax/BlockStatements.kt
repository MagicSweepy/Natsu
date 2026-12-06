package dev.natsu.syntax

data class ExprStatement(val expression: Expr, override val span: Span) : BlockStatement

data class DeclStatement(val declaration: Decl, override val span: Span) : BlockStatement