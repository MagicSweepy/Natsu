package dev.natsu.intellij

import com.intellij.codeInsight.intention.IntentionAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile

internal object NatsuQuickFixes {
    fun forDiagnostic(file: PsiFile, diagnostic: NatsuDiagnostic): List<IntentionAction> {
        val length = file.textLength
        return diagnostic.fixes.mapNotNull { fix ->
            val edits = fix.edits.mapNotNull { edit ->
                if (edit.start < 0 || edit.end < edit.start || edit.end > length) return@mapNotNull null
                TextRange(edit.start, edit.end) to edit.replacement
            }
            if (edits.size != fix.edits.size || edits.isEmpty()) null else NatsuEditFix(file, fix.title, edits)
        }.distinctBy { it.text to it.familyName }
    }
}

private class NatsuEditFix(private val file: PsiFile,
                           private val title: String,
                           private val edits: List<Pair<TextRange, String>>) : IntentionAction {
    override fun getText(): String = title

    override fun getFamilyName(): String = "Natsu"

    override fun isAvailable(project: Project, editor: Editor?, file: PsiFile): Boolean =
        file == this.file && edits.all { (range, _) -> range.endOffset <= file.textLength }

    override fun invoke(project: Project, editor: Editor?, file: PsiFile) {
        val document = editor?.document
            ?: file.virtualFile?.let { FileDocumentManager.getInstance().getDocument(it) }
            ?: return
        edits.sortedWith(
            compareByDescending<Pair<TextRange, String>> { it.first.startOffset }
                .thenByDescending { it.first.endOffset },
        ).forEach { (range, replacement) ->
            if (range.startOffset < 0 || range.endOffset > document.textLength ||
                range.startOffset > range.endOffset
            ) {
                return
            }
            document.replaceString(range.startOffset, range.endOffset, replacement)
        }
    }

    override fun startInWriteAction(): Boolean = true
}
