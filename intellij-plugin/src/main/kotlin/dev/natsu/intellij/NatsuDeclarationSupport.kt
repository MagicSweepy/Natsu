package dev.natsu.intellij

import com.intellij.psi.PsiElement
import com.intellij.psi.tree.IElementType
import dev.natsu.ide.IdeSymbolKind

internal object NatsuDeclarationSupport {
    fun kindOf(type: IElementType): IdeSymbolKind? = when (type) {
        NatsuElementTypes.FUNCTION -> IdeSymbolKind.FUNCTION
        NatsuElementTypes.VALUE -> IdeSymbolKind.VALUE
        NatsuElementTypes.CLASS -> IdeSymbolKind.CLASS
        NatsuElementTypes.TRAIT -> IdeSymbolKind.TRAIT
        NatsuElementTypes.OBJECT -> IdeSymbolKind.OBJECT
        NatsuElementTypes.ENUM -> IdeSymbolKind.ENUM
        NatsuElementTypes.ENUM_CASE -> IdeSymbolKind.ENUM_CASE
        NatsuElementTypes.EFFECT -> IdeSymbolKind.EFFECT
        NatsuElementTypes.OPERATION -> IdeSymbolKind.OPERATION
        NatsuElementTypes.EXPOSE -> IdeSymbolKind.EXPOSE
        else -> null
    }

    fun isMemberOrTopLevel(element: PsiElement): Boolean {
        val parentType = element.node.treeParent?.elementType ?: return false
        return parentType in CONTAINER_TYPES
    }

    fun declarationName(element: PsiElement, kind: IdeSymbolKind): String? {
        val keywords = keywordsFor(kind)
        var child = element.node.firstChildNode
        var afterKeyword = false
        while (child != null) {
            if (child.firstChildNode == null && child.elementType != NatsuTokenTypes.WHITESPACE) {
                if (!afterKeyword) {
                    afterKeyword = child.text in keywords
                } else {
                    return child.text.takeIf { child.elementType in NAME_TOKENS }
                }
            }
            child = child.treeNext
        }
        return null
    }

    fun label(kind: IdeSymbolKind): String = when (kind) {
        IdeSymbolKind.NAMESPACE -> "namespace"
        IdeSymbolKind.FUNCTION -> "function"
        IdeSymbolKind.VALUE -> "value"
        IdeSymbolKind.CLASS -> "class"
        IdeSymbolKind.TRAIT -> "trait"
        IdeSymbolKind.OBJECT -> "object"
        IdeSymbolKind.ENUM -> "enum"
        IdeSymbolKind.ENUM_CASE -> "enum case"
        IdeSymbolKind.EFFECT -> "effect"
        IdeSymbolKind.OPERATION -> "operation"
        IdeSymbolKind.EXPOSE -> "expose"
        IdeSymbolKind.TYPE -> "type"
        IdeSymbolKind.CONSTRUCTOR -> "constructor"
        IdeSymbolKind.PARAMETER -> "parameter"
        IdeSymbolKind.LOCAL -> "local"
        IdeSymbolKind.FIELD -> "field"
        IdeSymbolKind.EXTERNAL -> "external"
    }

    private fun keywordsFor(kind: IdeSymbolKind): Set<String> = when (kind) {
        IdeSymbolKind.FUNCTION, IdeSymbolKind.OPERATION -> setOf("def")
        IdeSymbolKind.VALUE -> setOf("let", "var")
        IdeSymbolKind.ENUM_CASE -> setOf("case")
        IdeSymbolKind.CLASS -> setOf("class")
        IdeSymbolKind.TRAIT -> setOf("trait")
        IdeSymbolKind.OBJECT -> setOf("object")
        IdeSymbolKind.ENUM -> setOf("enum")
        IdeSymbolKind.EFFECT -> setOf("effect")
        IdeSymbolKind.EXPOSE -> setOf("expose")
        else -> emptySet()
    }

    private val CONTAINER_TYPES = setOf(
        NatsuElementTypes.FILE,
        NatsuElementTypes.CLASS,
        NatsuElementTypes.TRAIT,
        NatsuElementTypes.OBJECT,
        NatsuElementTypes.ENUM,
        NatsuElementTypes.EFFECT,
        NatsuElementTypes.EXPOSE,
    )
    private val NAME_TOKENS = setOf(
        NatsuTokenTypes.TYPE_NAME,
        NatsuTokenTypes.FUNCTION_NAME,
        NatsuTokenTypes.IDENTIFIER,
    )
}
