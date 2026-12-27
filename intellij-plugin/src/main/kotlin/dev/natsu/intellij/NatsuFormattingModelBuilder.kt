package dev.natsu.intellij

import com.intellij.application.options.CodeStyle
import com.intellij.formatting.Alignment
import com.intellij.formatting.Block
import com.intellij.formatting.ChildAttributes
import com.intellij.formatting.FormattingContext
import com.intellij.formatting.FormattingModel
import com.intellij.formatting.FormattingModelBuilder
import com.intellij.formatting.FormattingModelProvider
import com.intellij.formatting.Indent
import com.intellij.formatting.Spacing
import com.intellij.formatting.Wrap
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile
import dev.natsu.ide.NatsuFormatter

class NatsuFormattingModelBuilder : FormattingModelBuilder {
    override fun createModel(context: FormattingContext): FormattingModel {
        val file = context.containingFile
        return FormattingModelProvider.createFormattingModelForPsiFile(
            file,
            NatsuFileBlock(file),
            CodeStyle.getSettings(file),
        )
    }
}

private data class FormatToken(val type: com.intellij.psi.tree.IElementType,
                               val text: String,
                               val start: Int,
                               val end: Int)

private class NatsuFileBlock(private val file: PsiFile) : Block {
    private val range = TextRange(0, file.textLength)
    private val tokens: List<NatsuTokenBlock>

    init {
        val source = scanTokens(file.text)
        tokens = source.mapIndexed { index, token ->
            val spacing = if (index + 1 < source.size) {
                spacingBetween(token, source[index + 1])
            } else {
                null
            }
            NatsuTokenBlock(TextRange(token.start, token.end), spacing)
        }
    }

    private fun spacingBetween(left: FormatToken, right: FormatToken): Spacing {
        val gap = file.text.substring(left.end, right.start)
        if (lineFeeds(gap) > 0) return Spacing.getReadOnlySpacing()
        val comment = left.type == NatsuTokenTypes.LINE_COMMENT ||
            left.type == NatsuTokenTypes.BLOCK_COMMENT ||
            right.type == NatsuTokenTypes.LINE_COMMENT ||
            right.type == NatsuTokenTypes.BLOCK_COMMENT
        val spaces = if (comment) gap.length else if (NatsuFormatter.needsSpace(left.text, right.text)) 1 else 0
        return Spacing.createSpacing(spaces, spaces, 0, true, 0)
    }

    private fun lineFeeds(text: String): Int {
        var count = 0
        var index = 0
        while (index < text.length) {
            when (text[index]) {
                '\r' -> {
                    if (index + 1 < text.length && text[index + 1] == '\n') index++
                    count++
                }
                '\n' -> count++
            }
            index++
        }
        return count
    }

    override fun getTextRange(): TextRange = range

    override fun getSubBlocks(): List<Block> = tokens

    override fun getWrap(): Wrap? = null

    override fun getIndent(): Indent? = Indent.getNoneIndent()

    override fun getAlignment(): Alignment? = null

    override fun getSpacing(child1: Block?, child2: Block): Spacing? =
        (child1 as? NatsuTokenBlock)?.spacingAfter

    override fun getChildAttributes(newChildIndex: Int): ChildAttributes =
        ChildAttributes(Indent.getNoneIndent(), null)

    override fun isIncomplete(): Boolean = false

    override fun isLeaf(): Boolean = false

    private fun scanTokens(text: String): List<FormatToken> {
        val lexer = NatsuHighlightLexer()
        lexer.start(text)
        val result = arrayListOf<FormatToken>()
        while (lexer.tokenType != null) {
            val type = lexer.tokenType!!
            val start = lexer.tokenStart
            val end = lexer.tokenEnd
            if (type != NatsuTokenTypes.WHITESPACE && end > start) {
                result.add(FormatToken(type, text.substring(start, end), start, end))
            }
            lexer.advance()
        }
        return result
    }
}

private class NatsuTokenBlock(private val range: TextRange,
                              val spacingAfter: Spacing?) : Block {
    override fun getTextRange(): TextRange = range

    override fun getSubBlocks(): List<Block> = emptyList()

    override fun getWrap(): Wrap? = null

    override fun getIndent(): Indent? = Indent.getNoneIndent()

    override fun getAlignment(): Alignment? = null

    override fun getSpacing(child1: Block?, child2: Block): Spacing? = null

    override fun getChildAttributes(newChildIndex: Int): ChildAttributes =
        ChildAttributes(Indent.getNoneIndent(), null)

    override fun isIncomplete(): Boolean = false

    override fun isLeaf(): Boolean = true
}
