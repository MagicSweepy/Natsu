package dev.natsu.backend.runtime

class NatsuThrow(@JvmField val payload: Any?, start: Int = 0, end: Int = 0) :
    NatsuRuntimeException("Uncaught exception: ${NatsuRuntime.render(payload)}", start, end)