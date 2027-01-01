package dev.natsu.compiler

import org.tomlj.Toml
import org.tomlj.TomlArray
import org.tomlj.TomlTable

internal data class StdlibManifest(val modules: List<Module>, val primitives: List<String>) {
    data class Module(val namespace: String, val files: List<String>, val prelude: Boolean = false)

    companion object {
        const val VERSION = 1L

        fun parse(text: String): StdlibManifest {
            val document = Toml.parse(text)
            val errors = document.errors()
            check(errors.isEmpty()) {
                "Invalid stdlib manifest: ${errors.joinToString("; ")}"
            }
            val version = version(document)
            check(version == VERSION) {
                "Unsupported stdlib manifest version: $version"
            }
            val entries = document.get("modules") as? TomlArray
                ?: error("Stdlib manifest must contain [[modules]]")
            val modules = ArrayList<Module>(entries.size())
            val namespaces = LinkedHashSet<String>()
            val files = LinkedHashSet<String>()
            for (index in 0 until entries.size()) {
                val table = entries.get(index) as? TomlTable
                    ?: error("Stdlib module #${index + 1} must be a table")
                val context = "Stdlib module #${index + 1}"
                val namespace = string(table, "namespace", context)
                check(namespace.isNotBlank()) { "$context has an empty namespace" }
                check(namespaces.add(namespace)) { "Stdlib namespace '$namespace' is declared more than once" }
                val sources = table.get("files") as? TomlArray
                    ?: error("$context must contain a files array")
                check(sources.size() > 0) { "Stdlib module '$namespace' has no files" }
                val moduleFiles = ArrayList<String>(sources.size())
                for (fileIndex in 0 until sources.size()) {
                    val path = sources.get(fileIndex) as? String
                        ?: error("$context files[$fileIndex] must be a string")
                    validatePath(path, context)
                    check(files.add(path)) { "Stdlib source '$path' is listed more than once" }
                    moduleFiles.add(path)
                }
                val prelude = when (val value = table.get("prelude")) {
                    null    -> false
                    is Boolean -> value
                    else    -> error("$context 'prelude' must be a boolean")
                }
                modules.add(Module(namespace, moduleFiles, prelude))
            }
            check(modules.isNotEmpty()) { "Stdlib manifest must declare at least one module" }
            return StdlibManifest(modules, primitives(document))
        }

        private fun primitives(document: TomlTable): List<String> {
            val entries = document.get("primitives") as? TomlArray ?: return emptyList()
            val result = ArrayList<String>(entries.size())
            val seen = LinkedHashSet<String>()
            for (index in 0 until entries.size()) {
                val name = entries.get(index) as? String
                    ?: error("Stdlib manifest primitives[$index] must be a string")
                check(name.isNotBlank()) { "Stdlib manifest primitive names cannot be empty" }
                check(seen.add(name)) { "Stdlib manifest declares primitive '$name' more than once" }
                result.add(name)
            }
            return result
        }

        private fun version(document: TomlTable): Long {
            val value = document.get("version")
                ?: error("Stdlib manifest is missing 'version'")
            return value as? Long ?: error("Stdlib manifest 'version' must be an integer")
        }

        private fun string(table: TomlTable, key: String, context: String): String =
            table.get(key) as? String ?: error("$context is missing string '$key'")

        private fun validatePath(path: String, context: String) {
            check(path.endsWith(".nat") && path.length > 4) {
                "$context source '$path' must be a .nat file"
            }
            check(!path.startsWith('/') && '\\' !in path) {
                "$context source '$path' must be a relative POSIX path"
            }
            check(path.split('/').none { it.isEmpty() || it == "." || it == ".." }) {
                "$context source '$path' must not contain empty, '.' or '..' segments"
            }
        }
    }
}
