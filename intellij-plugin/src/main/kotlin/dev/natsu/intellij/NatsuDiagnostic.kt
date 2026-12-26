package dev.natsu.intellij

data class NatsuDiagnostic(val file: String,
                           val start: Int,
                           val end: Int,
                           val line: Int,
                           val column: Int,
                           val severity: String,
                           val message: String,
                           val code: String? = null)
