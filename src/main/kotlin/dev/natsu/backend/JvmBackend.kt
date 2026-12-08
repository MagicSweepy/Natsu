package dev.natsu.backend

import dev.natsu.backend.ir.CpsProgram
import dev.natsu.backend.runtime.NatsuRuntime
import dev.natsu.core.CoreProgram
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.lang.reflect.InvocationTargetException
import java.net.URI
import java.util.jar.Attributes
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

class JvmBackend(private val program: CoreProgram) {
    fun lower(): CpsProgram = CpsLowering(program).lower()

    fun compile(): Map<String, ByteArray> = JvmCodegen(lower()).compile()

    fun run(mainName: String?, input: InputStream = System.`in`) {
        run(compile(), mainName, input)
    }

    fun run(classes: Map<String, ByteArray>, mainName: String?, input: InputStream = System.`in`) {
        val entry = mainName ?: detectMain()
        val (namespace, name) = JvmNames.split(entry)
        if (name != "main") {
            throw JvmBackendException("Entry point '$entry' is not a main function")
        }
        val loader = ByteArrayClassLoader(JvmBackend::class.java.classLoader, classes)
        NatsuRuntime.useInput(input)
        val owner = try {
            Class.forName(JvmNames.moduleBinaryName(namespace), true, loader)
        } catch (error: ClassNotFoundException) {
            throw JvmBackendException("No main function")
        }
        val method = try {
            owner.getMethod("main", emptyArray<String>().javaClass)
        } catch (error: NoSuchMethodException) {
            throw JvmBackendException("No main function")
        }
        try {
            method.invoke(null, emptyArray<String>())
        } catch (error: InvocationTargetException) {
            val cause = error.cause
            if (cause is RuntimeException) throw cause
            throw JvmBackendException(cause?.toString() ?: "JVM execution failed")
        }
    }

    fun dump(classes: Map<String, ByteArray>, directory: File): Int {
        classes.forEach { (internal, bytes) ->
            val file = File(directory, internal + ".class")
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
        }
        return classes.size
    }

    fun buildJar(classes: Map<String, ByteArray>, mainName: String?, output: File): Int {
        val entry = mainName ?: detectMain()
        val (namespace, name) = JvmNames.split(entry)
        if (name != "main") throw JvmBackendException("Entry point '$entry' is not a main function")
        if (!classes.containsKey(JvmNames.module(namespace))) throw JvmBackendException("No main function")
        val hasMain = program.functions.any {
            JvmNames.split(it.name).first == namespace &&
                JvmNames.split(it.name).second == "main" &&
                it.params.isEmpty()
        }
        if (!hasMain) throw JvmBackendException("No main function")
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
            copyClasses(jar, added, "dev/natsu/backend/runtime", NatsuRuntime::class.java.classLoader.getResource("dev/natsu/backend/runtime/NatsuRuntime.class"))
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

    private fun detectMain(): String {
        val candidates = program.functions.filter { JvmNames.split(it.name).second == "main" }
        return when (candidates.size) {
            0    -> throw JvmBackendException("No main function")
            1    -> candidates.single().name
            else -> throw JvmBackendException("Ambiguous main function")
        }
    }

    private class ByteArrayClassLoader(parent: ClassLoader, private val classes: Map<String, ByteArray>) : ClassLoader(parent) {
        override fun findClass(name: String): Class<*> {
            val bytes = classes[name.replace('.', '/')] ?: throw ClassNotFoundException(name)
            return defineClass(name, bytes, 0, bytes.size)
        }
    }
}
