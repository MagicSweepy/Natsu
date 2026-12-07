package dev.natsu.core

data class CTextPart(val text: String) : CStringPart

data class CInterpolationPart(val atom: CAtom) : CStringPart