package dev.natsu.intellij

import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.IElementType

object NatsuElementTypes {
    val FILE: IFileElementType = IFileElementType(NatsuLanguage)
    val NAMESPACE: IElementType = IElementType("NATSU_NAMESPACE", NatsuLanguage)
    val FUNCTION: IElementType = IElementType("NATSU_FUNCTION", NatsuLanguage)
    val VALUE: IElementType = IElementType("NATSU_VALUE", NatsuLanguage)
    val CLASS: IElementType = IElementType("NATSU_CLASS", NatsuLanguage)
    val TRAIT: IElementType = IElementType("NATSU_TRAIT", NatsuLanguage)
    val OBJECT: IElementType = IElementType("NATSU_OBJECT", NatsuLanguage)
    val ENUM: IElementType = IElementType("NATSU_ENUM", NatsuLanguage)
    val ENUM_CASE: IElementType = IElementType("NATSU_ENUM_CASE", NatsuLanguage)
    val EFFECT: IElementType = IElementType("NATSU_EFFECT", NatsuLanguage)
    val OPERATION: IElementType = IElementType("NATSU_OPERATION", NatsuLanguage)
    val EXPOSE: IElementType = IElementType("NATSU_EXPOSE", NatsuLanguage)
    val EXPRESSION: IElementType = IElementType("NATSU_EXPRESSION", NatsuLanguage)
    val BLOCK: IElementType = IElementType("NATSU_BLOCK", NatsuLanguage)
    val IF: IElementType = IElementType("NATSU_IF", NatsuLanguage)
    val LAMBDA: IElementType = IElementType("NATSU_LAMBDA", NatsuLanguage)
    val HANDLE: IElementType = IElementType("NATSU_HANDLE", NatsuLanguage)
    val HANDLER_CLAUSE: IElementType = IElementType("NATSU_HANDLER_CLAUSE", NatsuLanguage)
    val MATCH: IElementType = IElementType("NATSU_MATCH", NatsuLanguage)
    val MATCH_BRANCH: IElementType = IElementType("NATSU_MATCH_BRANCH", NatsuLanguage)
    val CALL: IElementType = IElementType("NATSU_CALL", NatsuLanguage)
    val BINARY: IElementType = IElementType("NATSU_BINARY", NatsuLanguage)
    val UNARY: IElementType = IElementType("NATSU_UNARY", NatsuLanguage)
    val ASSIGN: IElementType = IElementType("NATSU_ASSIGN", NatsuLanguage)
    val TUPLE: IElementType = IElementType("NATSU_TUPLE", NatsuLanguage)
    val THROW: IElementType = IElementType("NATSU_THROW", NatsuLanguage)
    val CATCH: IElementType = IElementType("NATSU_CATCH", NatsuLanguage)
}
