package dev.natsu.compiler

import dev.natsu.source.SourceFile
import java.io.File

class ModuleLoader(private val local: (String) -> List<SourceFile> = { emptyList() }) {
    fun read(namespace: String): List<SourceFile> {
        val localFiles = readLocal(namespace)
        if (localFiles.isNotEmpty()) return localFiles
        return Stdlib.read(namespace)
    }

    fun readLocal(namespace: String): List<SourceFile> = local(namespace)

    companion object {
        fun directory(rootDir: File): ModuleLoader = ModuleLoader { namespace ->
            localFiles(rootDir, namespace).map { file -> readSourceFile(file) }
        }

        fun roots(roots: List<File>): ModuleLoader {
            val loaders = roots.distinctBy { try { it.canonicalPath } catch (_: Exception) { it.absolutePath } }
                .map(::directory)
            return ModuleLoader { namespace ->
                loaders.asSequence()
                    .map { loader -> loader.readLocal(namespace) }
                    .firstOrNull { files -> files.isNotEmpty() }
                    ?: emptyList()
            }
        }

        private fun localFiles(rootDir: File, namespace: String): List<File> {
            val segments = namespace.split('.').filter { it.isNotEmpty() }
            if (segments.isEmpty()) return emptyList()
            val directory = File(rootDir, segments.joinToString(File.separator))
            if (directory.isDirectory) {
                val files = directory.listFiles { file -> file.isFile && file.name.endsWith(".nat") }
                    ?.sortedBy { it.name }
                if (!files.isNullOrEmpty()) return files
            }
            val single = singleFile(rootDir, namespace) ?: return emptyList()
            return listOf(single)
        }

        private fun singleFile(rootDir: File, namespace: String): File? {
            val segments = namespace.split('.').filter { it.isNotEmpty() }
            if (segments.isEmpty()) return null
            return listOf(File(rootDir, segments.joinToString(File.separator) + ".nat"),
                          File(rootDir, namespace.replace('.', '-') + ".nat"),
                          File(rootDir, segments.last() + ".nat"))
                .firstOrNull { it.isFile }
        }
    }
}

internal fun readSourceFile(file: File): SourceFile {
    val text = file.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
    return SourceFile(file.path, text)
}
