package dev.natsu.syntax

data class ParentRef(val name: QualifiedName,
                     val typeArguments: List<TypeAST>,
                     val arguments: List<Argument>,
                     override val span: Span) : ASTNode