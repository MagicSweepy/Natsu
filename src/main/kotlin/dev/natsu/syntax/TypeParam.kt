package dev.natsu.syntax

data class TypeParam(val name: String,
                     val variance: Variance,
                     val kindParams: List<KindParam>,
                     override val span: Span) : ASTNode