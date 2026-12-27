package dev.natsu.intellij

import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.lookup.LookupElementBuilder
import dev.natsu.ide.IdeCompletion
import dev.natsu.ide.NatsuIdeService
import dev.natsu.source.SourceFile
import dev.natsu.syntax.KEYWORDS

class NatsuCompletionContributor : CompletionContributor() {
    override fun fillCompletionVariants(parameters: CompletionParameters, result: CompletionResultSet) {
        val file = parameters.originalFile
        if (!file.name.endsWith(".nat", ignoreCase = true)) return
        val path = file.virtualFile?.path ?: return
        val source = SourceFile(path, file.text)
        val service = NatsuIdeService()
        val completions = LinkedHashMap<String, IdeCompletion>()
        fun add(items: List<IdeCompletion>) {
            items.forEach { completions.putIfAbsent(it.name, it) }
        }
        add(service.localCompletions(source, parameters.offset))
        val moduleCompletions = try {
            val loaded = NatsuLoad.load(file)
            val module = loaded.root
            if (module != null) service.visibleSymbols(module) else service.documentCompletions(source)
        } catch (_: Exception) {
            try {
                service.documentCompletions(source)
            } catch (_: Exception) {
                emptyList()
            }
        }
        add(moduleCompletions)
        completions.values.forEach { symbol ->
            result.addElement(
                LookupElementBuilder.create(symbol.name)
                    .withTypeText(symbol.kind.name.lowercase())
                    .withIcon(NatsuIcons.forKind(symbol.kind)),
            )
        }
        KEYWORDS.forEach { keyword ->
            result.addElement(LookupElementBuilder.create(keyword).withTypeText("keyword"))
        }
    }
}
