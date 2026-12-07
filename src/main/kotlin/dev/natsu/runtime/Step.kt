package dev.natsu.runtime

import dev.natsu.syntax.HandlerClause

typealias Cont = (Value, HandlerStack) -> Step
typealias HandlerStack = List<HandlerFrame>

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

class HandlerFrame(val clauses: Map<String, HandlerClause>,
                   val env: Env,
                   val outerHandlers: HandlerStack,
                   val outerContinuation: Cont,
                   val context: HandlerContext) {
    constructor(clauses: Map<String, HandlerClause>, env: Env, outerHandlers: HandlerStack, outerContinuation: Cont)
            : this(clauses, env, outerHandlers, outerContinuation, HandlerContext(outerContinuation))

    val exitContinuation: Cont = { value, _ ->
        bounce(context.leave(), value, outerHandlers)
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

fun HandlerStack.push(frame: HandlerFrame): HandlerStack = this + frame