package dev.natsu.backend.ir

data object WildcardPatternTerm : PatternTerm

data class VariablePatternTerm(val name: String) : PatternTerm

data class LiteralPatternTerm(val atom: Atom) : PatternTerm

data class ConstructorPatternTerm(val enumName: String, val tag: Int, val arguments: List<PatternTerm>) : PatternTerm

data class TuplePatternTerm(val elements: List<PatternTerm>) : PatternTerm

data class OrPatternTerm(val alternatives: List<PatternTerm>) : PatternTerm