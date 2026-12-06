package dev.natsu.syntax

/**
 * The root node of **Abstract Syntax Tree** (AST) in pipeline.
 *
 * @property span The source which the node was parsed from.
 */
sealed interface ASTNode {
    val span: Span
}