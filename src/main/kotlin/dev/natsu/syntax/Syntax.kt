package dev.natsu.syntax

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.source.SourceFile

object Syntax {
    fun parse(source: SourceFile): ParseResult {
        val diagnostics = DiagnosticPool()
        val tokens = Lexer(source, diagnostics).lex()
        val module = Parser(source, tokens, diagnostics).parseModule()
        return ParseResult(module, diagnostics.items)
    }
}
