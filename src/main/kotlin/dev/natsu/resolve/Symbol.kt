package dev.natsu.resolve

import dev.natsu.syntax.Span
import dev.natsu.syntax.Visibility

data class Symbol(val name: String,
                  val kind: SymbolKind,
                  val span: Span,
                  val visibility: Visibility = Visibility.PUBLIC)
