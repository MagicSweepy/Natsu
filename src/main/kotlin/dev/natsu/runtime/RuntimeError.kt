package dev.natsu.runtime

import dev.natsu.syntax.Span

class RuntimeError(message: String, val span: Span? = null) : RuntimeException(message)