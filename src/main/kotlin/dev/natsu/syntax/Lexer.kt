package dev.natsu.syntax

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.source.SourceFile

class Lexer(private val source: SourceFile, private val diagnostics: DiagnosticPool) {
    private val text: String = source.text
    private var offset: Int = 0
    private val tokens = arrayListOf<Token>()
    private val modes = arrayListOf<Mode>().apply { add(Mode.NORMAL) }
    private val interpolationDepths = ArrayList<Int>()
    private val delimiters = ArrayList<Char>()

    fun lex(): List<Token> {
        while (offset < text.length) {
            when (modes.last()) {
                Mode.NORMAL,
                Mode.INTERPOLATION -> lexCode()
                Mode.STRING        -> lexString()
            }
        }
        closeUnclosedLiterals()
        tokens.add(Token(TokenKind.EOF, "", Span.at(text.length)))
        return tokens
    }

    private fun lexCode() {
        if (offset >= text.length)
            return
        val start = offset
        val char = text[offset]

        when {
            char == '\uFEFF' && offset == 0                   -> offset++
            char == ' ' || char == '\t' || char == '\u000C'   -> offset++
            char == '\r' || char == '\n'                      -> lexNewline()
            char == '/' && peek(1) == '/'                     -> skipLineComment()
            char == '/' && peek(1) == '*'                     -> skipBlockComment(start)
            char == '"'                                       -> {
                offset++
                emit(TokenKind.STRING_START, start, offset)
                modes.add(Mode.STRING)
            }
            char == '\''                                      -> lexCharLiteral()
            char.isDigit()                                    -> lexNumber()
            isIdentifierStart(char)                           -> lexIdentifier()
            modes.last() == Mode.INTERPOLATION && char == '}' -> lexInterpolationClose()
            else                                              -> lexSymbol()
        }
    }

    private fun lexNewline() {
        val start = offset
        if (text[offset] == '\r' && peek(1) == '\n') {
            offset += 2
        } else {
            offset++
        }
        if (!newlinesSuppressed()) {
            emit(TokenKind.NEWLINE, start, offset, "\n")
        }
    }

    // Braces keep newlines alive so match/handle/block bodies stay line separated inside call arguments.
    private fun newlinesSuppressed(): Boolean = delimiters.lastOrNull() == '(' || delimiters.lastOrNull() == '['

    private fun openDelimiter(char: Char) {
        delimiters.add(char)
    }

    private fun closeDelimiter(char: Char) {
        if (delimiters.isNotEmpty() && delimiters.last() == char) {
            delimiters.removeAt(delimiters.lastIndex)
        }
    }

    private fun skipLineComment() {
        offset += 2
        while (offset < text.length && text[offset] != '\n' && text[offset] != '\r') {
            offset++
        }
    }

    private fun skipBlockComment(start: Int) {
        offset += 2
        var depth = 1
        var crossedNewline = false
        while (offset < text.length && depth > 0) {
            when {
                text[offset] == '/' && peek(1) == '*' -> {
                    depth++
                    offset += 2
                }
                text[offset] == '*' && peek(1) == '/' -> {
                    depth--
                    offset += 2
                }
                text[offset] == '\n' || text[offset] == '\r' -> {
                    crossedNewline = true
                    offset++
                }
                else -> offset++
            }
        }
        if (depth > 0) {
            diagnostics.error("Unclosed block comment", Span(start, text.length), listOf("Block comments must end with */; nesting is allowed."))
        }
        if (crossedNewline && !newlinesSuppressed() &&
            text.getOrNull(offset) != '\n' && text.getOrNull(offset) != '\r') {
            emit(TokenKind.NEWLINE, offset, offset, "\n")
        }
    }

    private fun lexInterpolationClose() {
        val depth = interpolationDepths.last()
        if (depth == 1) {
            val start = offset
            offset++
            emit(TokenKind.STRING_INTERP_END, start, offset, "}")
            interpolationDepths.removeAt(interpolationDepths.lastIndex)
            modes.removeAt(modes.lastIndex)
        } else {
            interpolationDepths[interpolationDepths.lastIndex] = depth - 1
            closeDelimiter('{')
            val start = offset
            offset++
            emit(TokenKind.RBRACE, start, offset)
        }
    }

