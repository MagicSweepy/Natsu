package dev.natsu.syntax

data class EffectAnnotation(val pure: Boolean,
                            val labels: List<String>,
                            val rowVariable: String?,
                            override val span: Span) : ASTNode {
    val isEmpty: Boolean
        get() = pure || (labels.isEmpty() && rowVariable == null)
}