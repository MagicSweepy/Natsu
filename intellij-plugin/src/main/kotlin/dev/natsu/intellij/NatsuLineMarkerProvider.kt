package dev.natsu.intellij

import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProvider
import com.intellij.codeInsight.navigation.NavigationGutterIconBuilder
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.psi.PsiElement
import com.intellij.psi.tree.IElementType
import dev.natsu.ide.IdeSymbolKind

class NatsuLineMarkerProvider : LineMarkerProvider {
    override fun getLineMarkerInfo(element: PsiElement): LineMarkerInfo<*>? {
        val anchorNode = element.node
        if (anchorNode.firstChildNode != null) return null
        val declarationNode = anchorNode.treeParent ?: return null
        if (declarationNode.firstChildNode !== anchorNode) return null
        val declaration = declarationNode.psi
        val kind = kindOf(declarationNode.elementType) ?: fallbackKind(declaration) ?: return null
        if (!isMemberOrTopLevel(declaration)) return null
        val name = declarationName(declaration, kind)
        val companion = companionOf(declaration, kind, name)
        val expose = kind in EXPOSE_TYPES && hasAccompanyingExpose(declaration)
        val icon = if (expose) NatsuIcons.forKindWithExpose(kind) else NatsuIcons.forKind(kind)
        val target = companion ?: declaration
        val tooltip = tooltip(kind, name, companion, expose)
        return NavigationGutterIconBuilder.create(icon)
            .setTarget(target)
            .setTooltipText(tooltip)
            .setAlignment(GutterIconRenderer.Alignment.CENTER)
            .createLineMarkerInfo(element)
    }

    private fun kindOf(type: IElementType): IdeSymbolKind? = when (type) {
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

    private fun isMemberOrTopLevel(element: PsiElement): Boolean {
        val parentType = element.node.treeParent?.elementType ?: return false
        return parentType in CONTAINER_TYPES
    }

    private fun declarationName(element: PsiElement, kind: IdeSymbolKind): String? {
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

    private fun companionOf(element: PsiElement,
                            kind: IdeSymbolKind,
                            name: String?): PsiElement? {
        if (name == null) return null
        val targetTypes = when (kind) {
            IdeSymbolKind.CLASS, IdeSymbolKind.TRAIT, IdeSymbolKind.ENUM, IdeSymbolKind.EFFECT ->
                setOf(NatsuElementTypes.OBJECT)
            IdeSymbolKind.OBJECT -> COMPANION_TYPES
            else -> return null
        }
        val parent = element.node.treeParent ?: return null
        var child = parent.firstChildNode
        while (child != null) {
            if (child !== element.node && child.elementType in targetTypes) {
                val childKind = kindOf(child.elementType) ?: IdeSymbolKind.EXTERNAL
                if (declarationName(child.psi, childKind) == name) return child.psi
            }
            child = child.treeNext
        }
        return null
    }

    private fun fallbackKind(element: PsiElement): IdeSymbolKind? {
        if (!isMemberOrTopLevel(element)) return null
        var child = element.node.firstChildNode
        while (child != null) {
            if (child.firstChildNode == null &&
                child.elementType != NatsuTokenTypes.WHITESPACE &&
                child.text in FALLBACK_KEYWORDS
            ) {
                return IdeSymbolKind.EXTERNAL
            }
            child = child.treeNext
        }
        return null
    }

    private fun hasAccompanyingExpose(element: PsiElement): Boolean {
        val parent = element.node.treeParent ?: return false
        var typeCount = 0
        var exposeCount = 0
        var child = parent.firstChildNode
        while (child != null) {
            if (child.elementType in TYPE_NODE_TYPES) typeCount++
            if (child.elementType == NatsuElementTypes.EXPOSE) exposeCount++
            child = child.treeNext
        }
        return typeCount == 1 && exposeCount > 0
    }

    private fun tooltip(kind: IdeSymbolKind,
                        name: String?,
                        companion: PsiElement?,
                        expose: Boolean): String {
        if (companion != null) {
            val companionKind = kindOf(companion.node.elementType)
            return if (companionKind == IdeSymbolKind.OBJECT) {
                "Navigate to companion object ${name ?: "declaration"}"
            } else {
                "Navigate to ${label(companionKind ?: kind)} ${name ?: "declaration"}"
            }
        }
        val base = buildString {
            append("Natsu ")
            append(label(kind))
            if (name != null) {
                append(' ')
                append(name)
            }
            if (expose) append(" with expose")
        }
        return base
    }

    private fun label(kind: IdeSymbolKind): String = when (kind) {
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

    private companion object {
        val CONTAINER_TYPES = setOf(
            NatsuElementTypes.FILE,
            NatsuElementTypes.CLASS,
            NatsuElementTypes.TRAIT,
            NatsuElementTypes.OBJECT,
            NatsuElementTypes.ENUM,
            NatsuElementTypes.EFFECT,
            NatsuElementTypes.EXPOSE,
        )
        val NAME_TOKENS = setOf(
            NatsuTokenTypes.TYPE_NAME,
            NatsuTokenTypes.FUNCTION_NAME,
            NatsuTokenTypes.IDENTIFIER,
        )
        val EXPOSE_TYPES = setOf(
            IdeSymbolKind.CLASS,
            IdeSymbolKind.TRAIT,
            IdeSymbolKind.OBJECT,
            IdeSymbolKind.ENUM,
            IdeSymbolKind.EFFECT,
        )
        val TYPE_NODE_TYPES = setOf(
            NatsuElementTypes.CLASS,
            NatsuElementTypes.TRAIT,
            NatsuElementTypes.OBJECT,
            NatsuElementTypes.ENUM,
            NatsuElementTypes.EFFECT,
        )
        val COMPANION_TYPES = setOf(
            NatsuElementTypes.CLASS,
            NatsuElementTypes.TRAIT,
            NatsuElementTypes.ENUM,
            NatsuElementTypes.EFFECT,
        )
        val FALLBACK_KEYWORDS = setOf(
            "class", "trait", "object", "enum", "effect", "expose", "def", "let", "var", "case",
        )
    }
}
