package dev.natsu.backend.runtime

interface HandlerClause {
    fun invoke(arguments: Array<Any?>, resume: Cont, frame: HandlerFrame): Step
}