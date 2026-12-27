package dev.natsu.intellij

import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.lookup.LookupElementBuilder
import dev.natsu.ide.IdeCompletion
import dev.natsu.ide.IdeSymbolKind
import dev.natsu.ide.NatsuIdeService
import dev.natsu.source.SourceFile
import dev.natsu.syntax.KEYWORDS

class NatsuCompletionContributor : CompletionContributor() {
    private companion object {
        const val MEMBER_PROBE = "__natsu_member_probe__"
        const val TYPE_PROBE = "Int"
        val TYPE_KINDS = setOf(
            IdeSymbolKind.TYPE,
            IdeSymbolKind.CLASS,
            IdeSymbolKind.TRAIT,
            IdeSymbolKind.ENUM,
            IdeSymbolKind.EFFECT,
            IdeSymbolKind.EXTERNAL,
        )
    }

    private data class Probe(val text: String, val offset: Int)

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
        fun render(items: Collection<IdeCompletion>) {
            items.forEach { symbol ->
                result.addElement(
                    LookupElementBuilder.create(symbol.name)
                        .withTypeText(symbol.kind.name.lowercase())
                        .withIcon(NatsuIcons.forKind(symbol.kind)),
                )
            }
        }

        val probe = memberProbe(file.text, parameters.offset)
        if (probe != null) {
            val members = try {
                val loaded = NatsuLoad.loadForCompletion(path, probe.text)
                val root = loaded.root
                if (root != null) service.memberCompletions(root, probe.offset) else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            if (members.isNotEmpty()) {
                render(members)
                return
            }
        }

        val typeContext = try {
            service.isTypeContext(source, parameters.offset)
        } catch (_: Exception) {
            false
        }
        if (typeContext) {
            val probe = replaceIdentifier(file.text, parameters.offset, TYPE_PROBE)
            val probeSource = SourceFile(path, probe.text)
            add(service.localCompletions(probeSource, probe.offset).filter { it.kind in TYPE_KINDS })
            val typeCompletions = try {
                val loaded = NatsuLoad.loadForCompletion(path, probe.text)
                val module = loaded.root
                if (module != null) service.visibleTypeSymbols(module) else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            if (typeCompletions.isEmpty()) {
                add(service.documentCompletions(source).filter { it.kind in TYPE_KINDS })
            } else {
                add(typeCompletions)
            }
            render(completions.values)
            return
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
        render(completions.values)
        KEYWORDS.forEach { keyword ->
            result.addElement(LookupElementBuilder.create(keyword).withTypeText("keyword"))
        }
    }

    private fun memberProbe(text: String, offset: Int): Probe? {
        val (start, end) = identifierRange(text, offset)
        var dot = start - 1
        while (dot >= 0 && text[dot].isWhitespace()) dot--
        if (dot < 0 || text[dot] != '.') return null
        val probeOffset = dot + 1
        val synthetic = text.substring(0, probeOffset) + MEMBER_PROBE + text.substring(end)
        return Probe(synthetic, probeOffset)
    }

    private fun replaceIdentifier(text: String, offset: Int, replacement: String): Probe {
        val (start, end) = identifierRange(text, offset)
        return Probe(text.substring(0, start) + replacement + text.substring(end), start)
    }

    private fun identifierRange(text: String, offset: Int): Pair<Int, Int> {
        val position = offset.coerceIn(0, text.length)
        var start = position
        while (start > 0 && isIdentifierPart(text[start - 1])) start--
        var end = position
        while (end < text.length && isIdentifierPart(text[end])) end++
        return start to end
    }

    private fun isIdentifierPart(char: Char?): Boolean =
        char != null && (char.isLetterOrDigit() || char == '_')
}
