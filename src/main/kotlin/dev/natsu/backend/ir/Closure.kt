package dev.natsu.backend.ir

import dev.natsu.type.Type

data class CpsClosure(val id: String,
                      val abi: Abi,
                      val params: List<CpsParam>,
                      val body: Term,
                      val type: Type,
                      val selfName: String? = null)

data class ClosureAtom(val closure: CpsClosure, override val type: Type) : Atom