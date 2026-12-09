package dev.natsu.backend.runtime

open class NatsuRuntimeException(message: String, @JvmField val start: Int, @JvmField val end: Int) : RuntimeException(message)