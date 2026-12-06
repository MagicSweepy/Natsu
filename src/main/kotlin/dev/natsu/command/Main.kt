package dev.natsu.command

import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.DiagnosticRenderer
import dev.natsu.diagnostic.WarningLevel
import dev.natsu.resolve.Resolve
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ASTDumper
import dev.natsu.syntax.Syntax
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
            println("natsu $VERSION (M2a)")
        }
        "--help", "-h", "help" -> printUsage()
        "check" -> {
            val path = requireFile(args, command)
            val source = readSource(path) ?: exitProcess(2)
            val result = Syntax.parse(source)
            val diagnostics = result.diagnostics +
                if (result.diagnostics.none { it.isError }) Resolve.resolve(result.module).diagnostics else emptyList()
            printDiagnostics(source, diagnostics)
            if (diagnostics.any { it.isError }) {
                exitProcess(1)
            }
            println("OK ${source.path}")
        }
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
    val text = file.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
    return SourceFile(path, text)
}

private fun printDiagnostics(source: SourceFile, diagnostics: List<Diagnostic>) {
    diagnostics.forEach { diagnostic ->
        System.err.println(DiagnosticRenderer.render(source, diagnostic))
    }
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
          natsu check <file.nat>   lex, parse and resolve check
          natsu parse <file.nat>   print AST
          natsu --version
        """.trimIndent(),
    )
}

private val Diagnostic.isError: Boolean
    get() = warningLevel == WarningLevel.ERROR