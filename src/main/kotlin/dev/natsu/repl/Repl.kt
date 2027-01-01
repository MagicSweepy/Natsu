package dev.natsu.repl

import dev.natsu.compiler.StdlibPrelude
import dev.natsu.core.CoreInliner
import dev.natsu.core.CoreLowering
import dev.natsu.core.CoreLoweringException
import dev.natsu.core.CoreProgram
import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.DiagnosticRenderer
import dev.natsu.diagnostic.WarningLevel
import dev.natsu.runtime.Interpreter
import dev.natsu.runtime.RuntimeError
import dev.natsu.scope.ModuleTable
import dev.natsu.scope.Resolve
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ParseResult
import dev.natsu.syntax.Syntax
import dev.natsu.type.FunctionSignature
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
    private val pending = StringBuilder()
    private var declarationCount = 0
    private var namespace = ""
    private var signatures: Map<String, FunctionSignature> = emptyMap()
    private var program: CoreProgram = StdlibPrelude.program
    private var interpreter: Interpreter? = null
    private val preludeTable: ModuleTable by lazy {
        val scopes = StdlibPrelude.resolved.associate { it.moduleScope.namespace to it.moduleScope }
        if (scopes.isEmpty()) ModuleTable.EMPTY else ModuleTable(scopes)
    }

    fun start() {
        out.println("Natsu REPL (M3). Type :quit to exit.")
        while (true) {
            out.print(if (pending.isEmpty()) "natsu> " else "  ...> ")
            out.flush()
            val line = input.readLine()
            if (line == null) {
                if (pending.isNotEmpty()) {
                    err.println("repl.nat: error: incomplete declaration")
                }
                return
            }
            val text = line.trim()
            if (text == ":quit" || text == ":q") {
                return
            }
            if (text == ":help") {
                out.println("Enter declarations or expressions. :quit exits; :cancel drops a pending multi-line entry.")
                continue
            }
            if (pending.isNotEmpty() && text == ":cancel") {
                pending.setLength(0)
                continue
            }
            if (pending.isEmpty() && text.isEmpty()) {
                continue
            }
            pending.append(line).append('\n')
            if (incomplete(pending.toString())) {
                continue
            }
            val entry = pending.toString()
            pending.setLength(0)
            evaluate(entry)
        }
    }

    private fun incomplete(text: String): Boolean {
        val source = SourceFile("repl.nat", text)
        val parsed = Syntax.parse(source)
        if (parsed.diagnostics.any { it.warningLevel == WarningLevel.ERROR && it.message.contains("end of file") }) {
            return true
        }
        if (parsed.diagnostics.none { it.warningLevel == WarningLevel.ERROR }) {
            return false
        }
        val expression = Syntax.parse(SourceFile("repl.nat", "let __repl = $text"))
        return expression.diagnostics.any { it.warningLevel == WarningLevel.ERROR && it.message.contains("end of file") }
    }

    private fun evaluate(text: String) {
        val standalone = parse(text)
        if (standalone.diagnostics.isEmpty() &&
            (standalone.module.declarations.isNotEmpty() || standalone.module.namespace != null ||
                standalone.module.usings.isNotEmpty())) {
            declare(text)
        } else {
            evaluateExpression(text)
        }
    }

    private fun declare(text: String) {
        val source = SourceFile("repl.nat", declarations.toString() + text)
        val parsed = Syntax.parse(source)
        if (hasErrors(source, parsed.diagnostics)) {
            return
        }
        if (parsed.module.usings.isNotEmpty()) {
            val using = parsed.module.usings.first()
            err.println(DiagnosticRenderer.render(source, Diagnostic(WarningLevel.ERROR,
                                                                    "using is not supported in the REPL",
                                                                    using.span)))
            return
        }
        val declared = parsed.module.namespace?.name?.text ?: ""
        if (declarationCount > 0 && declared != namespace) {
            val span = parsed.module.namespace?.span ?: parsed.module.span
            err.println(DiagnosticRenderer.render(source, Diagnostic(WarningLevel.ERROR,
                                                                    "namespace must be declared before other declarations",
                                                                    span)))
            return
        }
        val resolved = Resolve.resolve(source, parsed.module, preludeTable,
                                       preludeNamespaces = StdlibPrelude.namespaces)
        if (hasErrors(source, resolved.diagnostics)) {
            return
        }
        val checked = TypeCheck.check(resolved, preludeTable, cached = signatures)
        if (hasErrors(source, checked.diagnostics)) {
            return
        }
        printDiagnostics(source, checked.diagnostics)
        val additions = parsed.module.declarations.drop(declarationCount)
        val lowered = try {
            CoreLowering(resolved, checked).lower(additions)
        } catch (error: CoreLoweringException) {
            printCoreError(source, error)
            return
        }
        val merged = CoreInliner(program.append(lowered)).run()
        val session = interpreter
        if (session == null) {
            val started = Interpreter(merged, out, input)
            try {
                started.initializeIncremental()
            } catch (error: RuntimeError) {
                printRuntimeError(source, error)
                return
            }
            interpreter = started
        } else {
            val before = session.initializedValueCount
            session.load(merged)
            try {
                session.initializeIncremental()
            } catch (error: RuntimeError) {
                session.rewindValues(before)
                session.load(program)
                printRuntimeError(source, error)
                return
            }
        }
        program = merged
        signatures = checked.signatures
        declarationCount = parsed.module.declarations.size
        namespace = declared
        declarations.append(text)
        if (!text.endsWith("\n")) {
            declarations.append('\n')
        }
    }

    private fun evaluateExpression(text: String) {
        val source = SourceFile("repl.nat", "$declarations\nlet __repl = $text")
        val parsed = Syntax.parse(source)
        if (hasErrors(source, parsed.diagnostics)) {
            return
        }
        val resolved = Resolve.resolve(source, parsed.module, preludeTable,
                                       preludeNamespaces = StdlibPrelude.namespaces)
        if (hasErrors(source, resolved.diagnostics)) {
            return
        }
        val checked = TypeCheck.check(resolved, preludeTable, cached = signatures)
        if (hasErrors(source, checked.diagnostics)) {
            return
        }
        printDiagnostics(source, checked.diagnostics)
        val additions = parsed.module.declarations.drop(declarationCount)
        val lowered = try {
            CoreLowering(resolved, checked).lower(additions)
        } catch (error: CoreLoweringException) {
            printCoreError(source, error)
            return
        }
        val transient = CoreInliner(program.append(lowered)).run()
        val session = interpreter
        if (session == null) {
            val started = Interpreter(transient, out, input)
            interpreter = started
            evaluateIn(started, checked, source)
            started.load(program)
        } else {
            session.load(transient)
            evaluateIn(session, checked, source)
            session.load(program)
        }
    }

    private fun evaluateIn(session: Interpreter, checked: TypeCheckResult, source: SourceFile) {
        try {
            session.initializeIncremental()
            val value = session.topLevel("__repl") ?: return
            val type = checked.inferred["__repl"]
            val renderedType = type?.let { " : ${TypePrinter.print(it)}" } ?: ""
            out.println("${session.display(value)}$renderedType")
        } catch (error: RuntimeError) {
            printRuntimeError(source, error)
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

    private fun parse(text: String): ParseResult = Syntax.parse(SourceFile("repl.nat", text))

    private fun hasErrors(source: SourceFile, diagnostics: List<Diagnostic>): Boolean {
        if (diagnostics.none { it.warningLevel == WarningLevel.ERROR }) {
            return false
        }
        printDiagnostics(source, diagnostics)
        return true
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
}