package dev.natsu.backend.runtime

class Step private constructor(val value: Any?,
                               val thunk: Thunk?,
                               val handlers: HandlerFrame?,
                               val continuation: Cont?) {
    companion object {
        fun done(value: Any?): Step = Step(value, null, null, null)

        fun more(thunk: Thunk): Step = Step(null, thunk, NatsuRuntime.currentHandlers(), null)

        fun cont(continuation: Cont, value: Any?): Step = Step(value, null, null, continuation)
    }
}
