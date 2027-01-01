package dev.natsu.intellij

import com.intellij.psi.tree.IElementType
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NatsuHighlighterTest : BasePlatformTestCase() {
    fun testHighlightLexerCoversSourceAndClassifiesTokens() {
        val code = """
            namespace app

            // line comment
            /* block /* nested */ comment */
            def main(): Unit @io = println("hello ${'$'}{1 + 2}")
            @pure
            class Foo { val x = 42 }
        """.trimIndent()
        val lexer = NatsuHighlightLexer()
        lexer.start(code)
        val tokens = mutableListOf<Pair<IElementType, String>>()
        while (lexer.tokenType != null) {
            val type = lexer.tokenType!!
            tokens += type to code.substring(lexer.tokenStart, lexer.tokenEnd)
            lexer.advance()
        }

        assertEquals(code, tokens.joinToString("") { it.second })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.KEYWORD && it.second == "def" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.FUNCTION_NAME && it.second == "main" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.ANNOTATION && it.second == "io" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.NUMBER && it.second == "42" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.TYPE_NAME && it.second == "Foo" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.LINE_COMMENT && it.second == "// line comment" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.BLOCK_COMMENT && it.second.contains("nested") })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.STRING && it.second.contains("hello") })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.OPERATOR && it.second == "=" })
    }

    fun testHighlightLexerRecognizesInlineAndNoninlineModifiers() {
        val code = """
            inline class UserId(let id: Int)

            noninline def plain(): Int = 1
        """.trimIndent()
        val lexer = NatsuHighlightLexer()
        lexer.start(code)
        val tokens = mutableListOf<Pair<IElementType, String>>()
        while (lexer.tokenType != null) {
            val type = lexer.tokenType!!
            tokens += type to code.substring(lexer.tokenStart, lexer.tokenEnd)
            lexer.advance()
        }

        assertEquals(code, tokens.joinToString("") { it.second })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.KEYWORD && it.second == "inline" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.KEYWORD && it.second == "noninline" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.TYPE_NAME && it.second == "UserId" })
    }

    fun testHighlightLexerRecognizesVarargKeyword() {
        val code = """
            def collect(vararg values: List[Int]): Int = values.length()
        """.trimIndent()
        val lexer = NatsuHighlightLexer()
        lexer.start(code)
        val tokens = mutableListOf<Pair<IElementType, String>>()
        while (lexer.tokenType != null) {
            val type = lexer.tokenType!!
            tokens += type to code.substring(lexer.tokenStart, lexer.tokenEnd)
            lexer.advance()
        }

        assertEquals(code, tokens.joinToString("") { it.second })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.KEYWORD && it.second == "vararg" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.IDENTIFIER && it.second == "values" })
    }

    fun testHighlightLexerClassifiesSymbolicNames() {
        val code = """
            operator def +(a: ¥, b: ¥): ¥ = a
            def ?(a: ¥): ¥ = a
            class ¥(let value: Int)
        """.trimIndent()
        val lexer = NatsuHighlightLexer()
        lexer.start(code)
        val tokens = mutableListOf<Pair<IElementType, String>>()
        while (lexer.tokenType != null) {
            val type = lexer.tokenType!!
            tokens += type to code.substring(lexer.tokenStart, lexer.tokenEnd)
            lexer.advance()
        }

        assertEquals(code, tokens.joinToString("") { it.second })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.KEYWORD && it.second == "operator" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.FUNCTION_NAME && it.second == "+" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.FUNCTION_NAME && it.second == "?" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.TYPE_NAME && it.second == "¥" })
    }

    fun testHighlightLexerClassifiesOperatorTokenNames() {
        val code = """
            class **(let *: Int, let &&: Int)

            operator def +(a: **, b: **): ** = a

            def main(): Unit = {
              let box: ** = **(1, 2)
              box.*
              let result = 1 * 2
            }
        """.trimIndent()
        val lexer = NatsuHighlightLexer()
        lexer.start(code)
        val tokens = mutableListOf<Pair<IElementType, String>>()
        while (lexer.tokenType != null) {
            val type = lexer.tokenType!!
            tokens += type to code.substring(lexer.tokenStart, lexer.tokenEnd)
            lexer.advance()
        }

        assertEquals(code, tokens.joinToString("") { it.second })
        assertTrue(tokens.count { it.first == NatsuTokenTypes.TYPE_NAME && it.second == "*" } >= 2)
        assertTrue(tokens.any { it.first == NatsuTokenTypes.FUNCTION_NAME && it.second == "+" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.IDENTIFIER && it.second == "&&" })
        assertTrue(tokens.any { it.first == NatsuTokenTypes.OPERATOR && it.second == "*" })
    }

    fun testNatFileUsesPluginLanguage() {
        val file = myFixture.configureByText("test.nat", "def main(): Unit @io = ()\n")
        assertTrue(file is NatsuPsiFile)
        assertEquals(NatsuLanguage, file.language)
    }
}
