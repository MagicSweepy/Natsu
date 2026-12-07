package dev.natsu.core

data class CStrictArgument(val atom: CAtom) : CArgument

data class CDeferredArgument(val expression: CExpr) : CArgument