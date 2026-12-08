package dev.natsu.syntax

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.source.SourceFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LexerTest {
    @Test
    fun `lexes declarations and separators`() {
        val outcome = lex(
            """
            namespace demo
            let answer = 42
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                TokenKind.KEYWORD,
                TokenKind.IDENTIFIER,
                TokenKind.NEWLINE,
                TokenKind.KEYWORD,
                TokenKind.IDENTIFIER,
                TokenKind.EQUAL,
                TokenKind.INT_LITERAL,
                TokenKind.EOF,
            ),
            outcome.tokens.map { it.kind },
        )
        assertEquals("namespace", outcome.tokens[0].text)
        assertEquals("demo", outcome.tokens[1].text)
        assertTrue(outcome.diagnostics.isEmpty())
    }

    @Test
    fun `lexes package internal and default as keywords`() {
        val outcome = lex("package internal default")

        assertEquals(
            listOf(TokenKind.KEYWORD, TokenKind.KEYWORD, TokenKind.KEYWORD, TokenKind.EOF),
            outcome.tokens.map { it.kind },
        )
        assertTrue(outcome.diagnostics.isEmpty())
    }

    @Test
    fun `suppresses newlines inside parentheses and brackets`() {
        val outcome = lex(
            """
            foo(
              1,
              2
            )
            let xs: List[
              Int
            ] = xs
            """.trimIndent(),
        )

        val kinds = outcome.tokens.map { it.kind }
        assertEquals(1, kinds.count { it == TokenKind.NEWLINE })
        assertTrue(outcome.diagnostics.isEmpty())
    }

    @Test
    fun `lexes nested comments`() {
        val outcome = lex(
            """
            /* outer
               /* inner */
            */
            let x = 1 // trailing
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                TokenKind.NEWLINE,
                TokenKind.KEYWORD,
                TokenKind.IDENTIFIER,
                TokenKind.EQUAL,
                TokenKind.INT_LITERAL,
                TokenKind.EOF,
            ),
            outcome.tokens.map { it.kind },
        )
        assertTrue(outcome.diagnostics.isEmpty())
    }

    @Test
    fun `lexes string interpolation`() {
        val outcome = lex("\"Hello, \$name! sum=\${a + b}\"")

        assertEquals(
            listOf(
                TokenKind.STRING_START,
                TokenKind.STRING_TEXT,
                TokenKind.STRING_INTERP_START,
                TokenKind.IDENTIFIER,
                TokenKind.STRING_INTERP_END,
                TokenKind.STRING_TEXT,
                TokenKind.STRING_INTERP_START,
                TokenKind.IDENTIFIER,
                TokenKind.PLUS,
                TokenKind.IDENTIFIER,
                TokenKind.STRING_INTERP_END,
                TokenKind.STRING_END,
                TokenKind.EOF,
            ),
            outcome.tokens.map { it.kind },
        )
        assertEquals("Hello, ", outcome.tokens[1].text)
        assertEquals("name", outcome.tokens[3].text)
        assertEquals("! sum=", outcome.tokens[5].text)
        assertTrue(outcome.diagnostics.isEmpty())
    }

    @Test
    fun `decodes escapes and unicode`() {
        val outcome = lex("\"a\\n\\u0042\\\$c\" 'x' '\\n'")

        assertEquals("a\nB\$c", outcome.tokens[1].text)
        assertEquals("x", outcome.tokens[3].text)
        assertEquals("\n", outcome.tokens[4].text)
        assertTrue(outcome.diagnostics.isEmpty())
    }

    @Test
    fun `reports unterminated string`() {
        val outcome = lex("\"hello")

        assertTrue(outcome.diagnostics.any { it.message == "Unclosed string literal" })
    }

    @Test
    fun `reports illegal character`() {
        val outcome = lex("let x = #")

        assertTrue(outcome.diagnostics.any { it.message == "Unrecognized character '#'" })
    }

    @Test
    fun `reports unterminated block comment`() {
        val outcome = lex("/* open")

        assertTrue(outcome.diagnostics.any { it.message == "Unclosed block comment" })
    }

    private fun lex(text: String): LexOutcome {
        val source = SourceFile("test.nat", text)
        val diagnostics = DiagnosticPool()
        val tokens = Lexer(source, diagnostics).lex()
        return LexOutcome(tokens, diagnostics.items)
    }

    private data class LexOutcome(
        val tokens: List<Token>,
        val diagnostics: List<dev.natsu.diagnostic.Diagnostic>,
    )
}
