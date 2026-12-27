package dev.natsu.intellij

import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProvider
import com.intellij.codeInsight.navigation.NavigationGutterIconBuilder
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.psi.PsiElement
import dev.natsu.ide.IdeSymbolKind

class NatsuDeclarationLineMarkerProvider : LineMarkerProvider {
    override fun getLineMarkerInfo(element: PsiElement): LineMarkerInfo<*>? {
        val anchorNode = element.node
        if (anchorNode.firstChildNode != null) return null
        val declarationNode = anchorNode.treeParent ?: return null
        if (declarationNode.firstChildNode !== anchorNode) return null
        val declaration = declarationNode.psi
        val kind = NatsuDeclarationSupport.kindOf(declarationNode.elementType) ?: return null
        if (kind !in DECLARATION_KINDS) return null
        if (!NatsuDeclarationSupport.isMemberOrTopLevel(declaration)) return null
        val name = NatsuDeclarationSupport.declarationName(declaration, kind)
        val text = listOfNotNull("Natsu", NatsuDeclarationSupport.label(kind), name).joinToString(" ")
        return NavigationGutterIconBuilder.create(NatsuIcons.forGutterKind(kind))
            .setTargets(listOf(declaration))
            .setTooltipText(text)
            .setAlignment(GutterIconRenderer.Alignment.RIGHT)
            .createLineMarkerInfo(element)
    }

    private companion object {
        val DECLARATION_KINDS = setOf(
            IdeSymbolKind.FUNCTION,
            IdeSymbolKind.VALUE,
            IdeSymbolKind.CLASS,
            IdeSymbolKind.TRAIT,
            IdeSymbolKind.OBJECT,
            IdeSymbolKind.ENUM,
            IdeSymbolKind.ENUM_CASE,
            IdeSymbolKind.EFFECT,
            IdeSymbolKind.OPERATION,
            IdeSymbolKind.EXPOSE,
        )
    }
}
