package dev.natsu.core

import dev.natsu.syntax.Span
import dev.natsu.type.Type

data class CUnitAtom(override val type: Type, override val span: Span) : CAtom

data class CIntAtom(val value: Long, override val type: Type, override val span: Span) : CAtom

data class CDoubleAtom(val value: Double, override val type: Type, override val span: Span) : CAtom

data class CBoolAtom(val value: Boolean, override val type: Type, override val span: Span) : CAtom

data class CCharAtom(val value: Char, override val type: Type, override val span: Span) : CAtom

data class CStringAtom(val parts: List<CStringPart>, override val type: Type, override val span: Span) : CAtom

data class CVarAtom(val name: String, override val type: Type, override val span: Span) : CAtom

data class CLambdaAtom(val params: List<CParam>, val body: CExpr, override val type: Type, override val span: Span) : CAtom

data class CSuperAtom(val traitName: String?, override val type: Type, override val span: Span) : CAtom

data class CSelfAtom(override val type: Type, override val span: Span) : CAtom