package dev.natsu.command

import dev.natsu.core.CoreLowering
import dev.natsu.core.CoreLoweringException
import dev.natsu.core.CoreProgram
import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.DiagnosticRenderer
import dev.natsu.diagnostic.WarningLevel
import dev.natsu.runtime.Interpreter
import dev.natsu.runtime.RuntimeError
import dev.natsu.scope.Resolve
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ParseResult
import dev.natsu.syntax.Syntax
import dev.natsu.type.TypeCheck
import dev.natsu.type.TypeCheckResult
import dev.natsu.type.TypePrinter
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintStream

class Repl(private val input: BufferedReader = BufferedReader(InputStreamReader(System.`in`)),
           private val out: PrintStream = System.out,
           private val err: PrintStream = System.err) {
    private val declarations = StringBuilder()
    private var interpreter: Interpreter? = null

    fun start() {
        out.println("Natsu REPL (M3). Type :quit to exit.")
        while (true) {
            out.print("natsu> ")
            out.flush()
            val line = input.readLine() ?: break
            val text = line.trim()
            when (text) {
                ""            -> Unit
                ":quit", ":q" -> return
                ":help"       -> out.println("Enter declarations or expressions. :quit exits.")
                else          -> evaluate(text)
            }
        }
    }

    private fun evaluate(text: String) {
        val standalone = parse(text)
        if (standalone != null && standalone.diagnostics.isEmpty() &&
            (standalone.module.declarations.isNotEmpty() || standalone.module.namespace != null)) {
            declare(text)
        } else {
            evaluateExpression(text)
        }
    }

    private fun declare(text: String) {
        val compiled = compile(declarations.toString() + text, printWarnings = true) ?: return
        val session = interpreter
        if (session == null) {
            val started = Interpreter(compiled.program, out, input)
            try {
                started.initializeIncremental()
            } catch (error: RuntimeError) {
                printRuntimeError(compiled.source, error)
                return
            }
            interpreter = started
        } else {
            val before = session.initializedValueCount
            session.load(compiled.program)
            try {
                session.initializeIncremental()
            } catch (error: RuntimeError) {
                session.rewindValues(before)
                printRuntimeError(compiled.source, error)
                return
            }
        }
        declarations.append(text).append('\n')
    }

    private fun evaluateExpression(text: String) {
        val compiled = compile("$declarations\nlet __repl = $text", printWarnings = true) ?: return
        val session = interpreter
        if (session == null) {
            val started = Interpreter(compiled.program, out, input)
            interpreter = started
            evaluateIn(started, compiled)
        } else {
            session.load(compiled.program)
            evaluateIn(session, compiled)
        }
    }

    private fun evaluateIn(session: Interpreter, compiled: Compiled) {
        try {
            session.initializeIncremental()
            val value = session.topLevel("__repl") ?: return
            val type = compiled.checked.inferred["__repl"]
            val renderedType = type?.let { " : ${TypePrinter.print(it)}" } ?: ""
            out.println("${session.display(value)}$renderedType")
        } catch (error: RuntimeError) {
            printRuntimeError(compiled.source, error)
        } finally {
            session.discardValue("__repl")
        }
    }

    private fun printCoreError(source: SourceFile, error: CoreLoweringException) {
        val span = error.span
        if (span == null) {
            err.println("${source.path}: error: ${error.message}")
            return
        }
        val position = source.position(span.start)
        err.println("${source.path}:${position.line}:${position.column}: error: ${error.message}")
    }

    private fun parse(text: String): ParseResult? = Syntax.parse(SourceFile("repl.nat", text))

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
        val program = try {
            CoreLowering(resolved, checked).lower()
        } catch (error: CoreLoweringException) {
            printCoreError(source, error)
            return null
        }
        return Compiled(source, checked, program)
    }

    private fun printDiagnostics(source: SourceFile, diagnostics: List<Diagnostic>) {
        diagnostics.forEach { diagnostic ->
            if (diagnostic.warningLevel == WarningLevel.WARNING || diagnostic.warningLevel == WarningLevel.ERROR) {
                err.println(DiagnosticRenderer.render(source, diagnostic))
            }
        }
    }

    private fun printRuntimeError(source: SourceFile, error: RuntimeError) {
        val span = error.span
        if (span == null) {
            err.println("${source.path}: error: ${error.message}")
            return
        }
        val position = source.position(span.start)
        err.println("${source.path}:${position.line}:${position.column}: error: ${error.message}")
    }

    private data class Compiled(val source: SourceFile, val checked: TypeCheckResult, val program: CoreProgram)
}