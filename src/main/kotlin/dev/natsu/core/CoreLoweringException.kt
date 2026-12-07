package dev.natsu.core

import dev.natsu.syntax.Span

class CoreLoweringException(message: String, val span: Span? = null) : RuntimeException(message)