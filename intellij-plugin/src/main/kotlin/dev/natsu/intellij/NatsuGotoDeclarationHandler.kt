package dev.natsu.intellij

import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import dev.natsu.ide.NatsuIdeService
import dev.natsu.source.SourceFile

class NatsuGotoDeclarationHandler : GotoDeclarationHandler {
    override fun getGotoDeclarationTargets(sourceElement: PsiElement?,
                                            offset: Int,
                                            editor: Editor?): Array<PsiElement>? {
        val file = sourceElement as? PsiFile ?: sourceElement?.containingFile ?: return null
        if (!file.name.endsWith(".nat", ignoreCase = true)) return null
        val name = NatsuIdentifiers.at(file.text, offset) ?: return null
        val loaded = try {
            NatsuLoad.load(file)
        } catch (_: Exception) {
            null
        } ?: return null
        val module = loaded.root ?: return null
        val service = NatsuIdeService()
        val path = file.virtualFile?.path
        val reference = if (path != null) service.referenceDefinition(loaded, path, offset, name) else null
        val source = path?.let { SourceFile(it, file.text) }
        val localDefinitions = source?.let { service.localDefinitions(it, offset) }.orEmpty()
        val localAtOffset = localDefinitions.firstOrNull { it.name == name && offset in it.span.start..it.span.end }
        val definitions = when {
            reference != null -> listOf(reference)
            localAtOffset != null -> listOf(localAtOffset)
            else -> service.definitions(module, name).ifEmpty {
                localDefinitions.filter { it.name == name }
            }
        }
        val targets = definitions.mapNotNull { definition ->
            val targetFile = NatsuPsiFiles.resolve(file, definition.file) ?: return@mapNotNull null
            val targetOffset = definition.span.start.coerceIn(0, targetFile.textLength)
            targetFile.findElementAt(targetOffset)
        }
        return targets.takeIf { it.isNotEmpty() }?.toTypedArray()
    }
}
