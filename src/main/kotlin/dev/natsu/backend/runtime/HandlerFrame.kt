package dev.natsu.backend.runtime

class HandlerFrame(val clauses: Map<String, HandlerClause>,
                   @JvmField val outer: HandlerFrame?,
                   @JvmField val continuation: Cont,
                   @JvmField val singleShot: Boolean = false) {
    private var pending: Cont? = null
    private var activations: ArrayDeque<Cont>? = null

    fun push(continuation: Cont) {
        if (singleShot && pending == null) {
            pending = continuation
            return
        }
        val deque = activations ?: ArrayDeque<Cont>().also { activations = it }
        deque.addLast(continuation)
    }

    fun leave(): Cont {
        val deque = activations
        if (deque != null && deque.isNotEmpty()) return deque.removeLast()
        val value = pending
        if (value != null) {
            pending = null
            return value
        }
        return continuation
    }
}