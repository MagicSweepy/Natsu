package dev.natsu.backend.ir

import dev.natsu.syntax.Span

data class ReturnTerm(val atom: Atom) : Term

data class LetTerm(val name: String, val atom: Atom, val body: Term) : Term

data class IfTerm(val condition: Atom, val thenTerm: Term, val elseTerm: Term) : Term

data class MatchTerm(val scrutinee: Atom, val branches: List<BranchTerm>, val span: Span) : Term

data class BranchTerm(val pattern: PatternTerm?, val guard: Term?, val body: Term, val span: Span)

data class CallTerm(val target: CallTarget, val arguments: List<Atom>, val continuation: Cont) : Term

data class PerformTerm(val operation: String,
                       val arguments: List<Atom>,
                       val continuation: Cont) : Term

data class ResumeTerm(val argument: Atom, val continuation: Cont) : Term

data class ClauseTerm(val operation: String,
                      val params: List<String>,
                      val body: Term,
                      val span: Span)

data class HandleTerm(val action: Term,
                      val clauses: List<ClauseTerm>,
                      val result: String,
                      val body: Term,
                      val span: Span) : Term

data class CatchTerm(val action: Term,
                     val binding: String,
                     val handler: Term,
                     val result: String,
                     val body: Term,
                     val span: Span) : Term

data class ThrowTerm(val value: Atom, val span: Span) : Term

data class StateLetTerm(val name: String,
                        val initial: Term,
                        val body: Term,
                        val span: Span) : Term

data class StateSetTerm(val name: String,
                        val value: Atom,
                        val continuation: Term) : Term