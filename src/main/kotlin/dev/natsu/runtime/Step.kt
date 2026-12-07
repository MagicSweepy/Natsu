package dev.natsu.runtime

import dev.natsu.core.CHandlerClause

typealias Cont = (Value, HandlerStack) -> Step
typealias HandlerStack = List<RuntimeFrame>

sealed interface Step

data class Done(val value: Value) : Step

data class Bounce(val next: () -> Step) : Step

fun bounce(continuation: Cont, value: Value, handlers: HandlerStack): Step
    = Bounce { continuation(value, handlers) }

fun run(step: Step): Value {
    var current = step
    while (current is Bounce) {
        current = current.next()
    }
    return (current as Done).value
}

sealed interface RuntimeFrame

class HandlerFrame(val clauses: Map<String, CHandlerClause>,
                   val env: Env,
                   val outerHandlers: HandlerStack,
                   val outerContinuation: Cont,
                   val context: HandlerContext) : RuntimeFrame {
    constructor(clauses: Map<String, CHandlerClause>, env: Env, outerHandlers: HandlerStack, outerContinuation: Cont)
            : this(clauses, env, outerHandlers, outerContinuation, HandlerContext(outerContinuation))

    private val outerStates = outerHandlers.filterIsInstance<StateFrame>().map { it.key }.toSet()

    val exitContinuation: Cont = { value, handlers ->
        val kept = handlers.filterNot { it is StateFrame && it.key !in outerStates }
        bounce(context.leave(), value, kept)
    }

    fun activate(continuation: Cont): HandlerFrame {
        context.enter(continuation)
        return HandlerFrame(clauses, env, outerHandlers, continuation, context)
    }
}

class HandlerContext(private val base: Cont) {
    private val continuations = arrayListOf<Cont>()

    fun enter(continuation: Cont) {
        continuations.add(continuation)
    }

    fun leave(): Cont = if (continuations.isEmpty()) base else continuations.removeAt(continuations.lastIndex)
}

class StateFrame(val key: String, val state: Value) : RuntimeFrame

fun HandlerStack.push(frame: RuntimeFrame): HandlerStack = this + frame