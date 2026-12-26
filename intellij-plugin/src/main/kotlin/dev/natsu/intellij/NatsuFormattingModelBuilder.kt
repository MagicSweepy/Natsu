package dev.natsu.intellij

import com.intellij.formatting.Alignment
import com.intellij.formatting.Block
import com.intellij.formatting.ChildAttributes
import com.intellij.formatting.FormattingContext
import com.intellij.formatting.FormattingModel
import com.intellij.formatting.FormattingModelBuilder
import com.intellij.formatting.FormattingModelEx
import com.intellij.formatting.Indent
import com.intellij.formatting.Spacing
import com.intellij.formatting.Wrap
import com.intellij.lang.ASTNode
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile
import com.intellij.psi.formatter.FormattingDocumentModelImpl
import dev.natsu.ide.NatsuFormatter

class NatsuFormattingModelBuilder : FormattingModelBuilder {
    override fun createModel(context: FormattingContext): FormattingModel =
        NatsuFormattingModel(context.containingFile)
}

private class NatsuFormattingModel(private val file: PsiFile) : FormattingModelEx {
    private val documentModel = FormattingDocumentModelImpl.createOn(file)
    private val rootBlock = FullFileBlock(file)

    override fun getRootBlock(): Block = rootBlock

    override fun getDocumentModel() = documentModel

    override fun replaceWhiteSpace(range: TextRange, text: String): TextRange = range

    override fun replaceWhiteSpace(range: TextRange, node: ASTNode?, text: String): TextRange = range

    override fun shiftIndentInsideRange(node: ASTNode, range: TextRange, delta: Int): TextRange = range

    override fun commitChanges() {
        val document = documentModel.document
        val formatted = NatsuFormatter.format(document.text)
        if (formatted != document.text) document.setText(formatted)
    }
}

private class FullFileBlock(private val file: PsiFile) : Block {
    private val range = TextRange(0, file.textLength)

    override fun getTextRange(): TextRange = range

    override fun getSubBlocks(): List<Block> = emptyList()

    override fun getWrap(): Wrap? = null

    override fun getIndent(): Indent? = Indent.getNoneIndent()

    override fun getAlignment(): Alignment? = null

    override fun getSpacing(child1: Block?, child2: Block): Spacing? = null

    override fun getChildAttributes(newChildIndex: Int): ChildAttributes =
        ChildAttributes.DELEGATE_TO_PREV_CHILD

    override fun isIncomplete(): Boolean = false

    override fun isLeaf(): Boolean = true
}
