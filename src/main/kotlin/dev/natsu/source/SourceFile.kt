package dev.natsu.source

import java.util.Arrays

class SourceFile(val path: String, val text: String) {
    private val lineStarts: IntArray = buildLineStarts(text)

    val lineCount: Int
        get() = lineStarts.size

    private companion object {
        fun buildLineStarts(text: String): IntArray {
            val starts = arrayListOf<Int>()
            starts.add(0)
            var index = 0
            while (index < text.length) {
                when (text[index]) {
                    '\r' -> {
                        if (index + 1 < text.length && text[index + 1] == '\n') {
                            index++
                        }
                        starts.add(index + 1)
                    }
                    '\n' -> starts.add(index + 1)
                }
                index++
            }
            return starts.toIntArray()
        }
    }

    fun position(offset: Int): SourcePosition {
        val safeOffset = offset.coerceIn(0, text.length)
        val lineIndex = Arrays.binarySearch(lineStarts, safeOffset).let { found ->
            if (found >= 0) found else -found - 2
        }.coerceAtLeast(0)
        return SourcePosition(safeOffset, lineIndex + 1, safeOffset - lineStarts[lineIndex] + 1)
    }

    fun lineStart(line: Int): Int {
        val index = (line - 1).coerceIn(0, lineStarts.lastIndex)
        return lineStarts[index]
    }

    fun lineText(line: Int): String {
        val index = (line - 1).coerceIn(0, lineStarts.lastIndex)
        val start = lineStarts[index]
        val end = if (index + 1 < lineStarts.size) lineStarts[index + 1] else text.length
        var actualEnd = end
        while (actualEnd > start && (text[actualEnd - 1] == '\n' || text[actualEnd - 1] == '\r')) {
            actualEnd--
        }
        return text.substring(start, actualEnd)
    }
}