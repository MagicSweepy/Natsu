package dev.natsu.ide

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.source.SourceFile
import dev.natsu.syntax.Lexer
import dev.natsu.syntax.Token
import dev.natsu.syntax.TokenKind

object NatsuFormatter {
    private val STRING_KINDS = setOf(
        TokenKind.STRING_START,
        TokenKind.STRING_TEXT,
        TokenKind.STRING_INTERP_START,
        TokenKind.STRING_INTERP_END,
        TokenKind.STRING_END,
    )
    private val SPACED_PAREN_KEYWORDS = setOf("if", "match", "handle", "catch", "with")
    private val BINARY_OPERATORS = setOf(
        "=", "==", "!=", "<", "<=", ">", ">=", "+", "-", "*", "/", "%",
        "&&", "||", "&", "|", "->", "=>",
    )

    fun indent(text: String): String {
        val separator = if (text.contains("\r\n")) "\r\n" else "\n"
        val normalized = text.replace("\r\n", "\n")
        val source = SourceFile("indent.nat", normalized)
        val tokens = Lexer(source, DiagnosticPool()).lex()
            .filter { it.kind != TokenKind.EOF && it.kind != TokenKind.NEWLINE }
        val lines = normalized.split("\n")
        val tokenLines = LinkedHashMap<Int, MutableList<Token>>()
        tokens.forEach { token ->
            val first = source.position(token.span.start).line - 1
            val last = source.position((token.span.end - 1).coerceAtLeast(token.span.start)).line - 1
            for (line in first..last) tokenLines.getOrPut(line) { arrayListOf() }.add(token)
        }
        var depth = 0
        val output = arrayListOf<String>()
        lines.forEachIndexed { index, raw ->
            val lineTokens = tokenLines[index].orEmpty()
            val leadingClosers = lineTokens.takeWhile { it.kind == TokenKind.RBRACE }.size
            val indentDepth = maxOf(0, depth - leadingClosers)
            val trimmed = raw.trim()
            output.add(if (trimmed.isEmpty()) "" else "  ".repeat(indentDepth) + trimmed)
            depth += lineTokens.count { it.kind == TokenKind.LBRACE } -
                lineTokens.count { it.kind == TokenKind.RBRACE }
            depth = maxOf(0, depth)
        }
        return output.joinToString("\n").replace("\n", separator)
    }

    fun format(text: String): String {
        val source = SourceFile("format.nat", text)
        val tokens = Lexer(source, DiagnosticPool()).lex()
            .filter { it.kind != TokenKind.EOF && it.kind != TokenKind.NEWLINE }
        val lines = text.split("\n")
        val preserve = BooleanArray(lines.size)
        val tokenLines = LinkedHashMap<Int, MutableList<Token>>()

        tokens.forEach { token ->
            val first = source.position(token.span.start).line - 1
            val last = source.position((token.span.end - 1).coerceAtLeast(token.span.start)).line - 1
            if (first != last) {
                for (line in first..last) preserve[line] = true
            }
            for (line in first..last) tokenLines.getOrPut(line) { arrayListOf() }.add(token)
            if (token.kind in STRING_KINDS) {
                for (line in first..last) preserve[line] = true
            }
        }

        var previousEnd = 0
        tokens.forEach { token ->
            val gap = text.substring(previousEnd, token.span.start)
            if (gap.contains("//") || gap.contains("/*")) {
                markLines(source, lines.size, preserve, previousEnd, token.span.start)
            }
            previousEnd = token.span.end
        }
        val tail = text.substring(previousEnd)
        if (tail.contains("//") || tail.contains("/*")) {
            markLines(source, lines.size, preserve, previousEnd, text.length)
        }

        var depth = 0
        val output = arrayListOf<String>()
        lines.forEachIndexed { index, raw ->
            val lineTokens = tokenLines[index].orEmpty()
            val leadingClosers = lineTokens.takeWhile { it.kind == TokenKind.RBRACE }.size
            val indentDepth = maxOf(0, depth - leadingClosers)
            val trimmed = raw.trim()
            val content = when {
                trimmed.isEmpty() -> ""
                preserve[index] -> trimmed
                lineTokens.isEmpty() -> trimmed
                else -> reconstruct(lineTokens)
            }
            output.add(if (content.isEmpty()) "" else "  ".repeat(indentDepth) + content)
            depth += lineTokens.count { it.kind == TokenKind.LBRACE } -
                lineTokens.count { it.kind == TokenKind.RBRACE }
            depth = maxOf(0, depth)
        }
        return output.joinToString("\n")
    }

    private fun markLines(source: SourceFile, lineCount: Int, preserve: BooleanArray, start: Int, end: Int) {
        if (start >= end || lineCount == 0) return
        val first = source.position(start).line - 1
        val last = source.position(end - 1).line - 1
        for (line in first..last) {
            if (line in preserve.indices) preserve[line] = true
        }
    }

    private fun reconstruct(tokens: List<Token>): String {
        val result = StringBuilder()
        var previous: Token? = null
        tokens.forEach { token ->
            val last = previous
            if (last != null && needsSpace(last.text, token.text)) result.append(' ')
            result.append(token.text)
            previous = token
        }
        return result.toString()
    }

    fun needsSpace(left: String, right: String): Boolean {
        if (left.isEmpty() || right.isEmpty()) return false
        if (left == "def" && right == "[") return true
        if (left == "(" || left == "[" || left == "." || left == "@" || left == "::") return false
        if (right == ")" || right == "]" || right == "}" || right == "," || right == ";" ||
            right == "." || right == ":" || right == "::" || right == "["
        ) return false
        if (right == "(") return left in SPACED_PAREN_KEYWORDS
        if (right == "{") return true
        if (left == "{" || left == "}" || left == ",") return true
        if (left == ":" || left == "=" || left in BINARY_OPERATORS) return true
        if (right in BINARY_OPERATORS || right == "->" || right == "=>") return true
        return true
    }
}
