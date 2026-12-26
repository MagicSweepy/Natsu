package dev.natsu.intellij

import com.intellij.lang.ASTNode
import com.intellij.lang.folding.FoldingBuilderEx
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.ide.IdeSymbol
import dev.natsu.ide.NatsuIdeService
import dev.natsu.source.SourceFile
import dev.natsu.syntax.Lexer as CompilerLexer
import dev.natsu.syntax.Span
import dev.natsu.syntax.Token
import dev.natsu.syntax.TokenKind

class NatsuFoldingBuilder : FoldingBuilderEx() {
    override fun buildFoldRegions(root: PsiElement, document: Document, quick: Boolean): Array<FoldingDescriptor> {
        val file = root as? PsiFile ?: return emptyArray()
        if (!file.name.endsWith(".nat", ignoreCase = true)) return emptyArray()
        val text = file.text
        val source = SourceFile(file.name, text)
        val symbols = NatsuIdeService().documentSymbols(source)
        val tokens = CompilerLexer(source, DiagnosticPool()).lex()
        val ranges = LinkedHashSet<TextRange>()
        symbols.forEach { collectRanges(it, tokens, text, ranges) }
        return ranges.map { FoldingDescriptor(file.node, it, null, "{...}") }.toTypedArray()
    }

    override fun getPlaceholderText(node: ASTNode): String? = "{...}"

    override fun isCollapsedByDefault(node: ASTNode): Boolean = false

    private fun collectRanges(symbol: IdeSymbol,
                              tokens: List<Token>,
                              text: String,
                              ranges: MutableSet<TextRange>) {
        bodyRange(symbol.span, tokens)?.let { range ->
            if (text.substring(range.startOffset, range.endOffset).contains('\n')) ranges.add(range)
        }
        symbol.children.forEach { collectRanges(it, tokens, text, ranges) }
    }

    private fun bodyRange(span: Span, tokens: List<Token>): TextRange? {
        var depth = 0
        var open: Int? = null
        for (token in tokens) {
            if (token.span.end <= span.start) continue
            if (token.span.start >= span.end) break
            when (token.kind) {
                TokenKind.LBRACE -> {
                    if (depth == 0) open = token.span.start
                    depth++
                }
                TokenKind.RBRACE -> {
                    if (depth == 0) continue
                    depth--
                    if (depth == 0) return open?.let { TextRange(it, token.span.end) }
                }
                else -> Unit
            }
        }
        return null
    }
}
