package dev.natsu.compiler

import dev.natsu.source.SourceFile

object Stdlib {
    private const val MANIFEST = "index.toml"
    private const val ROOT = "stdlib"

    private val manifest: StdlibManifest by lazy {
        StdlibManifest.parse(resourceText(MANIFEST, "manifest"))
    }

    val entries: List<String> by lazy {
        manifest.modules.flatMap { module -> module.files }.sorted()
    }

    fun namespaces(): List<String> = manifest.modules.map { module -> module.namespace }.sorted()

    fun preludeNamespaces(): List<String> =
        manifest.modules.filter { it.prelude }.map { it.namespace }.sorted()

    val primitiveTypes: Set<String> by lazy { manifest.primitives.toSet() }

    fun read(namespace: String): List<SourceFile> {
        val module = manifest.modules.firstOrNull { it.namespace == namespace } ?: return emptyList()
        return module.files.map { entry -> SourceFile("$ROOT/$entry", resourceText(entry)) }
    }

    private fun resourceText(entry: String, kind: String = "source"): String {
        val stream = Stdlib::class.java.getResourceAsStream("/$ROOT/$entry")
            ?: throw IllegalStateException("Bundled stdlib $kind '$entry' is missing")
        return stream.use { input -> input.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF") }
    }
}
