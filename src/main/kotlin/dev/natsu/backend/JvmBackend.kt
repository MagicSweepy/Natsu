package dev.natsu.backend

import dev.natsu.backend.ir.CpsProgram
import dev.natsu.backend.runtime.NatsuRuntime
import dev.natsu.core.CoreProgram
import java.io.File
import java.io.InputStream
import java.lang.reflect.InvocationTargetException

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
        return NatsuJar.write(classes, entry, output)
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
