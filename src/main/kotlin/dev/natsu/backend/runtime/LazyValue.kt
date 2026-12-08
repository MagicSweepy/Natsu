package dev.natsu.backend.runtime

class LazyValue(private val thunk: NatsuCpsFunction) : NatsuCpsFunction {
    private var state = 0
    private var value: Any? = null

    override fun invoke(arguments: Array<Any?>, continuation: Cont): Step {
        if (state == 2) return NatsuRuntime.call(continuation, value)
        if (state == 1) throw IllegalStateException("Cyclic lazy value")
        state = 1
        return Step.more {
            thunk.invoke(emptyArray(), LazyCont(this, continuation, NatsuRuntime.currentHandlers()))
        }
    }

    fun store(result: Any?) {
        value = result
        state = 2
    }
}

class LazyCont(private val owner: LazyValue, private val outer: Cont, handlers: HandlerFrame?) : Cont(handlers, outer) {
    override fun run(value: Any?): Step {
        owner.store(value)
        return Step.more { outer.invoke(value) }
    }
}