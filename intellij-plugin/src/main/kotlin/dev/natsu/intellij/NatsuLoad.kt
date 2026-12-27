package dev.natsu.intellij

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiFile
import dev.natsu.compiler.Frontend
import dev.natsu.compiler.ModuleLoader
import dev.natsu.compiler.NatsuCompiler
import dev.natsu.compiler.NatsuProjectConfig
import dev.natsu.compiler.SourceModuleCatalog
import dev.natsu.source.SourceFile
import dev.natsu.syntax.Syntax
import java.io.File
import java.io.IOException

internal object NatsuLoad {
    private data class Context(val source: SourceFile,
                               val root: File,
                               val roots: List<File>)

    private data class ConfiguredRoots(val selected: File?, val all: List<File>)

    fun load(file: PsiFile): Frontend.LoadResult {
        val path = file.virtualFile?.path ?: file.name
        return load(context(path, file.text))
    }

    fun load(file: File): Frontend.LoadResult {
        val path = file.absolutePath
        return load(context(path, currentText(file) ?: file.readText()))
    }

    fun buildJar(file: File, output: File): Int {
        val path = file.absolutePath
        val context = context(path, currentText(file) ?: file.readText())
        return compiler(context.roots).buildJar(context.source, output, includeModuleFiles = true)
    }

    fun loadForCompletion(path: String, text: String): Frontend.LoadResult {
        val context = context(path, text)
        return compiler(context.roots).load(context.source, includeModuleFiles = true, keepTypeErrors = true)
    }

    fun moduleVersion(file: PsiFile): Long {
        val path = file.virtualFile?.path ?: file.name
        val context = context(path, file.text)
        var hash = 1125899906842597L
        val seen = HashSet<String>()
        context.roots.forEach { root ->
            root.walkTopDown()
                .onFail { _, _ -> }
                .filter { it.isFile && it.extension.equals("nat", ignoreCase = true) }
                .forEach { source ->
                    val canonical = try {
                        source.canonicalPath
                    } catch (_: Exception) {
                        source.absolutePath
                    }
                    if (!seen.add(canonical)) return@forEach
                    val text = currentText(source) ?: try {
                        source.readText()
                    } catch (_: IOException) {
                        ""
                    }
                    hash = hash * 31 + canonical.hashCode()
                    hash = hash * 31 + text.hashCode()
                }
        }
        return hash
    }

    private fun load(context: Context): Frontend.LoadResult =
        compiler(context.roots).load(context.source, includeModuleFiles = true)

    private fun compiler(roots: List<File>): NatsuCompiler {
        val local = ModuleLoader.roots(roots)
        val read: (String) -> List<SourceFile> = { namespace ->
            local.read(namespace).map { source ->
                if (source.path.startsWith("stdlib/")) {
                    source
                } else {
                    val file = File(source.path)
                    SourceFile(source.path, currentText(file) ?: source.text)
                }
            }
        }
        return NatsuCompiler(read, catalog = SourceModuleCatalog(roots, read))
    }

    private fun context(path: String, text: String): Context {
        val source = SourceFile(path, text)
        val file = File(path).absoluteFile
        val namespace = namespaceOf(source)
        val configured = configuredRoots(file, namespace)
        val selected = configured?.selected ?: heuristicRoot(file, namespace)
        val roots = (listOf(selected) + configured?.all.orEmpty()).distinctBy { root ->
            try {
                root.canonicalPath
            } catch (_: Exception) {
                root.absolutePath
            }
        }
        return Context(source, selected, roots)
    }

    fun sourceRootFor(file: File, text: String): File {
        val absolute = file.absoluteFile
        val namespace = namespaceOf(SourceFile(absolute.path, text))
        return configuredRoots(absolute, namespace)?.selected ?: heuristicRoot(absolute, namespace)
    }

    private fun namespaceOf(source: SourceFile): String = try {
        Syntax.parse(source).module.namespace?.name?.text ?: ""
    } catch (_: Exception) {
        ""
    }

    private fun currentText(file: File): String? {
        val virtualFile = LocalFileSystem.getInstance().findFileByIoFile(file) ?: return null
        return ApplicationManager.getApplication().runReadAction<String> {
            FileDocumentManager.getInstance().getCachedDocument(virtualFile)?.text
        }
    }

    private fun heuristicRoot(file: File, namespace: String): File {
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

    private fun configuredRoots(file: File, namespace: String): ConfiguredRoots? {
        val configFile = NatsuProjectConfig.find(file) ?: return null
        val config = try {
            NatsuProjectConfig.load(configFile)
        } catch (_: Exception) {
            return null
        }
        val project = configFile.absoluteFile.parentFile ?: return null
        val moduleRoots = config.roots().map { File(project, it).absoluteFile }
        val dependencies = config.dependencies.map { File(project, it).absoluteFile }
        val mapped = config.modules.firstOrNull { it.namespace == namespace }?.let {
            File(project, it.root).absoluteFile
        }?.takeIf { it.isDirectory }
        val current = try {
            file.canonicalFile
        } catch (_: Exception) {
            file.absoluteFile
        }
        val containing = (moduleRoots + dependencies).filter { root ->
            try {
                current.startsWith(root.canonicalFile)
            } catch (_: Exception) {
                current.startsWith(root)
            }
        }.maxByOrNull { it.path.length }
        val all = (listOfNotNull(mapped ?: containing) + moduleRoots + dependencies)
            .distinctBy { root ->
                try {
                    root.canonicalPath
                } catch (_: Exception) {
                    root.absolutePath
                }
            }
        return ConfiguredRoots(mapped ?: containing, all)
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
