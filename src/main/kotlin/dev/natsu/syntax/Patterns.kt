package dev.natsu.syntax

data class WildcardPattern(override val span: Span) : Pattern

data class VariablePattern(val name: String, override val span: Span) : Pattern

data class LiteralPattern(val expression: Expr, override val span: Span) : Pattern

data class ConstructorPattern(val name: String,
                              val arguments: List<Pattern>,
                              override val span: Span) : Pattern

data class TuplePattern(val elements: List<Pattern>, override val span: Span) : Pattern

data class OrPattern(val alternatives: List<Pattern>, override val span: Span) : Pattern