    private fun lexIdentifier() {
        val start = offset
        offset++
        while (offset < text.length && isIdentifierPart(text[offset])) {
            offset++
        }
        val value = text.substring(start, offset)
        val kind = if (value in KEYWORDS) TokenKind.KEYWORD else TokenKind.IDENTIFIER
        emit(kind, start, offset, value)
    }

    private fun lexNumber() {
        val start = offset
        var isFloat = false

        consumeDigits()
        if (text.getOrNull(offset) == '.' && text.getOrNull(offset + 1)?.isDigit() == true) {
            isFloat = true
            offset++
            consumeDigits()
        }

        val exponent = text.getOrNull(offset)
        if (exponent == 'e' || exponent == 'E') {
            val exponentStart = offset
            offset++
            if (text.getOrNull(offset) == '+' || text.getOrNull(offset) == '-') {
                offset++
            }
            if (text.getOrNull(offset)?.isDigit() == true) {
                isFloat = true
                consumeDigits()
            } else {
                offset = exponentStart
                diagnostics.error("Floating-point exponent has no digits", Span(exponentStart, exponentStart + 1))
            }
        }

        val kind = if (isFloat) TokenKind.FLOAT_LITERAL else TokenKind.INT_LITERAL
        emit(kind, start, offset)
    }

    private fun consumeDigits() {
        while (offset < text.length) {
            val char = text[offset]
            if (char.isDigit() || char == '_') {
                offset++
            } else {
                break
            }
        }
    }

    private fun lexCharLiteral() {
        val start = offset
        offset++

        if (offset >= text.length || text[offset] == '\n' || text[offset] == '\r') {
            diagnostics.error("Unclosed character literal", Span(start, offset))
            emit(TokenKind.CHAR_LITERAL, start, offset, "\uFFFD")
            return
        }

        val value: Char
        if (text[offset] == '\\') {
            value = readEscape(EscapeContext.CHAR) ?: '\uFFFD'
        } else {
            value = text[offset]
            offset++
        }

        if (text.getOrNull(offset) == '\'') {
            offset++
        } else {
            while (offset < text.length && text[offset] != '\'' && text[offset] != '\n' && text[offset] != '\r') {
                offset++
            }
            if (text.getOrNull(offset) == '\'') {
                offset++
            }
            diagnostics.error("Character literal must contain exactly one UTF-16 code unit", Span(start, offset))
        }
        emit(TokenKind.CHAR_LITERAL, start, offset, value.toString())
    }

    private fun lexString() {
        var segmentStart = offset
        val decoded = StringBuilder()

        while (offset < text.length) {
            when (val char = text[offset]) {
                '"' -> {
                    emitStringText(segmentStart, offset, decoded)
                    val start = offset
                    offset++
                    emit(TokenKind.STRING_END, start, offset)
                    modes.removeAt(modes.lastIndex)
                    return
                }

                '$' -> {
                    when {
                        peek(1) == '{' -> {
                            emitStringText(segmentStart, offset, decoded)
                            val start = offset
                            offset += 2
                            emit(TokenKind.STRING_INTERP_START, start, offset, "\${")
                            modes.add(Mode.INTERPOLATION)
                            interpolationDepths.add(1)
                            return
                        }

                        peek(1).let(::isIdentifierStart) -> {
                            emitStringText(segmentStart, offset, decoded)
                            val start = offset
                            offset++
                            emit(TokenKind.STRING_INTERP_START, start, offset, "$")
                            val identifierStart = offset
                            while (offset < text.length && isIdentifierPart(text[offset])) {
                                offset++
                            }
                            if (offset > identifierStart) {
                                emit(
                                    TokenKind.IDENTIFIER,
                                    identifierStart,
                                    offset,
                                    text.substring(identifierStart, offset),
                                )
                            }
                            emit(TokenKind.STRING_INTERP_END, offset, offset)
                            segmentStart = offset
                            decoded.setLength(0)
                        }

                        else -> {
                            decoded.append('$')
                            offset++
                        }
                    }
                }

                '\\' -> {
                    val escaped = readEscape(EscapeContext.STRING)
                    if (escaped != null) {
                        decoded.append(escaped)
                    }
                }

                '\n', '\r' -> {
                    diagnostics.error("String literal cannot contain an unescaped newline", Span(offset, offset + 1), listOf("Use \\n for a newline."))
                    decoded.append(if (char == '\r' && peek(1) == '\n') "\r\n" else char.toString())
                    offset += if (char == '\r' && peek(1) == '\n') 2 else 1
                }

                else -> {
                    decoded.append(char)
                    offset++
                }
            }
        }

        emitStringText(segmentStart, offset, decoded)
        diagnostics.error("Unclosed string literal", Span(segmentStart, text.length))
        emit(TokenKind.STRING_END, text.length, text.length)
        modes.removeAt(modes.lastIndex)
    }

