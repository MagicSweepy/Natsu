package dev.natsu.backend.runtime

interface NatsuFunction {
    fun invoke(arguments: Array<Any?>): Any?
}

interface NatsuCpsFunction {
    fun invoke(arguments: Array<Any?>, continuation: Cont): Step
}