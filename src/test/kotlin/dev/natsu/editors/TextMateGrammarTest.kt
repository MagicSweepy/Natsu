package dev.natsu.editors

import dev.natsu.syntax.KEYWORDS
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextMateGrammarTest {
    private val grammarFile = File("editors/intellij/Natsu.tmbundle/Syntaxes/Natsu.tmLanguage.json")

    @Test
    fun `parses and compiles every pattern`() {
        val patterns = patternStrings()
        assertTrue(patterns.isNotEmpty(), "grammar has no match/begin/end patterns")
        patterns.forEach { pattern ->
            try {
                Regex(pattern)
            } catch (error: RuntimeException) {
                throw AssertionError("invalid pattern '$pattern': ${error.message}")
            }
        }
    }

    @Test
    fun `registers the nat file type`() {
        val grammar = Json.parse(grammarFile.readText(Charsets.UTF_8)) as Map<*, *>
        assertEquals("source.natsu", grammar["scopeName"])
        assertEquals(listOf("nat"), grammar["fileTypes"])
        assertTrue((grammar["patterns"] as List<*>).isNotEmpty(), "grammar has no top-level patterns")
    }

    @Test
    fun `covers every keyword from the lexer`() {
        val patterns = patternStrings().joinToString("\n")
        val missing = KEYWORDS.filter { keyword ->
            !Regex("(?<![A-Za-z0-9_])${Regex.escape(keyword)}(?![A-Za-z0-9_])").containsMatchIn(patterns)
        }.sorted()
        assertTrue(missing.isEmpty(),
                   "keywords missing from the TextMate grammar: $missing (see build/designs/04-editor-support.md)")
    }

    private fun patternStrings(): List<String> {
        val grammar = Json.parse(grammarFile.readText(Charsets.UTF_8))
        val patterns = arrayListOf<String>()
        collectPatterns(grammar, patterns)
        return patterns
    }

    private fun collectPatterns(node: Any?, target: MutableList<String>) {
        when (node) {
            is Map<*, *> -> node.forEach { (key, value) ->
                if (key == "match" || key == "begin" || key == "end") {
                    (value as? String)?.let { target.add(it) }
                } else {
                    collectPatterns(value, target)
                }
            }
            is List<*> -> node.forEach { element -> collectPatterns(element, target) }
        }
    }
}

private object Json {
    fun parse(text: String): Any? {
        val reader = Reader(text.trimStart('\uFEFF'))
        val value = reader.value()
        reader.skipSpace()
        require(reader.atEnd) { "trailing content at offset ${reader.offset}" }
        return value
    }

    private class Reader(private val text: String) {
        var offset = 0
            private set

        val atEnd: Boolean
            get() = offset >= text.length

        fun skipSpace() {
            while (!atEnd && text[offset].isWhitespace()) offset++
        }

        fun value(): Any? {
            require(!atEnd) { "unexpected end of input" }
            return when (val char = text[offset]) {
                '{' -> objectValue()
                '[' -> arrayValue()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> {
                    require(char == '-' || char.isDigit()) { "unexpected '$char' at offset $offset" }
                    number()
                }
            }
        }

        private fun objectValue(): Map<String, Any?> {
            expect('{')
            val result = linkedMapOf<String, Any?>()
            skipSpace()
            if (peek() == '}') {
                offset++
                return result
            }
            while (true) {
                skipSpace()
                val key = string()
                skipSpace()
                expect(':')
                skipSpace()
                result[key] = value()
                skipSpace()
                when (peek()) {
                    ',' -> offset++
                    '}' -> {
                        offset++
                        return result
                    }
                    else -> throw IllegalArgumentException("expected ',' or '}' at offset $offset")
                }
            }
        }

        private fun arrayValue(): List<Any?> {
            expect('[')
            val result = arrayListOf<Any?>()
            skipSpace()
            if (peek() == ']') {
                offset++
                return result
            }
            while (true) {
                skipSpace()
                result.add(value())
                skipSpace()
                when (peek()) {
                    ',' -> offset++
                    ']' -> {
                        offset++
                        return result
                    }
                    else -> throw IllegalArgumentException("expected ',' or ']' at offset $offset")
                }
            }
        }

        private fun string(): String {
            expect('"')
            val builder = StringBuilder()
            while (true) {
                require(!atEnd) { "unterminated string" }
                when (val char = text[offset++]) {
                    '"' -> return builder.toString()
                    '\\' -> {
                        require(!atEnd) { "unterminated escape" }
                        when (val escaped = text[offset++]) {
                            'n'  -> builder.append('\n')
                            't'  -> builder.append('\t')
                            'r'  -> builder.append('\r')
                            'b'  -> builder.append('\b')
                            'f'  -> builder.append('\u000C')
                            'u'  -> {
                                require(offset + 4 <= text.length) { "truncated unicode escape" }
                                builder.append(text.substring(offset, offset + 4).toInt(16).toChar())
                                offset += 4
                            }
                            else -> builder.append(escaped)
                        }
                    }
                    else -> builder.append(char)
                }
            }
        }

        private fun number(): Double {
            val start = offset
            if (peek() == '-') offset++
            while (!atEnd && (text[offset].isDigit() || text[offset] in ".eE+-")) offset++
            return text.substring(start, offset).toDouble()
        }

        private fun literal(word: String, value: Any?): Any? {
            require(text.startsWith(word, offset)) { "expected '$word' at offset $offset" }
            offset += word.length
            return value
        }

        private fun expect(char: Char) {
            require(!atEnd && text[offset] == char) { "expected '$char' at offset $offset" }
            offset++
        }

        private fun peek(): Char = if (atEnd) '\u0000' else text[offset]
    }
}
