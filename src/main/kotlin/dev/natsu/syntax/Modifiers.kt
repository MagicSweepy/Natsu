package dev.natsu.syntax

data class Modifiers(val visibility: Visibility = Visibility.PUBLIC,
                     val isAbstract: Boolean = false,
                     val isOpen: Boolean = false,
                     val isOverride: Boolean = false,
                     val isLazy: Boolean = false,
                     val isTailrec: Boolean = false,
                     val span: Span = Span.NONE,
                     val isOperator: Boolean = false,
                     val isInfix: Boolean = false,
                     val isInline: Boolean = false,
                     val isNoninline: Boolean = false)
