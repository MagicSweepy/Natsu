package dev.natsu.intellij

import com.intellij.ide.FileIconProvider
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import dev.natsu.ide.IdeSymbol
import dev.natsu.ide.IdeSymbolKind
import dev.natsu.ide.NatsuIdeService
import dev.natsu.source.SourceFile
import java.util.concurrent.ConcurrentHashMap
import javax.swing.Icon

class NatsuFileIconProvider : FileIconProvider {
    override fun getIcon(file: VirtualFile, flags: Int, project: Project?): Icon? {
        if (!file.isValid || !file.name.endsWith(".nat", ignoreCase = true)) return null
        val stamp = file.modificationStamp
        val cached = cache[file.path]
        if (cached != null && cached.stamp == stamp) return cached.icon
        val icon = primaryIcon(file)
        cache[file.path] = CachedIcon(stamp, icon)
        return icon
    }

    private fun primaryIcon(file: VirtualFile): Icon? {
        val text = try {
            VfsUtilCore.loadText(file).removePrefix("\uFEFF")
        } catch (_: Exception) {
            return null
        }
        val symbols = try {
            NatsuIdeService().documentSymbols(SourceFile(file.name, text))
        } catch (_: Exception) {
            return null
        }
        return iconFor(symbols)
    }

    private fun iconFor(symbols: List<IdeSymbol>): Icon? {
        val types = symbols.filter { it.kind in TYPE_KINDS }
        val exposes = symbols.filter { it.kind == IdeSymbolKind.EXPOSE }
        return when {
            types.size >= 2 -> null
            types.size == 1 && exposes.isNotEmpty() -> NatsuIcons.forFileWithExpose(types[0].kind)
            types.size == 1 -> NatsuIcons.forKind(types[0].kind)
            exposes.isNotEmpty() -> NatsuIcons.forKind(IdeSymbolKind.EXPOSE)
            else -> symbols.firstOrNull { it.kind == IdeSymbolKind.FUNCTION || it.kind == IdeSymbolKind.VALUE }
                ?.let { NatsuIcons.forKind(it.kind) }
        }
    }

    private data class CachedIcon(val stamp: Long, val icon: Icon?)

    companion object {
        private val TYPE_KINDS = setOf(
            IdeSymbolKind.CLASS,
            IdeSymbolKind.TRAIT,
            IdeSymbolKind.OBJECT,
            IdeSymbolKind.ENUM,
            IdeSymbolKind.EFFECT,
        )

        private val cache = ConcurrentHashMap<String, CachedIcon>()
    }
}
