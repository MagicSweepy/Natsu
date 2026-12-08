package dev.natsu.backend.runtime

interface CatchHandler {
    fun run(payload: Any?, continuation: Cont): Step
}