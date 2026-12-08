package dev.natsu.backend.runtime

interface ActionBody {
    fun run(continuation: Cont): Step
}