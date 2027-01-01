package dev.natsu.test

import dev.natsu.backend.JvmBackend
import dev.natsu.compiler.Frontend
import dev.natsu.compiler.StdlibPrelude
import dev.natsu.repl.Repl
import dev.natsu.core.CoreInliner
import dev.natsu.core.CoreLowering
import dev.natsu.core.CoreProgram
import dev.natsu.diagnostic.Diagnostic
import dev.natsu.diagnostic.WarningLevel
import dev.natsu.runtime.Interpreter
import dev.natsu.runtime.RuntimeError
import dev.natsu.scope.ModuleTable
import dev.natsu.scope.Resolve
import dev.natsu.scope.ResolveResult
import dev.natsu.source.SourceFile
import dev.natsu.syntax.ParseResult
import dev.natsu.syntax.Syntax
import dev.natsu.type.TypeCheck
import dev.natsu.type.TypeCheckResult
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.io.StringReader
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

object TestPlatform {
    data class Run(val output: String, val error: RuntimeError? = null)

    data class Transcript(val out: String, val err: String)

    fun parse(text: String, path: String = "test.nat"): ParseResult =
        Syntax.parse(SourceFile(path, text))

    fun resolve(text: String,
                path: String = "test.nat",
                libraries: List<ResolveResult> = emptyList()): ResolveResult {
        val source = SourceFile(path, text)
        val parsed = Syntax.parse(source)
        return Resolve.resolve(source, parsed.module, table(libraries),
                               preludeNamespaces = StdlibPrelude.namespaces)
    }

    fun check(text: String,
              path: String = "test.nat",
              libraries: List<ResolveResult> = emptyList()): TypeCheckResult {
        val source = SourceFile(path, text)
        val parsed = Syntax.parse(source)
        assertNoErrors(parsed.diagnostics)
        val table = table(libraries)
        val resolved = Resolve.resolve(source, parsed.module, table,
                                       preludeNamespaces = StdlibPrelude.namespaces)
        assertNoErrors(resolved.diagnostics)
        return TypeCheck.check(resolved, table)
    }

    fun lower(text: String, path: String = "test.nat"): CoreProgram {
        val source = SourceFile(path, text)
        val parsed = Syntax.parse(source)
        assertNoErrors(parsed.diagnostics)
        val table = table(emptyList())
        val resolved = Resolve.resolve(source, parsed.module, table,
                                       preludeNamespaces = StdlibPrelude.namespaces)
        assertNoErrors(resolved.diagnostics)
        val checked = TypeCheck.check(resolved, table)
        assertNoErrors(checked.diagnostics)
        return CoreInliner(StdlibPrelude.program.append(CoreLowering(resolved, checked).lower())).run()
    }

    fun load(sources: Map<String, String>, root: String): Frontend.LoadResult {
        val loader = Frontend { namespace -> listOfNotNull(sources[namespace]?.let { SourceFile("$namespace.nat", it) }) }
        return loader.load(SourceFile("$root.nat", sources.getValue(root)))
    }

    fun run(text: String, input: String = ""): Run {
        val source = SourceFile("test.nat", text)
        val parsed = Syntax.parse(source)
        assertNoErrors(parsed.diagnostics)
        val table = table(emptyList())
        val resolved = Resolve.resolve(source, parsed.module, table,
                                       preludeNamespaces = StdlibPrelude.namespaces)
        assertNoErrors(resolved.diagnostics)
        val checked = TypeCheck.check(resolved, table)
        assertNoErrors(checked.diagnostics)
        val program = CoreInliner(StdlibPrelude.program.append(CoreLowering(resolved, checked).lower())).run()
        val bytes = ByteArrayOutputStream()
        val out = PrintStream(bytes, true, "UTF-8")
        val interpreter = Interpreter(program, out, BufferedReader(StringReader(input)))
        val error = try {
            interpreter.execute()
            null
        } catch (failure: RuntimeError) {
            failure
        }
        return Run(output(bytes), error)
    }

    fun runModule(sources: Map<String, String>, root: String, input: String = ""): Run {
        val loaded = load(sources, root)
        assertNoErrors(loaded)
        val bytes = ByteArrayOutputStream()
        val out = PrintStream(bytes, true, "UTF-8")
        val interpreter = Interpreter(loaded.program, out, BufferedReader(StringReader(input)))
        val error = try {
            interpreter.execute(loaded.rootMain)
            null
        } catch (failure: RuntimeError) {
            failure
        }
        return Run(output(bytes), error)
    }

    fun runExpectingError(text: String, input: String = ""): RuntimeError {
        val run = run(text, input)
        return assertNotNull(run.error, "expected a runtime error")
    }

    fun runExpectingError(loaded: Frontend.LoadResult): RuntimeError {
        assertNoErrors(loaded)
        val interpreter = Interpreter(loaded.program,
                                      PrintStream(ByteArrayOutputStream(), true, "UTF-8"),
                                      BufferedReader(StringReader("")))
        return try {
            interpreter.execute(loaded.rootMain)
            error("expected a runtime error")
        } catch (failure: RuntimeError) {
            failure
        }
    }

