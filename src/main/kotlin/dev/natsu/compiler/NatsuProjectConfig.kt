package dev.natsu.compiler

import org.tomlj.Toml
import org.tomlj.TomlArray
import org.tomlj.TomlTable
import java.io.File

data class NatsuProjectConfig(val name: String?,
                              val sourceRoots: List<String>,
                              val modules: List<Module>,
                              val dependencies: List<String> = emptyList()) {
    data class Module(val namespace: String, val root: String)

    fun roots(): List<String> =
        (sourceRoots + modules.map { it.root }).distinct()

    fun allRoots(): List<String> = (roots() + dependencies).distinct()

    companion object {
        const val FILE_NAME = "natsu.toml"

        fun find(start: File): File? {
            var directory = if (start.isDirectory) start else start.absoluteFile.parentFile
            while (directory != null) {
                val candidate = File(directory, FILE_NAME)
                if (candidate.isFile) return candidate
                directory = directory.parentFile
            }
            return null
        }

        fun load(file: File): NatsuProjectConfig =
            parse(file.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF"))

        fun parse(text: String): NatsuProjectConfig {
            val document = Toml.parse(text)
            val errors = document.errors()
            check(errors.isEmpty()) { "Invalid natsu.toml: ${errors.joinToString("; ")}" }
            val name: String? = document.get("name")?.let { value ->
                value as? String ?: error("natsu.toml 'name' must be a string")
            }
            val sourceRoots = stringList(document, "source-roots", "natsu.toml")
            val dependencies = stringList(document, "dependencies", "natsu.toml", allowParent = true)
            val modulesValue = document.get("modules") as? TomlArray
            val modules = arrayListOf<Module>()
            val namespaces = LinkedHashSet<String>()
            if (modulesValue != null) {
                for (index in 0 until modulesValue.size()) {
                    val table = modulesValue.get(index) as? TomlTable
                        ?: error("natsu.toml module #${index + 1} must be a table")
                    val namespace = table.get("namespace") as? String
                        ?: error("natsu.toml module #${index + 1} is missing string 'namespace'")
                    val root = table.get("root") as? String
                        ?: error("natsu.toml module #${index + 1} is missing string 'root'")
                    check(namespace.isNotBlank()) { "natsu.toml module namespace must not be empty" }
                    check(namespaces.add(namespace)) {
                        "natsu.toml declares namespace '$namespace' more than once"
                    }
                    validatePath(root, "natsu.toml module '$namespace'")
                    modules.add(Module(namespace, root))
                }
            }
            check(modules.isNotEmpty() || sourceRoots.isNotEmpty()) {
                "natsu.toml must declare source-roots or modules"
            }
            return NatsuProjectConfig(name, sourceRoots, modules, dependencies)
        }

        private fun stringList(document: TomlTable,
                               key: String,
                               context: String,
                               allowParent: Boolean = false): List<String> {
            val value = document.get(key) ?: return emptyList()
            val array = value as? TomlArray ?: error("$context '$key' must be an array")
            val result = arrayListOf<String>()
            for (index in 0 until array.size()) {
                val item = array.get(index) as? String
                    ?: error("$context '$key[$index]' must be a string")
                validatePath(item, "$context '$key'", allowParent)
                result.add(item)
            }
            return result
        }

        private fun validatePath(path: String, context: String, allowParent: Boolean = false) {
            check(path.isNotBlank()) { "$context path must not be empty" }
            check(!path.startsWith('/') && '\\' !in path && !path.matches(Regex("^[A-Za-z]:.*"))) {
                "$context path '$path' must be a relative POSIX path"
            }
            check(path.split('/').none { it.isEmpty() || it == "." || (!allowParent && it == "..") }) {
                "$context path '$path' must not contain empty, '.' or '..' segments"
            }
        }
    }
}
