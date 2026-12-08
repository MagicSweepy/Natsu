package dev.natsu.backend.runtime

class HandlerFrame(val clauses: Map<String, HandlerClause>,
                   @JvmField val outer: HandlerFrame?,
                   @JvmField val continuation: Cont) {
    private val activations = ArrayDeque<Cont>()

    fun push(continuation: Cont) {
        activations.addLast(continuation)
    }

    fun leave(): Cont = if (activations.isEmpty()) continuation else activations.removeLast()
}