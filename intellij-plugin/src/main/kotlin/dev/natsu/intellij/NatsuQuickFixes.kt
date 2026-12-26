package dev.natsu.intellij

import com.intellij.codeInsight.intention.IntentionAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile
import dev.natsu.ide.IdeSymbolKind
import dev.natsu.ide.NatsuIdeService
import dev.natsu.source.SourceFile
import dev.natsu.syntax.KEYWORDS

internal object NatsuQuickFixes {
    private val unknownMessage = Regex("(?:Unknown name|Unknown type) '([^']+)'")

    fun forDiagnostic(file: PsiFile, diagnostic: NatsuDiagnostic): IntentionAction? {
        val typeContext = diagnostic.code == "unknown-type" ||
            (diagnostic.code == null && diagnostic.message.startsWith("Unknown type"))
        val nameContext = diagnostic.code == "unknown-name" ||
            (diagnostic.code == null && diagnostic.message.startsWith("Unknown name"))
        if (!typeContext && !nameContext) return null
        val path = file.virtualFile?.path ?: return null
        val source = SourceFile(path, file.text)
        val service = NatsuIdeService()
        val start = diagnostic.start.coerceIn(0, file.textLength)
        val end = diagnostic.end.coerceIn(start, file.textLength)
        val original = file.text.substring(start, end).takeIf { it.isNotEmpty() }
            ?: unknownMessage.find(diagnostic.message)?.groupValues?.get(1)
            ?: return null
        val local = service.localCompletions(source, start)
        val document = service.documentCompletions(source)
        val candidates = LinkedHashSet<String>()
        if (typeContext) {
            val typeKinds = setOf(
                IdeSymbolKind.TYPE,
                IdeSymbolKind.CLASS,
                IdeSymbolKind.TRAIT,
                IdeSymbolKind.ENUM,
                IdeSymbolKind.OBJECT,
                IdeSymbolKind.EFFECT,
                IdeSymbolKind.EXPOSE,
                IdeSymbolKind.EXTERNAL,
            )
            (local + document).filter { it.kind in typeKinds }.forEach { candidates += it.name }
        } else {
            (local + document).forEach { candidates += it.name }
            candidates += KEYWORDS
        }
        val replacement = candidates
            .filter { it.isNotEmpty() && it != original }
            .map { completion -> completion to completion.distance(original) }
            .filter { it.second <= maxOf(1, original.length / 3) }
            .minByOrNull { it.second }
            ?.first
            ?: return null
        if (end <= start) return null
        return NatsuReplaceNameFix(file, TextRange(start, end), original, replacement)
    }

    private fun String.distance(other: String): Int {
        val previous = IntArray(other.length + 1) { it }
        val current = IntArray(other.length + 1)
        for (i in 1..length) {
            current[0] = i
            for (j in 1..other.length) {
                val cost = if (this[i - 1] == other[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost,
                )
            }
            current.copyInto(previous)
        }
        return previous[other.length]
    }
}

private class NatsuReplaceNameFix(private val file: PsiFile,
                                  private val range: TextRange,
                                  private val original: String,
                                  private val replacement: String) : IntentionAction {
    override fun getText(): String = "Replace '$original' with '$replacement'"

    override fun getFamilyName(): String = "Natsu"

    override fun isAvailable(project: Project, editor: Editor?, file: PsiFile): Boolean =
        file == this.file && range.endOffset <= file.textLength

    override fun invoke(project: Project, editor: Editor?, file: PsiFile) {
        val document = editor?.document
            ?: file.virtualFile?.let { FileDocumentManager.getInstance().getDocument(it) }
            ?: return
        document.replaceString(range.startOffset, range.endOffset, replacement)
    }

    override fun startInWriteAction(): Boolean = true
}
