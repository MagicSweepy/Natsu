package dev.natsu.backend.ir

data class TextPart(val text: String) : StringPart

data class InterpolationPart(val atom: Atom) : StringPart