    fun repl(vararg lines: String): Transcript {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val input = BufferedReader(StringReader(lines.joinToString("\n") + "\n"))
        Repl(input, PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")).start()
        return Transcript(out.toString("UTF-8"), err.toString("UTF-8"))
    }

    fun fixture(path: String): String =
        TestPlatform::class.java.classLoader.getResourceAsStream(path)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error("missing fixture '$path'")

    fun example(name: String): String = File("examples/$name.nat").readText(Charsets.UTF_8)

    fun runExample(name: String, input: String = ""): Run = run(example(name), input)

    fun runJvm(text: String, input: String = ""): Run = runJvmProgram(lower(text), null, input)

    fun runJvmModule(sources: Map<String, String>, root: String, input: String = ""): Run {
        val loaded = load(sources, root)
        assertNoErrors(loaded)
        return runJvmProgram(loaded.program, loaded.rootMain, input)
    }

    fun runJvmExample(name: String, input: String = ""): Run = runJvmProgram(lower(example(name)), null, input)

    fun compileJvm(text: String): Map<String, ByteArray> = JvmBackend(lower(text)).compile()

    fun runLoaded(loaded: Frontend.LoadResult, input: String = ""): Run {
        val savedOut = System.out
        val savedIn = System.`in`
        val bytes = ByteArrayOutputStream()
        System.setOut(PrintStream(bytes, true, "UTF-8"))
        System.setIn(ByteArrayInputStream(input.toByteArray(Charsets.UTF_8)))
        try {
            Interpreter(loaded.program).execute(loaded.rootMain)
        } finally {
            System.setOut(savedOut)
            System.setIn(savedIn)
        }
        return Run(output(bytes))
    }

    fun runJvmProgram(program: CoreProgram, main: String?, input: String = ""): Run {
        val backend = JvmBackend(program)
        val classes = backend.compile()
        val savedOut = System.out
        val savedIn = System.`in`
        val bytes = ByteArrayOutputStream()
        System.setOut(PrintStream(bytes, true, "UTF-8"))
        System.setIn(ByteArrayInputStream(input.toByteArray(Charsets.UTF_8)))
        try {
            backend.run(classes, main)
        } finally {
            System.setOut(savedOut)
            System.setIn(savedIn)
        }
        return Run(output(bytes))
    }

    fun assertSnapshot(path: String, actual: String) {
        val normalized = actual.replace("\r\n", "\n").trimEnd()
        val file = if (path.startsWith("examples/")) File(path) else File("src/test/resources/$path")
        if (System.getenv("NATSU_UPDATE_SNAPSHOTS") == "1") {
            file.parentFile?.mkdirs()
            file.writeText(normalized + "\n", Charsets.UTF_8)
            return
        }
        val expected = if (file.isFile) file.readText(Charsets.UTF_8) else fixture(path)
        assertEquals(expected.replace("\r\n", "\n").trimEnd(), normalized, "snapshot mismatch: $path")
    }

    fun sources(vararg entries: Pair<String, String>): Map<String, String> =
        entries.toMap()

    fun assertNoErrors(diagnostics: List<Diagnostic>) {
        val errors = diagnostics.filter { it.warningLevel == WarningLevel.ERROR }
        assertTrue(errors.isEmpty(), errors.joinToString("\n") { it.message })
    }

    fun assertNoErrors(result: Frontend.LoadResult) {
        assertNoErrors(result.diagnostics.flatMap { it.diagnostics })
    }

    fun assertNoDiagnostics(diagnostics: List<Diagnostic>) {
        assertTrue(diagnostics.isEmpty(), diagnostics.joinToString("\n") { it.message })
    }

    fun assertWarning(diagnostics: List<Diagnostic>, message: String) {
        assertTrue(
            diagnostics.any { it.warningLevel == WarningLevel.WARNING && it.message.contains(message) },
            "expected warning '$message', got ${diagnostics.map { it.message }}",
        )
    }

    fun assertDiagnostic(diagnostics: List<Diagnostic>, message: String) {
        assertTrue(
            diagnostics.any { it.message.contains(message) },
            "expected '$message', got ${diagnostics.map { it.message }}",
        )
    }

    fun assertOutput(run: Run, expected: String) {
        assertEquals(expected, run.output)
    }

    fun assertRuntimeError(run: Run, message: String) {
        val error = assertNotNull(run.error, "expected a runtime error")
        assertTrue(error.message?.contains(message) == true, "expected runtime error '$message', got '${error.message}'")
    }

    fun occurrences(text: String, needle: String): Int
        = Regex(Regex.escape(needle)).findAll(text).count()

    private fun table(libraries: List<ResolveResult>): ModuleTable {
        val scopes = linkedMapOf<String, dev.natsu.scope.ModuleScope>()
        StdlibPrelude.resolved.forEach { scopes[it.moduleScope.namespace] = it.moduleScope }
        libraries.forEach { scopes[it.moduleScope.namespace] = it.moduleScope }
        return if (scopes.isEmpty()) ModuleTable.EMPTY else ModuleTable(scopes)
    }

    private fun output(bytes: ByteArrayOutputStream): String
        = bytes.toString("UTF-8").replace("\r\n", "\n")
}
