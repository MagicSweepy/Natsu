package dev.natsu.intellij

import com.intellij.icons.AllIcons
import com.intellij.ide.structureView.StructureViewBuilder
import com.intellij.ide.structureView.StructureViewModel
import com.intellij.ide.structureView.StructureViewModelBase
import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.lang.PsiStructureViewFactory
import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.psi.PsiFile
import dev.natsu.ide.IdeSymbol
import dev.natsu.ide.IdeSymbolKind
import dev.natsu.ide.NatsuIdeService
import dev.natsu.source.SourceFile
import javax.swing.Icon

class NatsuStructureViewFactory : PsiStructureViewFactory {
    override fun getStructureViewBuilder(psiFile: PsiFile): StructureViewBuilder? {
        if (!psiFile.name.endsWith(".nat", ignoreCase = true)) return null
        return NatsuStructureViewBuilder(psiFile)
    }
}

private class NatsuStructureViewBuilder(private val file: PsiFile) : TreeBasedStructureViewBuilder() {
    override fun createStructureViewModel(editor: Editor?): StructureViewModel {
        val symbols = NatsuIdeService().documentSymbols(SourceFile(file.name, file.text))
        return StructureViewModelBase(file, editor, NatsuRootStructureElement(file, symbols))
    }
}

private class NatsuRootStructureElement(private val file: PsiFile,
                                        private val symbols: List<IdeSymbol>) : StructureViewTreeElement {
    override fun getValue(): Any = file

    override fun getPresentation(): ItemPresentation = object : ItemPresentation {
        override fun getPresentableText(): String = file.name
        override fun getLocationString(): String? = null
        override fun getIcon(unused: Boolean): Icon = AllIcons.FileTypes.Text
    }

    override fun getChildren(): Array<TreeElement> =
        symbols.map { NatsuSymbolStructureElement(file, it) }.toTypedArray()

    override fun navigate(requestFocus: Boolean) = Unit

    override fun canNavigate(): Boolean = false

    override fun canNavigateToSource(): Boolean = false
}

private class NatsuSymbolStructureElement(private val file: PsiFile,
                                         private val symbol: IdeSymbol) : StructureViewTreeElement {
    override fun getValue(): Any = symbol

    override fun getPresentation(): ItemPresentation = object : ItemPresentation {
        override fun getPresentableText(): String = symbol.name
        override fun getLocationString(): String? = symbol.kind.name.lowercase()
        override fun getIcon(unused: Boolean): Icon = when (symbol.kind) {
            IdeSymbolKind.FUNCTION,
            IdeSymbolKind.OPERATION -> AllIcons.Nodes.Method
            IdeSymbolKind.ENUM_CASE -> AllIcons.Nodes.Field
            else -> AllIcons.Nodes.Class
        }
    }

    override fun getChildren(): Array<TreeElement> =
        symbol.children.map { NatsuSymbolStructureElement(file, it) }.toTypedArray()

    override fun navigate(requestFocus: Boolean) {
        val editor = FileEditorManager.getInstance(file.project).selectedTextEditor ?: return
        editor.caretModel.moveToOffset(symbol.span.start.coerceAtMost(file.textLength))
        if (requestFocus) editor.contentComponent.requestFocus()
    }

    override fun canNavigate(): Boolean = true

    override fun canNavigateToSource(): Boolean = true
}
