package dev.natsu.intellij

internal object NatsuIdentifiers {
    fun at(text: String, offset: Int): String? {
        if (text.isEmpty()) return null
        var index = offset.coerceIn(0, text.length)
        if (index == text.length || !isIdentifierPart(text.getOrNull(index))) {
            if (index == 0 || !isIdentifierPart(text[index - 1])) return null
            index--
        }
        var start = index
        while (start > 0 && isIdentifierPart(text[start - 1])) start--
        var end = index
        while (end < text.length && isIdentifierPart(text[end])) end++
        return text.substring(start, end).takeIf { it.isNotEmpty() }
    }

    fun isIdentifier(text: String): Boolean =
        text.isNotEmpty() && text.all(::isIdentifierPart)

    private fun isIdentifierPart(char: Char?): Boolean =
        char != null && (char.isLetterOrDigit() || char == '_')
}
