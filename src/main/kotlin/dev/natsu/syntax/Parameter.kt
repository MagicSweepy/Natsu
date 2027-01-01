package dev.natsu.syntax

data class Parameter(val name: String,
                     val type: TypeAST,
                     val isField: Boolean = false,
                     val visibility: Visibility = Visibility.PUBLIC,
                     override val span: Span,
                     val isVararg: Boolean = false) : ASTNode