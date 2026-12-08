package dev.natsu.backend.runtime

fun interface Thunk {
    fun run(): Step
}
