package dev.natsu.intellij

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.source.SourceFile
import dev.natsu.syntax.Lexer
import dev.natsu.syntax.Token
import dev.natsu.syntax.TokenKind

internal object NatsuIdentifiers {
    private val SAFE_SYMBOL_TOKENS = setOf(
        TokenKind.SYMBOL_IDENTIFIER,
        TokenKind.STAR,
        TokenKind.PERCENT,
        TokenKind.AMPERSAND,
        TokenKind.PIPE,
        TokenKind.ANDAND,
        TokenKind.OROR,
    )
    private val SYMBOL_TOKENS = SAFE_SYMBOL_TOKENS + setOf(
        TokenKind.PLUS,
        TokenKind.MINUS,
        TokenKind.SLASH,
        TokenKind.BANG,
    )

    data class Occurrence(val start: Int, val end: Int, val text: String)

    fun at(text: String, offset: Int): String? = occurrenceAt(text, offset)?.text

    fun rangeAt(text: String, offset: Int): Pair<Int, Int>? =
        occurrenceAt(text, offset)?.let { it.start to it.end }

    fun isIdentifier(text: String): Boolean =
        occurrenceAt(text, 0)?.let { it.start == 0 && it.end == text.length } == true

    fun occurrences(text: String): List<Occurrence> {
        if (text.isEmpty()) return emptyList()
        val tokens = Lexer(SourceFile("identifiers.nat", text), DiagnosticPool()).lex()
            .filter { it.kind != TokenKind.EOF }
        return occurrences(tokens, text)
    }

    fun occurrences(tokens: List<Token>, text: String): List<Occurrence> {
        val result = arrayListOf<Occurrence>()
        val nameTokens = BooleanArray(tokens.size)
        var index = 0
        while (index < tokens.size) {
            val token = tokens[index]
            if (token.kind == TokenKind.IDENTIFIER) {
                result.add(Occurrence(token.span.start, token.span.end, token.text))
                nameTokens[index] = true
                index++
                continue
            }
            if (token.kind in SYMBOL_TOKENS) {
                val previous = tokens.getOrNull(index - 1)
                val memberOrDeclarationName = previous?.kind == TokenKind.DOT ||
                    (previous?.kind == TokenKind.KEYWORD && previous.text == "def")
                val startsName = memberOrDeclarationName ||
                    token.kind == TokenKind.SYMBOL_IDENTIFIER ||
                    (token.kind in SAFE_SYMBOL_TOKENS && !previousEndsExpression(tokens, index - 1, nameTokens))
                if (startsName) {
                    val allowedTokens = if (memberOrDeclarationName) SYMBOL_TOKENS else SAFE_SYMBOL_TOKENS
                    var end = index + 1
                    while (end < tokens.size &&
                           tokens[end].kind in allowedTokens &&
                           tokens[end].span.start == tokens[end - 1].span.end) {
                        end++
                    }
                    val start = token.span.start
                    val lastEnd = tokens[end - 1].span.end
                    result.add(Occurrence(start, lastEnd, text.substring(start, lastEnd)))
                    for (nameIndex in index until end) nameTokens[nameIndex] = true
                    index = end
                    continue
                }
            }
            index++
        }
        return result
    }

    fun occurrenceAt(text: String, offset: Int): Occurrence? {
        if (text.isEmpty()) return null
        val occurrences = occurrences(text)
        if (occurrences.isEmpty()) return null
        val position = offset.coerceIn(0, text.length)
        return occurrences.firstOrNull { position > it.start && position < it.end }
            ?: occurrences.firstOrNull { position == it.start }
            ?: occurrences.lastOrNull { position == it.end }
    }

    fun findOccurrence(text: String, from: Int, to: Int, name: String): Occurrence? {
        val tokens = Lexer(SourceFile("identifiers.nat", text), DiagnosticPool()).lex()
            .filter { it.kind != TokenKind.EOF }
        return occurrences(tokens, text).firstOrNull { it.text == name && it.start >= from && it.end <= to }
    }

    private fun previousEndsExpression(tokens: List<Token>, index: Int, nameTokens: BooleanArray): Boolean {
        if (index < 0) return false
        val token = tokens[index]
        return when (token.kind) {
            TokenKind.IDENTIFIER,
            TokenKind.SYMBOL_IDENTIFIER,
            TokenKind.INT_LITERAL,
            TokenKind.FLOAT_LITERAL,
            TokenKind.CHAR_LITERAL,
            TokenKind.STRING_END,
            TokenKind.RPAREN,
            TokenKind.RBRACKET,
            TokenKind.RBRACE -> true
            TokenKind.KEYWORD -> token.text == "true" || token.text == "false" || token.text == "super"
            in SYMBOL_TOKENS -> nameTokens[index]
            else -> false
        }
    }
}
