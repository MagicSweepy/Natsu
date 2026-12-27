package dev.natsu.intellij

data class NatsuEdit(val start: Int, val end: Int, val replacement: String)

data class NatsuFix(val title: String, val edits: List<NatsuEdit>)

data class NatsuDiagnostic(val file: String,
                           val start: Int,
                           val end: Int,
                           val line: Int,
                           val column: Int,
                           val severity: String,
                           val message: String,
                           val code: String? = null,
                           val fixes: List<NatsuFix> = emptyList())