    private fun emitStringText(start: Int, end: Int, decoded: StringBuilder) {
        if (decoded.isEmpty())
            return
        emit(TokenKind.STRING_TEXT, start, end, decoded.toString())
        decoded.setLength(0)
    }

    private fun readEscape(context: EscapeContext): Char? {
        val escapeStart = offset
        offset++
        if (offset >= text.length) {
            diagnostics.error("Incomplete escape sequence", Span(escapeStart, offset))
            return null
        }
        val char = text[offset]
        offset++
        return when (char) {
            'n'  -> '\n'
            't'  -> '\t'
            '\\' -> '\\'
            '"'  -> {
                if (context == EscapeContext.CHAR) {
                    invalidEscape(escapeStart)
                }
                '"'
            }
            '\'' -> {
                if (context == EscapeContext.STRING) {
                    invalidEscape(escapeStart)
                }
                '\''
            }
            '$'  -> {
                if (context == EscapeContext.CHAR) {
                    invalidEscape(escapeStart)
                }
                '$'
            }
            'u'  -> readUnicodeEscape(escapeStart)
            else -> {
                invalidEscape(escapeStart)
                char
            }
        }
    }

    private fun readUnicodeEscape(escapeStart: Int): Char {
        if (offset + 4 > text.length) {
            diagnostics.error("\\u escape must be followed by four hexadecimal digits", Span(escapeStart, text.length),)
            offset = text.length
            return '\uFFFD'
        }
        var value = 0
        var valid = true
        repeat(4) {
            val digit = text[offset].digitToIntOrNull(16)
            if (digit == null) {
                valid = false
            } else {
                value = value * 16 + digit
            }
            offset++
        }
        if (!valid) {
            diagnostics.error("\\u escape contains a non-hexadecimal character", Span(escapeStart, offset),)
            return '\uFFFD'
        }
        return value.toChar()
    }

    private fun invalidEscape(escapeStart: Int) {
        diagnostics.error("Invalid escape sequence", Span(escapeStart, offset),
            listOf("String escapes: \\n, \\t, \\\\, \\\", \\$, \\uXXXX; character escapes: \\n, \\t, \\\\, \\', \\uXXXX."))
    }

