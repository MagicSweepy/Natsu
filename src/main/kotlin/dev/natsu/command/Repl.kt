package dev.natsu.command

import dev.natsu.core.CoreLoweringException
import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.DiagnosticRenderer
import dev.natsu.diagnostic.WarningLevel
import dev.natsu.runtime.Interpreter
import dev.natsu.runtime.RuntimeError
import dev.natsu.scope.Resolve
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ModuleAST
import dev.natsu.syntax.ParseResult
import dev.natsu.syntax.Syntax
import dev.natsu.type.TypeCheck
import dev.natsu.type.TypeCheckResult
import dev.natsu.type.TypePrinter
import java.io.BufferedReader
import java.io.InputStreamReader

class Repl(private val input: BufferedReader = BufferedReader(InputStreamReader(System.`in`))) {
    private val declarations = StringBuilder()

    fun start() {
        println("Natsu REPL (M3). Type :quit to exit.")
        while (true) {
            print("natsu> ")
            System.out.flush()
            val line = input.readLine() ?: break
            val text = line.trim()
            when (text) {
                ""            -> Unit
                ":quit", ":q" -> return
                ":help"       -> println("Enter declarations or expressions. :quit exits.")
                else          -> evaluate(text)
            }
        }
    }

    private fun evaluate(text: String) {
        val standalone = parse(text)
        if (standalone != null && standalone.diagnostics.isEmpty() && standalone.module.declarations.isNotEmpty()) {
            declare(text)
        } else {
            evaluateExpression(text)
        }
    }

    private fun declare(text: String) {
        if (compile(declarations.toString() + text, printWarnings = true) != null) {
            declarations.append(text).append('\n')
        }
    }

    private fun evaluateExpression(text: String) {
        val compiled = compile("$declarations\nlet __repl = $text", printWarnings = true)
            ?: return
        try {
            val interpreter = Interpreter(compiled.module, System.out, input)
            interpreter.initialize()
            val value = interpreter.topLevel("__repl") ?: return
            val type = compiled.checked.inferred["__repl"]
            val renderedType = type?.let { " : ${TypePrinter.print(it)}" } ?: ""
            println("${interpreter.display(value)}$renderedType")
        } catch (error: RuntimeError) {
            printRuntimeError(compiled.source, error)
        } catch (error: CoreLoweringException) {
            printCoreError(compiled.source, error)
        }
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

    private fun parse(text: String): ParseResult? =
        Syntax.parse(SourceFile("repl.nat", text))

    private fun compile(text: String, printWarnings: Boolean): Compiled? {
        val source = SourceFile("repl.nat", text)
        val parsed = Syntax.parse(source)
        if (parsed.diagnostics.any { it.warningLevel == WarningLevel.ERROR }) {
            printDiagnostics(source, parsed.diagnostics)
            return null
        }
        val resolved = Resolve.resolve(source, parsed.module)
        if (resolved.diagnostics.any { it.warningLevel == WarningLevel.ERROR }) {
            printDiagnostics(source, resolved.diagnostics)
            return null
        }
        val checked = TypeCheck.check(resolved)
        if (checked.diagnostics.any { it.warningLevel == WarningLevel.ERROR }) {
            printDiagnostics(source, checked.diagnostics)
            return null
        }
        if (printWarnings) {
            printDiagnostics(source, checked.diagnostics)
        }
        return Compiled(source, parsed.module, checked)
    }

    private fun printDiagnostics(source: SourceFile, diagnostics: List<Diagnostic>) {
        diagnostics.forEach { diagnostic ->
            if (diagnostic.warningLevel == WarningLevel.WARNING || diagnostic.warningLevel == WarningLevel.ERROR) {
                System.err.println(DiagnosticRenderer.render(source, diagnostic))
            }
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

    private data class Compiled(val source: SourceFile, val module: ModuleAST, val checked: TypeCheckResult)
}