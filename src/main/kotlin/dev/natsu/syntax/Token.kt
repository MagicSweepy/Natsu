package dev.natsu.syntax

val KEYWORDS: Set<String> = setOf(
    "namespace",
    "using",
    "def",
    "let",
    "var",
    "by",
    "if",
    "else",
    "true",
    "false",
    "effect",
    "handle",
    "with",
    "throw",
    "catch",
    "match",
    "enum",
    "case",
    "default",
    "trait",
    "class",
    "object",
    "expose",
    "abstract",
    "open",
    "override",
    "private",
    "protected",
    "public",
    "package",
    "internal",
    "super",
    "pure",
    "extern",
    "lazy",
    "tailrec",
    "operator",
    "infix",
    "inline",
    "noninline",
    "vararg")

enum class TokenKind {
    EOF,
    NEWLINE,
    IDENTIFIER,
    SYMBOL_IDENTIFIER,
    KEYWORD,
    INT_LITERAL,
    FLOAT_LITERAL,
    CHAR_LITERAL,
    STRING_START,
    STRING_TEXT,
    STRING_INTERP_START,
    STRING_INTERP_END,
    STRING_END,
    LBRACE,
    RBRACE,
    LPAREN,
    RPAREN,
    LBRACKET,
    RBRACKET,
    COMMA,
    COLON,
    SEMICOLON,
    DOT,
    AT,
    ARROW,
    FAT_ARROW,
    TYPE_LAMBDA_ARROW,
    COLON_COLON,
    EQUAL,
    EQEQ,
    BANGEQ,
    LT,
    LTE,
    GT,
    GTE,
    PLUS,
    MINUS,
    STAR,
    SLASH,
    PERCENT,
    BANG,
    ANDAND,
    OROR,
    PIPE,
    AMPERSAND,
}

data class Token(val kind: TokenKind, val text: String, val span: Span) {
    fun describe(): String = when (kind) {
        TokenKind.EOF                 -> "end of file"
        TokenKind.NEWLINE             -> "newline"
        TokenKind.IDENTIFIER          -> "identifier '$text'"
        TokenKind.SYMBOL_IDENTIFIER   -> "symbol identifier '$text'"
        TokenKind.KEYWORD             -> "keyword '$text'"
        TokenKind.INT_LITERAL,
        TokenKind.FLOAT_LITERAL       -> "number '$text'"
        TokenKind.CHAR_LITERAL        -> "character literal"
        TokenKind.STRING_START        -> "string start"
        TokenKind.STRING_TEXT         -> "string text"
        TokenKind.STRING_INTERP_START -> "string interpolation start"
        TokenKind.STRING_INTERP_END   -> "string interpolation end"
        TokenKind.STRING_END          -> "string end"
        else                          -> "'$text'"
    }
}