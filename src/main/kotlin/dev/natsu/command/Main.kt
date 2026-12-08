package dev.natsu.command

import dev.natsu.core.CoreDumper
import dev.natsu.core.CoreLowering
import dev.natsu.core.CoreLoweringException
import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.DiagnosticRenderer
import dev.natsu.diagnostic.WarningLevel
import dev.natsu.scope.Resolve
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ASTDumper
import dev.natsu.syntax.Syntax
import dev.natsu.type.TypeCheck
import dev.natsu.runtime.Interpreter
import dev.natsu.runtime.RuntimeError
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import kotlin.system.exitProcess

private const val VERSION = "0.0.1"

fun main(args: Array<String>) {
    configureUtf8Console()
    if (args.isEmpty()) {
        printUsage()
        exitProcess(2)
    }

    when (val command = args[0]) {
        "--version", "-v" -> {
            println("natsu $VERSION (M3)")
        }
        "--help", "-h", "help" -> printUsage()
        "check" -> {
            val path = requireFile(args, command)
            val source = readSource(path) ?: exitProcess(2)
            val result = moduleLoader(path).load(source)
            result.diagnostics.forEach { group -> printDiagnostics(group.source, group.diagnostics) }
            if (result.hasErrors) {
                exitProcess(1)
            }
            println("OK ${source.path}")
        }
        "run" -> {
            val path = requireFile(args, command)
            val source = readSource(path) ?: exitProcess(2)
            val result = moduleLoader(path).load(source)
            result.diagnostics.forEach { group -> printDiagnostics(group.source, group.diagnostics) }
            if (result.hasErrors) {
                exitProcess(1)
            }
            try {
                Interpreter(result.program).execute(result.rootMain)
            } catch (error: RuntimeError) {
                printRuntimeError(result.sourceOf(error.span) ?: source, error)
                exitProcess(1)
            } catch (error: CoreLoweringException) {
                printCoreError(source, error)
                exitProcess(1)
            }
        }
        "repl" -> Repl().start()
        "parse" -> {
            val path = requireFile(args, command)
            val source = readSource(path) ?: exitProcess(2)
            val result = Syntax.parse(source)
            printDiagnostics(source, result.diagnostics)
            if (result.diagnostics.any { it.isError }) {
                exitProcess(1)
            }
            println(ASTDumper().dump(result.module))
        }
        "core" -> {
            val path = requireFile(args, command)
            val source = readSource(path) ?: exitProcess(2)
            val parsed = Syntax.parse(source)
            val resolved = if (parsed.diagnostics.none { it.isError }) Resolve.resolve(source, parsed.module) else null
            val checked = if (resolved != null && resolved.diagnostics.none { it.isError }) {
                TypeCheck.check(resolved)
            } else {
                null
            }
            val diagnostics = parsed.diagnostics + resolved?.diagnostics.orEmpty() + checked?.diagnostics.orEmpty()
            printDiagnostics(source, diagnostics)
            if (diagnostics.any { it.isError }) {
                exitProcess(1)
            }
            try {
                val program = CoreLowering(resolved!!, checked!!).lower()
                println(CoreDumper().dump(program))
            } catch (error: CoreLoweringException) {
                printCoreError(source, error)
                exitProcess(1)
            }
        }
        else -> {
            System.err.println("Unknown command: $command")
            printUsage()
            exitProcess(2)
        }
    }
}

private fun requireFile(args: Array<String>, command: String): String {
    if (args.size < 2) {
        System.err.println("$command requires a .nat file path")
        exitProcess(2)
    }
    return args[1]
}

private fun readSource(path: String): SourceFile? {
    val file = File(path)
    if (!file.isFile) {
        System.err.println("File not found: $path")
        return null
    }
    return readFile(file)
}

private fun readFile(file: File): SourceFile {
    val text = file.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
    return SourceFile(file.path, text)
}

private fun moduleLoader(path: String): ModuleLoader {
    val rootDir = File(path).absoluteFile.parentFile ?: File(".")
    return ModuleLoader { namespace ->
        moduleFile(rootDir, namespace)?.let { readFile(it) }
    }
}

private fun moduleFile(rootDir: File, namespace: String): File? {
    val segments = namespace.split('.').filter { it.isNotEmpty() }
    if (segments.isEmpty()) {
        return null
    }
    val candidates = listOf(File(rootDir, segments.joinToString(File.separator) + ".nat"),
                            File(rootDir, namespace.replace('.', '-') + ".nat"),
                            File(rootDir, segments.last() + ".nat"))
    return candidates.firstOrNull { it.isFile }
}

private fun printDiagnostics(source: SourceFile, diagnostics: List<Diagnostic>) {
    diagnostics.forEach { diagnostic ->
        System.err.println(DiagnosticRenderer.render(source, diagnostic))
    }
}

private fun printRuntimeError(source: SourceFile, error: RuntimeError) {
    val span = error.span
    if (span == null) {
        System.err.println("${source.path}: error: ${error.message}")
        return
    }
    val position = source.position(span.start)
    System.err.println("${source.path}:${position.line}:${position.column}: error: ${error.message}")
}

private fun printCoreError(source: SourceFile, error: CoreLoweringException) {
    val span = error.span
    if (span == null) {
        System.err.println("${source.path}: error: ${error.message}")
        return
    }
    val position = source.position(span.start)
    System.err.println("${source.path}:${position.line}:${position.column}: error: ${error.message}")
}

private fun configureUtf8Console() {
    System.setOut(PrintStream(FileOutputStream(FileDescriptor.out), true, "UTF-8"))
    System.setErr(PrintStream(FileOutputStream(FileDescriptor.err), true, "UTF-8"))
}

private fun printUsage() {
    println(
        """
        natsu $VERSION

        Usage:
          natsu check <file.nat>   lex, parse, resolve and type check
          natsu run <file.nat>     check and run main
          natsu repl               interactive expressions and declarations
          natsu parse <file.nat>   print AST
          natsu core <file.nat>    print typed ANF core
          natsu --version
        """.trimIndent(),
    )
}

private val Diagnostic.isError: Boolean
    get() = warningLevel == WarningLevel.ERROR