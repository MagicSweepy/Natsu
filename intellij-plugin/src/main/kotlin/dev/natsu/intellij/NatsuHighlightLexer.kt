package dev.natsu.intellij

import com.intellij.lexer.LexerBase
import com.intellij.psi.tree.IElementType
import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.source.SourceFile
import dev.natsu.syntax.Lexer as CompilerLexer
import dev.natsu.syntax.Token
import dev.natsu.syntax.TokenKind

private data class RawToken(val type: IElementType, val start: Int, val end: Int)

class NatsuHighlightLexer : LexerBase() {
    private var buffer: CharSequence = ""
    private var tokens: List<RawToken> = emptyList()
    private var index = 0
    private var tokenStart = 0
    private var tokenEnd = 0
    private var bufferEnd = 0

    override fun start(buffer: CharSequence, startOffset: Int, endOffset: Int, initialState: Int) {
        this.buffer = buffer
        bufferEnd = endOffset
        tokens = buildTokens(buffer.toString()).mapNotNull { token ->
            val start = maxOf(token.start, startOffset)
            val end = minOf(token.end, endOffset)
            if (start < end) RawToken(token.type, start, end) else null
        }
        index = 0
        moveToCurrent()
    }

    override fun getState(): Int = 0

    override fun getTokenType(): IElementType? = tokens.getOrNull(index)?.type

    override fun getTokenStart(): Int = tokenStart

    override fun getTokenEnd(): Int = tokenEnd

    override fun advance() {
        if (index < tokens.size) index++
        moveToCurrent()
    }

    override fun getBufferSequence(): CharSequence = buffer

    override fun getBufferEnd(): Int = bufferEnd

    private fun moveToCurrent() {
        val token = tokens.getOrNull(index)
        if (token == null) {
            tokenStart = bufferEnd
            tokenEnd = bufferEnd
        } else {
            tokenStart = token.start
            tokenEnd = token.end
        }
    }

    private fun buildTokens(text: String): List<RawToken> {
        val compilerTokens = CompilerLexer(SourceFile("highlight.nat", text), DiagnosticPool()).lex()
        val occurrences = NatsuIdentifiers.occurrences(compilerTokens, text)
        val tokenStartIndex = HashMap<Int, Int>()
        compilerTokens.forEachIndexed { index, token -> tokenStartIndex[token.span.start] = index }
        val symbolicNameKinds = HashMap<Int, IElementType>()
        occurrences.forEach { occurrence ->
            val firstIndex = tokenStartIndex[occurrence.start] ?: return@forEach
            val kind = symbolicNameKind(compilerTokens.getOrNull(firstIndex - 1))
            var index = firstIndex
            while (index < compilerTokens.size) {
                val token = compilerTokens[index]
                if (token.span.start >= occurrence.end) break
                if (token.span.end <= occurrence.end) {
                    if (token.kind !in SYMBOLIC_TOKENS) break
                    symbolicNameKinds[token.span.start] = kind
                }
                if (token.span.end >= occurrence.end) break
                index++
            }
        }
        val result = ArrayList<RawToken>()
        var cursor = 0
        var previous: Token? = null
        compilerTokens.forEach { token ->
            if (token.kind == TokenKind.EOF) return@forEach
            val start = token.span.start.coerceIn(0, text.length)
            val end = token.span.end.coerceIn(0, text.length)
            if (start > cursor) appendGap(text, cursor, start, result)
            if (end > start) {
                result.add(RawToken(classify(token, previous, symbolicNameKinds[token.span.start]), start, end))
                if (token.kind != TokenKind.NEWLINE) previous = token
            }
            cursor = maxOf(cursor, end)
        }
        if (cursor < text.length) appendGap(text, cursor, text.length, result)
        return result
    }

    private fun symbolicNameKind(previous: Token?): IElementType = when {
        previous?.kind == TokenKind.KEYWORD && previous.text == "def" -> NatsuTokenTypes.FUNCTION_NAME
        previous?.kind == TokenKind.KEYWORD && previous.text in TYPE_DECLARATION_KEYWORDS -> NatsuTokenTypes.TYPE_NAME
        previous?.kind == TokenKind.AT -> NatsuTokenTypes.ANNOTATION
        else -> NatsuTokenTypes.IDENTIFIER
    }

