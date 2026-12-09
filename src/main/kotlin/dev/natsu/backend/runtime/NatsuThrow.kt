package dev.natsu.backend.runtime

class NatsuThrow(@JvmField val payload: Any?, module: String?, start: Int, end: Int) :
    NatsuRuntimeException("Uncaught exception: ${NatsuRuntime.render(payload)}", module, start, end)