package dev.natsu.syntax

data class EffectLabel(val name: String,
                       val arguments: List<TypeAST>,
                       val span: Span)

data class EffectAnnotation(val pure: Boolean,
                            val labels: List<EffectLabel>,
                            val rowVariable: String?,
                            override val span: Span) : ASTNode {
    val isEmpty: Boolean
        get() = pure || (labels.isEmpty() && rowVariable == null)
}
