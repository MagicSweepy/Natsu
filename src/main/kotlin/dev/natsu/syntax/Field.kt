package dev.natsu.syntax

data class Field(val name: String?, val type: TypeAST, override val span: Span) : ASTNode
