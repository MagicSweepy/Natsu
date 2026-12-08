package dev.natsu.backend.ir

import dev.natsu.syntax.Span

data class ReturnTerm(val atom: Atom) : Term

data class LetTerm(val name: String, val atom: Atom, val body: Term) : Term

data class IfTerm(val condition: Atom, val thenTerm: Term, val elseTerm: Term) : Term

data class MatchTerm(val scrutinee: Atom, val branches: List<BranchTerm>, val span: Span) : Term

data class BranchTerm(val pattern: PatternTerm?, val guard: Term?, val body: Term, val span: Span)

data class CallTerm(val target: CallTarget, val arguments: List<Atom>, val continuation: Cont) : Term