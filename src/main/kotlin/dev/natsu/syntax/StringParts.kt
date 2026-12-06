package dev.natsu.syntax

data class StringTextPart(val text: String, override val span: Span) : StringPart

data class StringInterpolationPart(val expression: Expr, override val span: Span) : StringPart