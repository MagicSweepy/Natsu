package dev.natsu.intellij

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile

class NatsuAnnotator : Annotator {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        val file = element as? PsiFile ?: return
        if (!file.name.endsWith(".nat", ignoreCase = true)) return
        val length = file.textLength
        NatsuCheck.diagnostics(file).forEach { diagnostic ->
            val start = diagnostic.start.coerceIn(0, length)
            val end = diagnostic.end.coerceIn(start, length)
            val range = when {
                end > start -> TextRange(start, end)
                length > 0    -> {
                    val offset = start.coerceAtMost(length - 1)
                    TextRange(offset, offset + 1)
                }
                else         -> TextRange(0, 0)
            }
            val severity = if (diagnostic.severity.equals("warning", ignoreCase = true)) {
                HighlightSeverity.WARNING
            } else {
                HighlightSeverity.ERROR
            }
            val builder = holder.newAnnotation(severity, diagnostic.message).range(range)
            NatsuQuickFixes.forDiagnostic(file, diagnostic).forEach { builder.withFix(it) }
            builder.create()
        }
    }
}
