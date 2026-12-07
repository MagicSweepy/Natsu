package dev.natsu.runtime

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

class HandlerFrame(val clauses: Map<String, dev.natsu.syntax.HandlerClause>,
                   val env: Env,
                   val outerHandlers: HandlerStack,
                   val outerContinuation: Cont) {
    var resumeContinuation: Cont? = null
}

fun HandlerStack.push(frame: HandlerFrame): HandlerStack = this + frame
