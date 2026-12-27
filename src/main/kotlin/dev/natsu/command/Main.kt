package dev.natsu.command

import dev.natsu.backend.JvmBackend
import dev.natsu.backend.JvmBackendException
import dev.natsu.backend.runtime.NatsuRuntime
import dev.natsu.backend.runtime.NatsuRuntimeException
import dev.natsu.compiler.DiagnosticJson
import dev.natsu.compiler.Frontend
import dev.natsu.compiler.ModuleLoader
import dev.natsu.compiler.SourceModuleCatalog
import dev.natsu.compiler.Stdlib
import dev.natsu.compiler.readSourceFile
import dev.natsu.core.CoreDumper
import dev.natsu.core.CoreLoweringException
import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.DiagnosticRenderer
import dev.natsu.diagnostic.WarningLevel
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ASTDumper
import dev.natsu.syntax.Syntax
import dev.natsu.runtime.Interpreter
import dev.natsu.runtime.RuntimeError
import dev.natsu.repl.Repl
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
            println("natsu $VERSION (M4e)")
        }
        "--help", "-h", "help" -> printUsage()
        "check" -> {
            val json = args.drop(1).any { it == "--json" }
            val path = args.drop(1).firstOrNull { !it.startsWith("--") }
            if (path == null) {
                System.err.println("check requires a .nat file path")
                exitProcess(2)
            }
            val source = readSource(path) ?: exitProcess(2)
            val result = frontend(path).load(source)
            if (json) {
                println(DiagnosticJson.render(result.diagnostics))
            } else {
                result.diagnostics.forEach { group -> printDiagnostics(group.source, group.diagnostics) }
            }
            if (result.hasErrors) {
                exitProcess(1)
            }
            if (!json) println("OK ${source.path}")
        }
        "run" -> {
            val options = runOptions(args)
            NatsuRuntime.checks = options.checks
            val path = options.path
            val source = readSource(path) ?: exitProcess(2)
            val result = frontend(path).load(source)
            result.diagnostics.forEach { group -> printDiagnostics(group.source, group.diagnostics) }
            if (result.hasErrors) {
                exitProcess(1)
            }
            when (options.backend) {
                "interp" -> {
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
                "jvm"    -> {
                    val backend = JvmBackend(result.program)
                    try {
                        val classes = backend.compile()
                        options.dumpClasses?.let { directory -> backend.dump(classes, File(directory)) }
                        backend.run(classes, result.rootMain)
                    } catch (error: JvmBackendException) {
                        printBackendError(result.sourceOf(error.span) ?: source, error)
                        exitProcess(1)
                    } catch (error: RuntimeException) {
                        if (error is NatsuRuntimeException && error.start >= 0) {
                            val origin = error.module?.let { namespace ->
                                result.modules.firstOrNull { it.namespace == namespace }?.source
                            } ?: source
                            val position = origin.position(error.start)
                            System.err.println("${origin.path}:${position.line}:${position.column}: error: ${error.message}")
                        } else {
                            System.err.println("${source.path}: error: ${error.message}")
                        }
                        exitProcess(1)
                    }
                }
                else     -> {
                    System.err.println("Unknown backend: ${options.backend}")
                    exitProcess(2)
                }
            }
        }
        "repl" -> Repl().start()
        "build" -> {
            val options = buildOptions(args)
            val source = readSource(options.path) ?: exitProcess(2)
            val result = frontend(options.path).load(source)
            result.diagnostics.forEach { group -> printDiagnostics(group.source, group.diagnostics) }
            if (result.hasErrors) {
                exitProcess(1)
            }
            val backend = JvmBackend(result.program)
            try {
                val classes = backend.compile()
                val output = options.output ?: defaultJar(options.path)
                backend.buildJar(classes, result.rootMain, output)
                println("Built ${output.path}")
            } catch (error: JvmBackendException) {
                printBackendError(result.sourceOf(error.span) ?: source, error)
                exitProcess(1)
            }
        }
        "stdlib" -> {
            when (val action = args.getOrNull(1)) {
                "list" -> {
                    if (args.size > 2) {
                        System.err.println("stdlib list takes no arguments")
                        exitProcess(2)
                    }
                    print(stdlibListText())
                }
                "dump" -> {
                    val module = args.getOrNull(2)
                    if (module == null || args.size > 3) {
                        System.err.println("stdlib dump requires a module name")
                        exitProcess(2)
                    }
                    val text = stdlibDumpText(module)
                    if (text == null) {
                        System.err.println("Unknown stdlib module: $module")
                        exitProcess(1)
                    }
                    print(text)
                }
                null -> {
                    System.err.println("stdlib requires list or dump")
                    exitProcess(2)
                }
                else -> {
                    System.err.println("Unknown stdlib action: $action")
                    exitProcess(2)
                }
            }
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
        "core" -> {
            val path = requireFile(args, command)
            val source = readSource(path) ?: exitProcess(2)
            val result = frontend(path).load(source)
            result.diagnostics.forEach { group -> printDiagnostics(group.source, group.diagnostics) }
            if (result.hasErrors) {
                exitProcess(1)
            }
            println(CoreDumper().dump(result.program))
        }
        else -> {
            System.err.println("Unknown command: $command")
            printUsage()
            exitProcess(2)
        }
    }
}