    private fun lexSymbol() {
        val start = offset
        val char = text[offset]
        if (isSymbolIdentifierChar(char)) {
            while (offset < text.length && isSymbolIdentifierChar(text[offset])) offset++
            emit(TokenKind.SYMBOL_IDENTIFIER, start, offset)
            return
        }
        val kind = when (char) {
            '{' -> {
                if (modes.last() == Mode.INTERPOLATION) {
                    interpolationDepths[interpolationDepths.lastIndex] = interpolationDepths.last() + 1
                }
                openDelimiter('{')
                TokenKind.LBRACE
            }
            '}' -> {
                closeDelimiter('{')
                TokenKind.RBRACE
            }
            '(' -> {
                openDelimiter('(')
                TokenKind.LPAREN
            }
            ')' -> {
                closeDelimiter('(')
                TokenKind.RPAREN
            }
            '[' -> {
                openDelimiter('[')
                TokenKind.LBRACKET
            }
            ']' -> {
                closeDelimiter('[')
                TokenKind.RBRACKET
            }
            ',' -> TokenKind.COMMA
            ':' -> if (peek(1) == ':') {
                offset++
                TokenKind.COLON_COLON
            } else {
                TokenKind.COLON
            }
            ';' -> TokenKind.SEMICOLON
            '.' -> TokenKind.DOT
            '@' -> TokenKind.AT
            '+' -> TokenKind.PLUS
            '*' -> TokenKind.STAR
            '/' -> TokenKind.SLASH
            '%' -> TokenKind.PERCENT
            '|' -> if (peek(1) == '|') {
                offset++
                TokenKind.OROR
            } else {
                TokenKind.PIPE
            }
            '&' -> if (peek(1) == '&') {
                offset++
                TokenKind.ANDAND
            } else {
                TokenKind.AMPERSAND
            }
            '-' -> if (peek(1) == '>') {
                offset++
                TokenKind.ARROW
            } else {
                TokenKind.MINUS
            }
            '=' -> when {
                peek(1) == '>' && peek(2) == '>' -> {
                    offset += 2
                    TokenKind.TYPE_LAMBDA_ARROW
                }
                peek(1) == '>' -> {
                    offset++
                    TokenKind.FAT_ARROW
                }
                peek(1) == '=' -> {
                    offset++
                    TokenKind.EQEQ
                }
                else -> TokenKind.EQUAL
            }
            '!' -> if (peek(1) == '=') {
                offset++
                TokenKind.BANGEQ
            } else {
                TokenKind.BANG
            }
            '<' -> if (peek(1) == '=') {
                offset++
                TokenKind.LTE
            } else {
                TokenKind.LT
            }
            '>' -> if (peek(1) == '=') {
                offset++
                TokenKind.GTE
            } else {
                TokenKind.GT
            }
            else -> {
                diagnostics.error("Unrecognized character '$char'", Span(offset, offset + 1))
                offset++
                return
            }
        }
        offset++
        emit(kind, start, offset)
    }

    private fun closeUnclosedLiterals() {
        if (modes.size == 1) return

        diagnostics.error("Unclosed string interpolation", Span(offset, offset))
        while (modes.size > 1) {
            when (modes.last()) {
                Mode.INTERPOLATION -> {
                    emit(TokenKind.STRING_INTERP_END, offset, offset)
                    interpolationDepths.removeAt(interpolationDepths.lastIndex)
                }
                Mode.STRING        -> emit(TokenKind.STRING_END, offset, offset)
                Mode.NORMAL        -> Unit
            }
            modes.removeAt(modes.lastIndex)
        }
    }

    private fun emit(kind: TokenKind, start: Int, end: Int, text: String = this.text.substring(start, end)) {
        tokens.add(Token(kind, text, Span(start, end)))
    }

    private fun peek(distance: Int): Char = text.getOrNull(offset + distance) ?: '\u0000'

    private fun isIdentifierStart(char: Char): Boolean = char == '_' || Character.isLetter(char)

    private fun isIdentifierPart(char: Char): Boolean = char == '_' || Character.isLetterOrDigit(char)

    private fun isSymbolIdentifierChar(char: Char): Boolean {
        if (char.code < 0x80) return char == '?' || char == '^' || char == '~'
        if (Character.isSurrogate(char)) return false
        return when (Character.getType(char)) {
            Character.MATH_SYMBOL.toInt(),
            Character.OTHER_SYMBOL.toInt(),
            Character.CURRENCY_SYMBOL.toInt() -> true
            else -> false
        }
    }

    private enum class Mode {
        NORMAL,
        STRING,
        INTERPOLATION,
    }

    private enum class EscapeContext {
        STRING,
        CHAR,
    }
}