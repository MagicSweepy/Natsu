package dev.natsu.backend.ir

data class ContVar(val name: String) : Cont

data class ContLam(val param: String, val body: Term) : Cont