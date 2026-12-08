package dev.natsu.backend.runtime

class DoneCont : Cont(null, null) {
    override fun run(value: Any?): Step = Step.done(value)
}

class SnapshotCont(private val inner: Cont, private val states: List<NatsuRuntime.StateEntry>) : Cont(inner.handlers, inner.next) {
    override fun run(value: Any?): Step {
        NatsuRuntime.restoreStates(states)
        return Step.more { inner.invoke(value) }
    }
}

class StateExitCont(@JvmField val key: String, handlers: HandlerFrame?, next: Cont?) : Cont(handlers, next) {
    override fun run(value: Any?): Step {
        NatsuRuntime.statePop(key)
        val continuation = next ?: return Step.done(value)
        return Step.more { continuation.invoke(value) }
    }
}