package dev.natsu.intellij

import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiReference
import com.intellij.psi.PsiReferenceBase
import com.intellij.psi.search.SearchScope
import com.intellij.refactoring.listeners.RefactoringElementListener
import com.intellij.refactoring.rename.RenamePsiElementProcessor
import com.intellij.usageView.UsageInfo
import com.intellij.util.containers.MultiMap
import dev.natsu.ide.NatsuIdeService
import dev.natsu.source.SourceFile

class NatsuRenamePsiElementProcessor : RenamePsiElementProcessor() {
    override fun canProcessElement(element: PsiElement): Boolean =
        element.containingFile?.name?.endsWith(".nat", ignoreCase = true) == true

    @Suppress("DEPRECATION")
    override fun substituteElementToRename(element: PsiElement, editor: Editor?): PsiElement =
        NatsuTargetResolver.resolve(element)?.declarationLeaf ?: element

    override fun findExistingNameConflicts(element: PsiElement,
                                           newName: String,
                                           conflicts: MultiMap<PsiElement, String>) {
        val target = NatsuTargetResolver.resolve(element) ?: return
        if (target.definition.file.startsWith("stdlib/")) return
        val service = NatsuIdeService()
        val root = target.loaded.root ?: return
        val targetFile = target.definition.file
        val owner = target.definition.owner
        if (newName != target.definition.name) {
            if (owner != null) {
                val universe = target.loaded.root?.checked?.universe
                if (universe?.memberSymbol(owner, newName) != null) {
                    conflicts.putValue(element, "Name '$newName' already exists in this type or a supertype")
                }
            } else if (service.definitions(root, newName).any { it.owner == null && it.file == targetFile }) {
                conflicts.putValue(element, "Name '$newName' already exists in this scope")
            }
        }
        val source = SourceFile(targetFile, target.file.text)
        val targetIsLocal = service.localDefinitions(source, target.definition.span.end)
            .any { it.name == target.definition.name && it.span == target.definition.span }
        if (targetIsLocal && service.localDefinitions(source, element.textRange.startOffset)
                .any { it.name == newName }
        ) {
            conflicts.putValue(element, "Name '$newName' already exists in this scope")
        }
    }

    override fun findReferences(element: PsiElement,
                                searchScope: SearchScope,
                                searchInCommentsAndStrings: Boolean): Collection<PsiReference> {
        val target = NatsuTargetResolver.resolve(element) ?: return emptyList()
        if (target.definition.file.startsWith("stdlib/")) return emptyList()
        return NatsuProject.usages(NatsuIdeService(), target).mapNotNull { usage ->
            val usageFile = NatsuPsiFiles.resolve(target.file, usage.file) ?: return@mapNotNull null
            val usageLeaf = usageFile.findElementAt(
                usage.span.start.coerceIn(0, usageFile.textLength),
            ) ?: return@mapNotNull null
            NatsuRenameReference(usageLeaf, target.declarationLeaf)
        }
    }

    override fun renameElement(element: PsiElement,
                               newName: String,
                               usages: Array<out UsageInfo>,
                               listener: RefactoringElementListener?) {
        val target = NatsuTargetResolver.resolve(element) ?: return
        if (target.definition.file.startsWith("stdlib/")) return
        val edits = HashMap<PsiFile, MutableList<Pair<TextRange, String>>>()
        fun addEdit(file: PsiFile, startOffset: Int, fallback: PsiElement) {
            val range = NatsuIdentifiers.rangeAt(file.text, startOffset)
            val textRange = if (range != null) TextRange(range.first, range.second) else fallback.textRange
            edits.getOrPut(file) { arrayListOf() }.add(textRange to newName)
        }
        addEdit(target.file, target.declarationLeaf.textRange.startOffset, target.declarationLeaf)
        val service = NatsuIdeService()
        for (usage in NatsuProject.usages(service, target)) {
            val usageFile = NatsuPsiFiles.resolve(target.file, usage.file) ?: continue
            val usageStart = usage.span.start.coerceIn(0, usageFile.textLength)
            val usageLeaf = usageFile.findElementAt(usageStart) ?: continue
            addEdit(usageFile, usageStart, usageLeaf)
        }
        val documentManager = FileDocumentManager.getInstance()
        val psiDocumentManager = PsiDocumentManager.getInstance(element.project)
        edits.forEach { (file, fileEdits) ->
            val document = file.virtualFile?.let(documentManager::getDocument) ?: return@forEach
            fileEdits.sortedByDescending { it.first.startOffset }.forEach { (range, replacement) ->
                document.replaceString(range.startOffset, range.endOffset, replacement)
            }
            psiDocumentManager.commitDocument(document)
        }
    }
}

private class NatsuRenameReference(private val leaf: PsiElement,
                                   private val target: PsiElement) : PsiReferenceBase<PsiElement>(
    leaf, TextRange(0, leaf.textLength), false
) {
    override fun resolve(): PsiElement = target
}
