package dev.natsu.intellij

import com.intellij.extapi.psi.PsiFileBase
import com.intellij.openapi.fileTypes.FileType
import com.intellij.psi.FileViewProvider

class NatsuPsiFile(viewProvider: FileViewProvider) : PsiFileBase(viewProvider, NatsuLanguage) {
    override fun getFileType(): FileType = NatsuFileType
}
