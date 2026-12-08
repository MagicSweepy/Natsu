package dev.natsu.backend

import dev.natsu.syntax.Span

class JvmBackendException(message: String, val span: Span? = null) : Exception(message)
