package dev.natsu.intellij

import com.intellij.psi.PsiFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal object NatsuCheck {
    private data class Entry(val textHash: Int, val executable: String, val diagnostics: List<NatsuDiagnostic>)

    private val cache = ConcurrentHashMap<String, Entry>()

    @Volatile
    internal var diagnosticsOverride: ((PsiFile) -> List<NatsuDiagnostic>)? = null

    fun diagnostics(file: PsiFile): List<NatsuDiagnostic> {
        diagnosticsOverride?.let { return it(file) }
        val virtualFile = file.virtualFile ?: return emptyList()
        val path = virtualFile.path
        val executable = NatsuSettings.getInstance().resolvedExecutable()
        val textHash = file.text.hashCode()
        cache[path]?.let { entry ->
            if (entry.textHash == textHash && entry.executable == executable) return entry.diagnostics
        }
        val result = run(file, path, executable)
        cache[path] = Entry(textHash, executable, result)
        return result
    }

    private fun run(file: PsiFile, path: String, executable: String): List<NatsuDiagnostic> {
        val resolved = resolveExecutable(executable)
            ?: return listOf(
                issue(path, "Natsu executable '$executable' was not found. Configure it in Settings → Natsu or set NATSU_EXECUTABLE."),
            )
        val workingDirectory = file.project.basePath?.let(::File) ?: File(path).absoluteFile.parentFile
        val command = buildCommand(resolved, path)
        return try {
            val process = ProcessBuilder(command)
                .directory(workingDirectory)
                .redirectErrorStream(false)
                .start()
            val output = ByteArrayOutputStream()
            val errors = ByteArrayOutputStream()
            val outThread = Thread {
                process.inputStream.use { output.write(it.readBytes()) }
            }.apply { isDaemon = true; start() }
            val errThread = Thread {
                process.errorStream.use { errors.write(it.readBytes()) }
            }.apply { isDaemon = true; start() }
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return listOf(issue(path, "Natsu check timed out"))
            }
            outThread.join(5000)
            errThread.join(5000)
            val parsed = NatsuJson.parseDiagnostics(decode(output.toByteArray()))
            if (parsed != null) {
                return parsed.filter { sameFile(it.file, path) }
            }
            val message = decode(errors.toByteArray()).trim().ifEmpty { decode(output.toByteArray()).trim() }
                .ifEmpty { "Natsu check failed with exit code ${process.exitValue()}" }
            listOf(issue(path, message))
        } catch (exception: Exception) {
            listOf(issue(path, "Natsu check failed: ${exception.message ?: exception.javaClass.simpleName}"))
        }
    }

    private fun resolveExecutable(executable: String): String? {
        val candidate = File(executable)
        if (candidate.isAbsolute || executable.contains('/') || executable.contains('\\')) {
            return candidate.takeIf { it.isFile }?.absolutePath
        }
        val windows = isWindows()
        val names = if (windows && candidate.extension.isEmpty()) {
            val extensions = System.getenv("PATHEXT")?.split(';')?.filter { it.isNotBlank() }
                ?: listOf(".EXE", ".BAT", ".CMD")
            extensions.map { executable + it }
        } else {
            listOf(executable)
        }
        val path = System.getenv("PATH").orEmpty()
        if (path.isEmpty()) return null
        path.split(File.pathSeparator).forEach { directory ->
            names.forEach { name ->
                val file = File(directory, name)
                if (file.isFile && (windows || file.canExecute())) return file.absolutePath
            }
        }
        return null
    }

    private fun buildCommand(executable: String, path: String): List<String> {
        val arguments = listOf(executable, "check", "--json", path)
        if (isWindows() && !executable.endsWith(".exe", ignoreCase = true)) {
            return listOf("cmd.exe", "/c") + arguments
        }
        return arguments
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    private fun decode(bytes: ByteArray): String {
        val text = String(bytes, Charsets.UTF_8)
        return if ('\uFFFD' in text) String(bytes, Charset.defaultCharset()) else text
    }

    private fun sameFile(reported: String, current: String): Boolean =
        File(reported).absoluteFile.toPath().normalize().toFile() ==
            File(current).absoluteFile.toPath().normalize().toFile()

    private fun issue(path: String, message: String): NatsuDiagnostic =
        NatsuDiagnostic(path, 0, 0, 1, 1, "warning", message)
}
