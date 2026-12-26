package dev.natsu.intellij

import com.intellij.psi.PsiFile
import dev.natsu.compiler.Frontend
import dev.natsu.compiler.NatsuCompiler
import dev.natsu.source.SourceFile
import dev.natsu.syntax.Syntax
import java.io.File

internal object NatsuLoad {
    fun load(file: PsiFile): Frontend.LoadResult {
        val path = file.virtualFile?.path ?: file.name
        val source = SourceFile(path, file.text)
        val namespace = try {
            Syntax.parse(source).module.namespace?.name?.text ?: ""
        } catch (_: Exception) {
            ""
        }
        val root = sourceRoot(File(path).absoluteFile, namespace)
        return NatsuCompiler.forDirectory(root).load(source, includeModuleFiles = true)
    }

    private fun sourceRoot(file: File, namespace: String): File {
        val fallback = file.absoluteFile.parentFile ?: File(".")
        if (namespace.isEmpty()) return fallback
        val current = try {
            file.canonicalFile
        } catch (_: Exception) {
            file.absoluteFile
        }
        var candidate: File? = file.absoluteFile.parentFile
        var depth = 0
        while (candidate != null && depth < 32) {
            if (containsModuleFile(candidate, namespace, current)) return candidate
            candidate = candidate.parentFile
            depth++
        }
        return fallback
    }

    private fun containsModuleFile(root: File, namespace: String, current: File): Boolean {
        val segments = namespace.split('.').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return false
        val directory = File(root, segments.joinToString(File.separator))
        if (directory.isDirectory) {
            val match = directory.listFiles { entry -> entry.isFile && entry.name.endsWith(".nat") }
                ?.any { sameFile(it, current) } == true
            if (match) return true
        }
        return listOf(
            File(root, segments.joinToString(File.separator) + ".nat"),
            File(root, namespace.replace('.', '-') + ".nat"),
            File(root, segments.last() + ".nat"),
        ).any { it.isFile && sameFile(it, current) }
    }

    private fun sameFile(first: File, second: File): Boolean = try {
        first.canonicalFile == second.canonicalFile
    } catch (_: Exception) {
        first.absoluteFile == second.absoluteFile
    }
}
