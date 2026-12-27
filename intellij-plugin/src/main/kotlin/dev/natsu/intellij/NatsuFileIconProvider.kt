package dev.natsu.intellij

import com.intellij.ide.FileIconProvider
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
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
        val baseName = file.nameWithoutExtension
        val kind = try {
            NatsuIdeService().documentSymbols(SourceFile(file.name, text))
                .firstOrNull { it.kind in PRIMARY_KINDS && it.name.equals(baseName, ignoreCase = true) }
                ?.kind
        } catch (_: Exception) {
            null
        }
        return kind?.let(NatsuIcons::forKind)
    }

    private data class CachedIcon(val stamp: Long, val icon: Icon?)

    companion object {
        private val PRIMARY_KINDS = setOf(
            IdeSymbolKind.CLASS,
            IdeSymbolKind.TRAIT,
            IdeSymbolKind.OBJECT,
            IdeSymbolKind.ENUM,
            IdeSymbolKind.EFFECT,
            IdeSymbolKind.EXPOSE,
        )

        private val cache = ConcurrentHashMap<String, CachedIcon>()
    }
}
