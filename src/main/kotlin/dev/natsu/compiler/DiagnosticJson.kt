package dev.natsu.compiler

import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.WarningLevel

object DiagnosticJson {
    fun render(groups: List<Frontend.ModuleDiagnostics>): String = buildString {
        append('[')
        var first = true
        groups.forEach { group ->
            group.diagnostics.forEach { diagnostic ->
                if (!first) append(',')
                first = false
                appendDiagnostic(group, diagnostic)
            }
        }
        append(']')
    }

    private fun StringBuilder.appendDiagnostic(group: Frontend.ModuleDiagnostics, diagnostic: Diagnostic) {
        val position = group.source.position(diagnostic.span.start)
        append('{')
        field("file", group.source.path)
        append(',')
        field("start", diagnostic.span.start.toString())
        append(',')
        field("end", diagnostic.span.end.toString())
        append(',')
        field("line", position.line.toString())
        append(',')
        field("column", position.column.toString())
        append(',')
        field("severity", if (diagnostic.warningLevel == WarningLevel.ERROR) "error" else "warning")
        append(',')
        field("message", diagnostic.message)
        diagnostic.code?.let { code ->
            append(',')
            field("code", code)
        }
        if (diagnostic.fixes.isNotEmpty()) {
            append(",\"fixes\":[")
            diagnostic.fixes.forEachIndexed { index, fix ->
                if (index > 0) append(',')
                append('{')
                field("title", fix.title)
                append(",\"edits\":[")
                fix.edits.forEachIndexed { editIndex, edit ->
                    if (editIndex > 0) append(',')
                    append('{')
                    field("start", edit.span.start.toString())
                    append(',')
                    field("end", edit.span.end.toString())
                    append(',')
                    field("replacement", edit.replacement)
                    append('}')
                }
                append("]}")
            }
            append(']')
        }
        append('}')
    }

    private fun StringBuilder.field(name: String, value: String) {
        append('"').append(name).append("\":").append(quote(value))
    }

    private fun quote(text: String): String = buildString {
        append('"')
        text.forEach { character ->
            when (character) {
                '"'  -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (character < ' ') {
                    append("\\u")
                    append(character.code.toString(16).padStart(4, '0'))
                } else {
                    append(character)
                }
            }
        }
        append('"')
    }
}
