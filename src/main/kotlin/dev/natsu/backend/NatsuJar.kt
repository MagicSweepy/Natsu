package dev.natsu.backend

import dev.natsu.backend.runtime.NatsuRuntime
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.jar.Attributes
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

object NatsuJar {
    fun write(classes: Map<String, ByteArray>, mainName: String, output: File): Int {
        val (namespace, name) = JvmNames.split(mainName)
        if (name != "main") throw JvmBackendException("Entry point '$mainName' is not a main function")
        if (!classes.containsKey(JvmNames.module(namespace))) throw JvmBackendException("No main function")
        output.absoluteFile.parentFile?.mkdirs()
        val manifest = Manifest().also { attributes ->
            attributes.mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
            attributes.mainAttributes[Attributes.Name.MAIN_CLASS] = JvmNames.moduleBinaryName(namespace)
        }
        val added = linkedSetOf<String>()
        JarOutputStream(FileOutputStream(output), manifest).use { jar ->
            classes.forEach { (internal, bytes) ->
                writeEntry(jar, added, internal + ".class", bytes)
            }
            copyClasses(jar, added, "dev/natsu/backend/runtime",
                        NatsuRuntime::class.java.classLoader.getResource("dev/natsu/backend/runtime/NatsuRuntime.class"))
            copyClasses(jar, added, "kotlin", Class.forName("kotlin.Unit").classLoader.getResource("kotlin/Unit.class"))
        }
        return classes.size
    }

    private fun writeEntry(jar: JarOutputStream, added: MutableSet<String>, name: String, bytes: ByteArray) {
        if (!added.add(name)) return
        jar.putNextEntry(JarEntry(name))
        jar.write(bytes)
        jar.closeEntry()
    }

    private fun copyClasses(jar: JarOutputStream, added: MutableSet<String>, prefix: String, anchor: java.net.URL?) {
        if (anchor == null) return
        val text = anchor.toString()
        if (text.startsWith("file:")) {
            val file = File(URI(text))
            var root = file.parentFile ?: file
            repeat(prefix.count { it == '/' } + 1) { root = root.parentFile ?: root }
            file.parentFile?.walkTopDown()?.filter { it.isFile && it.extension == "class" }?.forEach { entry ->
                val relative = root.toPath().relativize(entry.toPath()).toString().replace(File.separatorChar, '/')
                writeEntry(jar, added, relative, entry.readBytes())
            }
        } else if (text.startsWith("jar:")) {
            val location = text.substringAfter("jar:").substringBefore("!")
            JarFile(File(URI(location))).use { archive ->
                archive.entries().asSequence()
                    .filter { !it.isDirectory && it.name.startsWith("$prefix/") && it.name.endsWith(".class") }
                    .forEach { entry ->
                        writeEntry(jar, added, entry.name, archive.getInputStream(entry).use { it.readBytes() })
                    }
            }
        }
    }
}
