package dev.natsu.compiler

import dev.natsu.source.SourceFile

object Stdlib {
    private const val INDEX = "/stdlib/index.txt"
    private const val ROOT = "stdlib"

    val entries: List<String> by lazy {
        val stream = Stdlib::class.java.getResourceAsStream(INDEX)
            ?: throw IllegalStateException("Bundled stdlib index is missing")
        stream.use { input ->
            input.readBytes().toString(Charsets.UTF_8)
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
        }
    }

    fun namespaces(): List<String> = entries
        .map { entry -> entry.substringBeforeLast('/', "").replace('/', '.') }
        .filter { namespace -> namespace.isNotEmpty() }
        .distinct()
        .sorted()

    fun read(namespace: String): List<SourceFile> {
        val path = namespace.split('.').filter { it.isNotEmpty() }.joinToString("/")
        if (path.isEmpty()) return emptyList()
        val directoryEntries = entries.filter { entry -> entry.substringBeforeLast('/', "") == path }
        val selected = directoryEntries.ifEmpty {
            entries.filter { entry -> entry == "$path.nat" }
        }
        return selected.map { entry -> SourceFile("$ROOT/$entry", resourceText(entry)) }
    }

    private fun resourceText(entry: String): String {
        val stream = Stdlib::class.java.getResourceAsStream("/$ROOT/$entry")
            ?: throw IllegalStateException("Bundled stdlib source '$entry' is missing")
        return stream.use { input -> input.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF") }
    }
}
