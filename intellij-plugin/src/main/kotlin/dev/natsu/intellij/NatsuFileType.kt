package dev.natsu.intellij

import com.intellij.icons.AllIcons
import com.intellij.openapi.fileTypes.LanguageFileType
import javax.swing.Icon

object NatsuFileType : LanguageFileType(NatsuLanguage) {
    override fun getName(): String = "Natsu"

    override fun getDescription(): String = "Natsu source file"

    override fun getDefaultExtension(): String = "nat"

    override fun getIcon(): Icon = AllIcons.FileTypes.Text
}
