package dev.natsu.intellij

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.codeStyle.CodeStyleSettings
import com.intellij.psi.impl.source.codeStyle.PostFormatProcessor
import dev.natsu.ide.NatsuFormatter

class NatsuPostFormatProcessor : PostFormatProcessor {
    override fun processElement(source: PsiElement, settings: CodeStyleSettings): PsiElement {
        val file = source.containingFile ?: return source
        if (!indent(file)) return source
        PsiDocumentManager.getInstance(file.project).commitDocument(file.viewProvider.document ?: return file)
        return file
    }

    override fun processText(source: PsiFile, range: TextRange, settings: CodeStyleSettings): TextRange {
        indent(source)
        return range
    }

    override fun isWhitespaceOnly(): Boolean = true

    private fun indent(file: PsiFile): Boolean {
        if (file.language != NatsuLanguage) return false
        val document = file.viewProvider.document ?: return false
        val before = document.text
        val after = NatsuFormatter.indent(before)
        if (after == before) return false
        document.setText(after)
        return true
    }
}
