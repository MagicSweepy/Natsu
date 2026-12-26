package dev.natsu.intellij

import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import dev.natsu.compiler.Stdlib
import java.io.File

internal object NatsuPsiFiles {
    private const val STDLIB_PREFIX = "stdlib/"
    private val stdlibDirectory: File by lazy {
        File(System.getProperty("java.io.tmpdir"), "natsu-stdlib").apply { mkdirs() }
    }

    fun resolve(currentFile: PsiFile, reportedPath: String): PsiFile? {
        if (File(reportedPath).absoluteFile.toPath().normalize() ==
            File(currentFile.virtualFile?.path ?: "").absoluteFile.toPath().normalize()
        ) {
            return currentFile
        }
        val virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(File(reportedPath))
            ?: resolveStdlib(reportedPath)
            ?: return null
        return PsiManager.getInstance(currentFile.project).findFile(virtualFile)
    }

    private fun resolveStdlib(reportedPath: String): com.intellij.openapi.vfs.VirtualFile? {
        if (!reportedPath.startsWith(STDLIB_PREFIX)) return null
        val requested = reportedPath.removePrefix(STDLIB_PREFIX)
        val modulePath = requested.substringBeforeLast('/', "")
        val entries = if (modulePath.isEmpty()) {
            listOf(requested)
        } else {
            Stdlib.entries.filter { it.substringBeforeLast('/', "") == modulePath }
                .ifEmpty { listOf(requested) }
        }
        entries.forEach { entry ->
            val resourcePath = STDLIB_PREFIX + entry
            val resource = NatsuPsiFiles::class.java.classLoader.getResourceAsStream(resourcePath) ?: return@forEach
            val bytes = resource.use { it.readBytes() }
            val target = File(stdlibDirectory, resourcePath)
            if (!target.isFile || !target.readBytes().contentEquals(bytes)) {
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
            }
        }
        return LocalFileSystem.getInstance().refreshAndFindFileByIoFile(File(stdlibDirectory, reportedPath))
    }
}