    private fun classify(token: Token, previous: Token?, symbolicNameKind: IElementType?): IElementType =
        when (token.kind) {
            TokenKind.KEYWORD -> NatsuTokenTypes.KEYWORD
            TokenKind.IDENTIFIER -> classifyIdentifier(token, previous)
            TokenKind.SYMBOL_IDENTIFIER -> symbolicNameKind ?: classifyIdentifier(token, previous)
            TokenKind.PLUS,
            TokenKind.MINUS,
            TokenKind.STAR,
            TokenKind.SLASH,
            TokenKind.PERCENT,
            TokenKind.BANG,
            TokenKind.AMPERSAND,
            TokenKind.PIPE,
            TokenKind.ANDAND,
            TokenKind.OROR -> symbolicNameKind ?: NatsuTokenTypes.OPERATOR
            TokenKind.INT_LITERAL,
            TokenKind.FLOAT_LITERAL -> NatsuTokenTypes.NUMBER
            TokenKind.CHAR_LITERAL -> NatsuTokenTypes.CHAR
            TokenKind.STRING_START,
            TokenKind.STRING_TEXT,
            TokenKind.STRING_INTERP_START,
            TokenKind.STRING_INTERP_END,
            TokenKind.STRING_END -> NatsuTokenTypes.STRING
            TokenKind.AT -> NatsuTokenTypes.ANNOTATION
            TokenKind.NEWLINE -> NatsuTokenTypes.WHITESPACE
            else -> NatsuTokenTypes.OPERATOR
        }

    private fun classifyIdentifier(token: Token, previous: Token?): IElementType = when {
        previous?.kind == TokenKind.AT -> NatsuTokenTypes.ANNOTATION
        previous?.kind == TokenKind.KEYWORD && previous.text == "def" -> NatsuTokenTypes.FUNCTION_NAME
        previous?.kind == TokenKind.KEYWORD && previous.text in TYPE_DECLARATION_KEYWORDS -> NatsuTokenTypes.TYPE_NAME
        token.text.firstOrNull()?.isUpperCase() == true -> NatsuTokenTypes.TYPE_NAME
        else -> NatsuTokenTypes.IDENTIFIER
    }

    private fun appendGap(text: String, start: Int, end: Int, result: MutableList<RawToken>) {
        var index = start
        while (index < end) {
            when {
                isLineCommentStart(text, index, end) -> {
                    val commentStart = index
                    index += 2
                    while (index < end && text[index] != '\n' && text[index] != '\r') index++
                    result.add(RawToken(NatsuTokenTypes.LINE_COMMENT, commentStart, index))
                }
                isBlockCommentStart(text, index, end) -> {
                    val commentStart = index
                    index += 2
                    var depth = 1
                    while (index < end && depth > 0) {
                        when {
                            isBlockCommentStart(text, index, end) -> {
                                depth++
                                index += 2
                            }
                            isBlockCommentEnd(text, index, end) -> {
                                depth--
                                index += 2
                            }
                            else -> index++
                        }
                    }
                    result.add(RawToken(NatsuTokenTypes.BLOCK_COMMENT, commentStart, index))
                }
                else -> {
                    val chunkStart = index
                    while (index < end && !isLineCommentStart(text, index, end) && !isBlockCommentStart(text, index, end)) {
                        index++
                    }
                    if (index > chunkStart) result.add(RawToken(NatsuTokenTypes.WHITESPACE, chunkStart, index))
                }
            }
        }
    }

    private fun isLineCommentStart(text: String, index: Int, end: Int): Boolean =
        index + 1 < end && text[index] == '/' && text[index + 1] == '/'

    private fun isBlockCommentStart(text: String, index: Int, end: Int): Boolean =
        index + 1 < end && text[index] == '/' && text[index + 1] == '*'

    private fun isBlockCommentEnd(text: String, index: Int, end: Int): Boolean =
        index + 1 < end && text[index] == '*' && text[index + 1] == '/'

    private companion object {
        val TYPE_DECLARATION_KEYWORDS = setOf("class", "trait", "enum", "object", "effect", "expose")
        val SYMBOLIC_TOKENS = setOf(
            TokenKind.SYMBOL_IDENTIFIER,
            TokenKind.PLUS,
            TokenKind.MINUS,
            TokenKind.STAR,
            TokenKind.SLASH,
            TokenKind.PERCENT,
            TokenKind.BANG,
            TokenKind.AMPERSAND,
            TokenKind.PIPE,
            TokenKind.ANDAND,
            TokenKind.OROR,
        )
    }
}
