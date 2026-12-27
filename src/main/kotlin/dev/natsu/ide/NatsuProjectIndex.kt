package dev.natsu.ide

import dev.natsu.compiler.NatsuCompiler
import dev.natsu.source.SourceFile
import dev.natsu.syntax.Syntax
import java.io.File
import java.security.MessageDigest

class NatsuProjectIndex(private val rootDirectory: File) {
    private data class TargetKey(val file: String, val span: dev.natsu.syntax.Span)

    private data class Snapshot(val fingerprint: String, val files: List<File>)

    private data class State(val fingerprint: String, val usages: Map<TargetKey, List<IdeUsage>>)

    internal var rebuildCount: Int = 0
        private set

    private var state: State? = null

    @Synchronized
    fun usages(definition: IdeDefinition): List<IdeUsage> {
        if (!rootDirectory.isDirectory) return emptyList()
        val snapshot = snapshot()
        val current = state?.takeIf { it.fingerprint == snapshot.fingerprint }
            ?: rebuild(snapshot)
        return current.usages[TargetKey(definition.file, definition.span)].orEmpty()
    }

    private fun rebuild(snapshot: Snapshot): State {
        rebuildCount++
        val representatives = LinkedHashMap<String, File>()
        snapshot.files.forEach { file ->
            val source = read(file) ?: return@forEach
            val namespace = Syntax.parse(source).module.namespace?.name?.text ?: return@forEach
            representatives.putIfAbsent(namespace, file)
        }
        val compiler = NatsuCompiler.forDirectory(rootDirectory)
        val processed = LinkedHashSet<String>()
        val index = LinkedHashMap<TargetKey, MutableList<IdeUsage>>()
        representatives.forEach { (namespace, file) ->
            if (!processed.add(namespace)) return@forEach
            val source = read(file) ?: return@forEach
            val loaded = try {
                compiler.load(source, includeModuleFiles = true)
            } catch (_: Exception) {
                null
            } ?: return@forEach
            loaded.modules.forEach { module ->
                processed.add(module.namespace)
                val map = module.sourceMap
                val references = module.resolved.moduleScope.references + module.checked.memberReferences
                references.forEach { reference ->
                    val target = map?.translate(reference.target.file, reference.target.span)
                        ?: (reference.target.file to reference.target.span)
                    val usage = map?.translate(reference.file, reference.span)
                        ?: (reference.file to reference.span)
                    index.getOrPut(TargetKey(target.first, target.second)) { arrayListOf() }
                        .add(IdeUsage(usage.first, usage.second))
                }
            }
        }
        val state = State(snapshot.fingerprint, index.mapValues { (_, usages) ->
            usages.distinctBy { it.file to it.span }
        })
        this.state = state
        return state
    }

    private fun snapshot(): Snapshot {
        val files = rootDirectory.walkTopDown()
            .onFail { _, _ -> }
            .filter { it.isFile && it.extension.equals("nat", ignoreCase = true) }
            .sortedBy { it.relativeTo(rootDirectory).invariantSeparatorsPath }
            .toList()
        val digest = MessageDigest.getInstance("SHA-256")
        files.forEach { file ->
            val relative = file.relativeTo(rootDirectory).invariantSeparatorsPath
            digest.update(relative.toByteArray(Charsets.UTF_8))
            digest.update(0)
            val bytes = try {
                file.readBytes()
            } catch (_: Exception) {
                ByteArray(0)
            }
            digest.update(bytes)
            digest.update(0)
        }
        return Snapshot(digest.digest().joinToString("") { "%02x".format(it) }, files)
    }

    private fun read(file: File): SourceFile? = try {
        SourceFile(file.absolutePath, file.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF"))
    } catch (_: Exception) {
        null
    }
}
