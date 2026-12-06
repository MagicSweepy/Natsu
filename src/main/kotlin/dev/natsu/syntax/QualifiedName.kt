package dev.natsu.syntax

data class QualifiedName(val parts: List<String>, override val span: Span) : ASTNode {
    val text: String
        get() = parts.joinToString(".")
}