package dev.natsu.core

import dev.natsu.syntax.Span

data object CWildcardPattern : CPattern

data class CVarPattern(val name: String, val span: Span) : CPattern

data class CLiteralPattern(val atom: CAtom, val span: Span) : CPattern

data class CCtorPattern(val name: String, val arguments: List<CPattern>, val span: Span) : CPattern

data class CTuplePattern(val elements: List<CPattern>, val span: Span) : CPattern

data class COrPattern(val alternatives: List<CPattern>, val span: Span) : CPattern