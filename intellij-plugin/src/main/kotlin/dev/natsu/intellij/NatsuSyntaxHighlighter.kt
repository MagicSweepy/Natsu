package dev.natsu.intellij

import com.intellij.lexer.Lexer
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.psi.tree.IElementType

class NatsuSyntaxHighlighter : SyntaxHighlighterBase() {
    override fun getHighlightingLexer(): Lexer = NatsuHighlightLexer()

    override fun getTokenHighlights(tokenType: IElementType): Array<TextAttributesKey> = when (tokenType) {
        NatsuTokenTypes.KEYWORD -> arrayOf(DefaultLanguageHighlighterColors.KEYWORD)
        NatsuTokenTypes.IDENTIFIER -> arrayOf(DefaultLanguageHighlighterColors.IDENTIFIER)
        NatsuTokenTypes.TYPE_NAME -> arrayOf(DefaultLanguageHighlighterColors.CLASS_NAME)
        NatsuTokenTypes.FUNCTION_NAME -> arrayOf(DefaultLanguageHighlighterColors.FUNCTION_DECLARATION)
        NatsuTokenTypes.ANNOTATION -> arrayOf(DefaultLanguageHighlighterColors.METADATA)
        NatsuTokenTypes.STRING -> arrayOf(DefaultLanguageHighlighterColors.STRING)
        NatsuTokenTypes.CHAR -> arrayOf(DefaultLanguageHighlighterColors.STRING)
        NatsuTokenTypes.NUMBER -> arrayOf(DefaultLanguageHighlighterColors.NUMBER)
        NatsuTokenTypes.LINE_COMMENT -> arrayOf(DefaultLanguageHighlighterColors.LINE_COMMENT)
        NatsuTokenTypes.BLOCK_COMMENT -> arrayOf(DefaultLanguageHighlighterColors.BLOCK_COMMENT)
        NatsuTokenTypes.OPERATOR -> arrayOf(DefaultLanguageHighlighterColors.OPERATION_SIGN)
        else -> emptyArray()
    }
}
