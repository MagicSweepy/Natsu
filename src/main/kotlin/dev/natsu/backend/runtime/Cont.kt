package dev.natsu.backend.runtime

abstract class Cont(@JvmField val handlers: HandlerFrame?, @JvmField val next: Cont?) {
    abstract fun run(value: Any?): Step

    fun invoke(value: Any?): Step {
        val saved = NatsuRuntime.currentHandlers()
        NatsuRuntime.setHandlers(handlers)
        try {
            return run(value)
        } finally {
            NatsuRuntime.setHandlers(saved)
        }
    }
}
