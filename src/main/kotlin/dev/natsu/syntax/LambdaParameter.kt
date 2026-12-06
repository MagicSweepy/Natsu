package dev.natsu.syntax

data class LambdaParameter(val name: String, val type: TypeAST?, override val span: Span) : ASTNode