private data class RunOptions(val path: String, val backend: String, val dumpClasses: String?, val checks: Boolean)

private fun runOptions(args: Array<String>): RunOptions {
    var path: String? = null
    var backend = "interp"
    var dumpClasses: String? = null
    var checks = true
    args.drop(1).forEach { argument ->
        when {
            argument.startsWith("--backend=")      -> backend = argument.substringAfter('=')
            argument.startsWith("--dump-classes=") -> dumpClasses = argument.substringAfter('=')
            argument == "--no-runtime-checks"      -> checks = false
            argument.startsWith("--")              -> {
                System.err.println("Unknown option: $argument")
                exitProcess(2)
            }
            path == null                           -> path = argument
            else                                   -> {
                System.err.println("Unexpected argument: $argument")
                exitProcess(2)
            }
        }
    }
    if (path == null) {
        System.err.println("run requires a .nat file path")
        exitProcess(2)
    }
    return RunOptions(path, backend, dumpClasses, checks)
}

private data class BuildOptions(val path: String, val output: File?)

private fun buildOptions(args: Array<String>): BuildOptions {
    var path: String? = null
    var output: File? = null
    args.drop(1).forEach { argument ->
        when {
            argument.startsWith("--output=") -> output = File(argument.substringAfter('='))
            argument.startsWith("--")         -> {
                System.err.println("Unknown option: $argument")
                exitProcess(2)
            }
            path == null                      -> path = argument
            else                              -> {
                System.err.println("Unexpected argument: $argument")
                exitProcess(2)
            }
        }
    }
    if (path == null) {
        System.err.println("build requires a .nat file path")
        exitProcess(2)
    }
    return BuildOptions(path, output)
}

private fun defaultJar(path: String): File {
    val source = File(path).absoluteFile
    return File(source.parentFile ?: File("."), source.nameWithoutExtension + ".jar")
}

internal fun stdlibListText(): String =
    Stdlib.namespaces().joinToString("\n", postfix = "\n")

internal fun stdlibDumpText(namespace: String): String? {
    val files = Stdlib.read(namespace)
    if (files.isEmpty()) return null
    return buildString {
        files.forEachIndexed { index, file ->
            if (index > 0) append('\n')
            append("--- ").append(file.path).append(" ---\n")
            append(file.text.trimEnd()).append('\n')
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

private fun readFile(file: File): SourceFile = readSourceFile(file)

private fun frontend(path: String): Frontend {
    val rootDir = File(path).absoluteFile.parentFile ?: File(".")
    val loader = ModuleLoader.directory(rootDir)
    return Frontend(catalog = SourceModuleCatalog(rootDir, loader::read), readModule = loader::read)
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

private fun printBackendError(source: SourceFile, error: JvmBackendException) {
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
          natsu check [--json] <file.nat>
                                   lex, parse, resolve and type check (JSON diagnostics)
          natsu run [--backend=interp|jvm] [--no-runtime-checks] [--dump-classes=<dir>] <file.nat>
                                   check and run main
          natsu repl               interactive expressions and declarations
          natsu build [--output=<jar>] <file.nat>
                                   compile to an executable jar
          natsu stdlib list         list bundled standard library modules
          natsu stdlib dump <module>
                                   print a bundled module's sources
          natsu parse <file.nat>   print AST
          natsu core <file.nat>    print typed ANF core
          natsu --version
        """.trimIndent(),
    )
}

private val Diagnostic.isError: Boolean
    get() = warningLevel == WarningLevel.ERROR