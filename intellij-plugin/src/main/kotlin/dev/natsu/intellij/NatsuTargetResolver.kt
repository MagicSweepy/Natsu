package dev.natsu.intellij

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import dev.natsu.compiler.Frontend
import dev.natsu.ide.IdeDefinition
import dev.natsu.ide.NatsuIdeService
import dev.natsu.source.SourceFile

internal object NatsuTargetResolver {
    data class Target(val file: PsiFile,
                      val loaded: Frontend.LoadResult,
                      val definition: IdeDefinition,
                      val declarationLeaf: PsiElement)

    fun resolve(element: PsiElement): Target? {
        val file = element.containingFile ?: return null
        if (!file.name.endsWith(".nat", ignoreCase = true)) return null
        val offset = element.textRange.startOffset
        val name = NatsuIdentifiers.at(file.text, offset) ?: return null
        val path = file.virtualFile?.path ?: return null
        val source = SourceFile(path, file.text)
        val loaded = try {
            NatsuLoad.load(file)
        } catch (_: Exception) {
            null
        } ?: return null
        val root = loaded.root ?: return null
        val service = NatsuIdeService()
        val localDefinitions = service.localDefinitions(source, offset)
        val definitions = service.definitions(root, name)
        val definition = service.referenceDefinition(loaded, path, offset, name)
            ?: localDefinitions.firstOrNull { it.name == name && offset in it.span.start..it.span.end }
            ?: definitions.firstOrNull { it.file == path && offset >= it.span.start && offset <= it.span.end }
            ?: definitions.firstOrNull()
            ?: localDefinitions.firstOrNull { it.name == name }
            ?: return null
        val targetFile = NatsuPsiFiles.resolve(file, definition.file) ?: return null
        val declarationLeaf = findDeclarationLeaf(targetFile, definition, name) ?: return null
        return Target(targetFile, loaded, definition, declarationLeaf)
    }

    private fun findDeclarationLeaf(file: PsiFile, definition: IdeDefinition, name: String): PsiElement? {
        val start = definition.span.start.coerceIn(0, file.textLength)
        val end = definition.span.end.coerceIn(start, file.textLength)
        NatsuIdentifiers.findOccurrence(file.text, start, end, name)?.let { occurrence ->
            file.findElementAt(occurrence.start.coerceIn(0, file.textLength))?.let { return it }
        }
        var offset = start
        while (offset < end) {
            val element = file.findElementAt(offset) ?: break
            if (element.text == name) return element
            val next = element.textRange.endOffset
            if (next <= offset) break
            offset = next
        }
        return null
    }
}
