package dev.natsu.diagnostic

import dev.natsu.source.SourceFile

object DiagnosticRenderer {
    fun render(source: SourceFile, diagnostic: Diagnostic): String {
        val position = source.position(diagnostic.span.start)
        val endPosition = source.position(diagnostic.span.end)
        val builder = StringBuilder()
        builder.append(source.path)
            .append(':').append(position.line)
            .append(':').append(position.column)
            .append(": ").append(diagnostic.warningLevel.label)
            .append(": ")
            .append(diagnostic.message)

        val lineText = source.lineText(position.line)
        if (lineText.isNotEmpty()) {
            builder.append('\n').append(lineText)

            val displayColumn = displayColumn(lineText, position.column - 1)
            val width = when {
                position.line != endPosition.line -> 1
                else                              -> (endPosition.column - position.column).coerceAtLeast(1)
            }
            val caretWidth = width.coerceAtMost((lineText.length - position.column + 1).coerceAtLeast(1))
            builder.append('\n')
            repeat(displayColumn) { builder.append(' ') }
            repeat(caretWidth) { builder.append('^') }
        }

        diagnostic.notes.forEach { note ->
            builder.append('\n').append("  note: ").append(note)
        }
        return builder.toString()
    }

    private fun displayColumn(line: String, zeroBasedColumn: Int): Int {
        var display = 0
        var index = 0
        val limit = zeroBasedColumn.coerceAtMost(line.length)
        while (index < limit) {
            display += if (line[index] == '\t') 4 else 1
            index++
        }
        return display
    }
}