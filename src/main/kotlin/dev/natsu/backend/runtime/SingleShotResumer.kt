package dev.natsu.backend.runtime

/**
 * Guards a single-shot resumption continuation: the runtime checks mode wraps each resumer so that
 * resuming the same perform point twice fails with the originating source span instead of silently
 * corrupting the destructive handler frame.
 */
class SingleShotResumer(private val inner: Cont,
                        private val module: String?,
                        private val start: Int,
                        private val end: Int) : Cont(inner.handlers, inner.next) {
    private var resumed = false

    override fun run(value: Any?): Step {
        if (resumed) {
            throw NatsuRuntimeException("Single-shot continuation resumed more than once", module, start, end)
        }
        resumed = true
        return inner.run(value)
    }
}
