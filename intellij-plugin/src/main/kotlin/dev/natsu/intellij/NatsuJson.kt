package dev.natsu.intellij

internal object NatsuJson {
    fun parseDiagnostics(text: String): List<NatsuDiagnostic>? {
        val value = try {
            Reader(text).parseValue()
        } catch (_: IllegalArgumentException) {
            return null
        }
        val entries = value as? List<*> ?: return null
        return entries.mapNotNull { entry ->
            val objectValue = entry as? Map<*, *> ?: return@mapNotNull null
            val file = objectValue["file"] as? String ?: return@mapNotNull null
            val message = objectValue["message"] as? String ?: return@mapNotNull null
            val start = (objectValue["start"] as? Number)?.toInt() ?: 0
            val end = (objectValue["end"] as? Number)?.toInt() ?: start
            val line = (objectValue["line"] as? Number)?.toInt() ?: 1
            val column = (objectValue["column"] as? Number)?.toInt() ?: 1
            val severity = objectValue["severity"] as? String ?: "error"
            NatsuDiagnostic(file, start, end, line, column, severity, message)
        }
    }

    private class Reader(private val text: String) {
        private var index = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (index >= text.length) throw IllegalArgumentException("unexpected end of json")
            return when (val char = text[index]) {
                '['  -> parseArray()
                '{'  -> parseObject()
                '"'  -> parseString()
                't'  -> parseLiteral("true", true)
                'f'  -> parseLiteral("false", false)
                'n'  -> parseLiteral("null", null)
                else -> if (char == '-' || char.isDigit()) parseNumber() else throw IllegalArgumentException("unexpected char '$char'")
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val values = arrayListOf<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                index++
                return values
            }
            while (true) {
                values.add(parseValue())
                skipWhitespace()
                when (next()) {
                    ',' -> Unit
                    ']' -> return values
                    else -> throw IllegalArgumentException("expected ',' or ']'")
                }
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val values = linkedMapOf<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                index++
                return values
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                values[key] = parseValue()
                skipWhitespace()
                when (next()) {
                    ',' -> Unit
                    '}' -> return values
                    else -> throw IllegalArgumentException("expected ',' or '}'")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val result = StringBuilder()
            while (index < text.length) {
                when (val char = text[index++]) {
                    '"'  -> return result.toString()
                    '\\' -> {
                        if (index >= text.length) throw IllegalArgumentException("unterminated escape")
                        when (val escaped = text[index++]) {
                            '"'  -> result.append('"')
                            '\\' -> result.append('\\')
                            '/'  -> result.append('/')
                            'b'  -> result.append('\b')
                            'f'  -> result.append('\u000C')
                            'n'  -> result.append('\n')
                            'r'  -> result.append('\r')
                            't'  -> result.append('\t')
                            'u'  -> {
                                if (index + 4 > text.length) throw IllegalArgumentException("short unicode escape")
                                val code = text.substring(index, index + 4).toIntOrNull(16)
                                    ?: throw IllegalArgumentException("bad unicode escape")
                                result.append(code.toChar())
                                index += 4
                            }
                            else -> throw IllegalArgumentException("bad escape '$escaped'")
                        }
                    }
                    else -> result.append(char)
                }
            }
            throw IllegalArgumentException("unterminated string")
        }

        private fun parseNumber(): Number {
            val start = index
            if (peek() == '-') index++
            while (index < text.length && text[index].isDigit()) index++
            if (index < text.length && text[index] == '.') {
                index++
                while (index < text.length && text[index].isDigit()) index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                while (index < text.length && text[index].isDigit()) index++
            }
            val raw = text.substring(start, index)
            return raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: throw IllegalArgumentException("bad number '$raw'")
        }

        private fun parseLiteral(expected: String, value: Any?): Any? {
            if (!text.startsWith(expected, index)) throw IllegalArgumentException("expected '$expected'")
            index += expected.length
            return value
        }

        private fun skipWhitespace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        private fun peek(): Char? = if (index < text.length) text[index] else null

        private fun next(): Char {
            if (index >= text.length) throw IllegalArgumentException("unexpected end of json")
            return text[index++]
        }

        private fun expect(char: Char) {
            if (next() != char) throw IllegalArgumentException("expected '$char'")
        }
    }
}
