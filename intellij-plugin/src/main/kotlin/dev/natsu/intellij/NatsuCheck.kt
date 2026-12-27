package dev.natsu.intellij

import com.intellij.psi.PsiFile
import dev.natsu.diagnostic.WarningLevel
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal object NatsuCheck {
    private data class CacheKey(val textHash: Int, val moduleVersion: Long)

    private data class Entry(val key: CacheKey, val diagnostics: List<NatsuDiagnostic>)

    private val cache = ConcurrentHashMap<String, Entry>()

    @Volatile
    internal var diagnosticsOverride: ((PsiFile) -> List<NatsuDiagnostic>)? = null

    fun diagnostics(file: PsiFile): List<NatsuDiagnostic> {
        diagnosticsOverride?.let { return it(file) }
        val virtualFile = file.virtualFile ?: return emptyList()
        val path = virtualFile.path
        val key = CacheKey(file.text.hashCode(), NatsuLoad.moduleVersion(file))
        cache[path]?.let { entry ->
            if (entry.key == key) return entry.diagnostics
        }
        val result = run(file)
        cache[path] = Entry(key, result)
        return result
    }

    private fun run(file: PsiFile): List<NatsuDiagnostic> = try {
        val path = file.virtualFile?.path ?: file.name
        val loaded = NatsuLoad.load(file)
        loaded.diagnostics
            .filter { sameFile(it.source.path, path) }
            .flatMap { group ->
                group.diagnostics.map { diagnostic ->
                    val position = group.source.position(diagnostic.span.start)
                    NatsuDiagnostic(
                        file = group.source.path,
                        start = diagnostic.span.start,
                        end = diagnostic.span.end,
                        line = position.line,
                        column = position.column,
                        severity = if (diagnostic.warningLevel == WarningLevel.ERROR) "error" else "warning",
                        message = diagnostic.message,
                        code = diagnostic.code,
                        fixes = diagnostic.fixes.map { fix ->
                            NatsuFix(
                                fix.title,
                                fix.edits.map { edit ->
                                    NatsuEdit(edit.span.start, edit.span.end, edit.replacement)
                                },
                            )
                        },
                    )
                }
            }
    } catch (exception: Exception) {
        listOf(
            NatsuDiagnostic(
                file = file.virtualFile?.path ?: file.name,
                start = 0,
                end = 0,
                line = 1,
                column = 1,
                severity = "warning",
                message = "Natsu check failed: ${exception.message ?: exception.javaClass.simpleName}",
            ),
        )
    }

    private fun sameFile(reported: String, current: String): Boolean =
        File(reported).absoluteFile.toPath().normalize().toFile() ==
            File(current).absoluteFile.toPath().normalize().toFile()
}
