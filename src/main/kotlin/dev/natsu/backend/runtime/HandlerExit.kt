package dev.natsu.backend.runtime

class HandlerExit(private val frame: HandlerFrame) : Cont(frame.outer, frame.continuation) {
    override fun run(value: Any?): Step = Step.more { frame.leave().invoke(value) }
}