package dev.natsu.intellij

import com.intellij.psi.tree.IElementType

object NatsuTokenTypes {
    val KEYWORD: IElementType = IElementType("NATSU_KEYWORD", NatsuLanguage)
    val IDENTIFIER: IElementType = IElementType("NATSU_IDENTIFIER", NatsuLanguage)
    val TYPE_NAME: IElementType = IElementType("NATSU_TYPE_NAME", NatsuLanguage)
    val FUNCTION_NAME: IElementType = IElementType("NATSU_FUNCTION_NAME", NatsuLanguage)
    val ANNOTATION: IElementType = IElementType("NATSU_ANNOTATION", NatsuLanguage)
    val STRING: IElementType = IElementType("NATSU_STRING", NatsuLanguage)
    val CHAR: IElementType = IElementType("NATSU_CHAR", NatsuLanguage)
    val NUMBER: IElementType = IElementType("NATSU_NUMBER", NatsuLanguage)
    val LINE_COMMENT: IElementType = IElementType("NATSU_LINE_COMMENT", NatsuLanguage)
    val BLOCK_COMMENT: IElementType = IElementType("NATSU_BLOCK_COMMENT", NatsuLanguage)
    val OPERATOR: IElementType = IElementType("NATSU_OPERATOR", NatsuLanguage)
    val WHITESPACE: IElementType = IElementType("NATSU_WHITESPACE", NatsuLanguage)
}
