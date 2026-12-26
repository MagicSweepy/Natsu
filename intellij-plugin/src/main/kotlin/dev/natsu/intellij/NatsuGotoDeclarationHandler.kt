package dev.natsu.intellij

import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import dev.natsu.ide.NatsuIdeService

class NatsuGotoDeclarationHandler : GotoDeclarationHandler {
    override fun getGotoDeclarationTargets(sourceElement: PsiElement?,
                                            offset: Int,
                                            editor: Editor?): Array<PsiElement>? {
        val file = sourceElement as? PsiFile ?: sourceElement?.containingFile ?: return null
        if (!file.name.endsWith(".nat", ignoreCase = true)) return null
        val name = NatsuIdentifiers.at(file.text, offset) ?: return null
        val module = try {
            NatsuLoad.load(file).root
        } catch (_: Exception) {
            null
        } ?: return null
        val targets = NatsuIdeService().definitions(module, name).mapNotNull { definition ->
            val targetFile = NatsuPsiFiles.resolve(file, definition.file) ?: return@mapNotNull null
            val targetOffset = definition.span.start.coerceIn(0, targetFile.textLength)
            targetFile.findElementAt(targetOffset)
        }
        return targets.takeIf { it.isNotEmpty() }?.toTypedArray()
    }
}
