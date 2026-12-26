package dev.natsu.intellij

import com.intellij.find.findUsages.FindUsagesHandler
import com.intellij.find.findUsages.FindUsagesHandlerFactory
import com.intellij.find.findUsages.FindUsagesOptions
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.usageView.UsageInfo
import com.intellij.util.Processor
import dev.natsu.ide.NatsuIdeService

class NatsuFindUsagesHandlerFactory : FindUsagesHandlerFactory() {
    override fun canFindUsages(element: PsiElement): Boolean =
        element.containingFile?.name?.endsWith(".nat", ignoreCase = true) == true

    override fun createFindUsagesHandler(element: PsiElement,
                                         forHighlightUsages: Boolean): FindUsagesHandler =
        NatsuFindUsagesHandler(element)
}

private class NatsuFindUsagesHandler(element: PsiElement) : FindUsagesHandler(element) {
    override fun processElementUsages(element: PsiElement,
                                      processor: Processor<in UsageInfo>,
                                      options: FindUsagesOptions): Boolean {
        val target = NatsuTargetResolver.resolve(element) ?: return true
        val service = NatsuIdeService()
        for (usage in NatsuProject.usages(service, target)) {
            val usageFile = NatsuPsiFiles.resolve(target.file, usage.file) ?: continue
            val usageElement = usageFile.findElementAt(
                usage.span.start.coerceIn(0, usageFile.textLength),
            ) ?: continue
            val usageInfo = UsageInfo(usageElement, TextRange(0, usageElement.textLength), false)
            if (!processor.process(usageInfo)) return false
        }
        return true
    }
}
