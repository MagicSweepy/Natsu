package dev.natsu.backend.runtime

class NatsuThrow(@JvmField val payload: Any?) : RuntimeException("Uncaught exception: ${NatsuRuntime.render(payload)}")