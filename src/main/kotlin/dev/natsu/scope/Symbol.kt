package dev.natsu.scope

import dev.natsu.syntax.Span
import dev.natsu.syntax.Visibility

data class Symbol(val name: String,
                  val kind: SymbolKind,
                  val span: Span,
                  val visibility: Visibility = Visibility.PUBLIC,
                  val namespace: String = "",
                  val module: String = "",
                  val file: String = "",
                  val owner: String? = null,
                  val isTopLevel: Boolean = false,
                  val isExtension: Boolean = false,
                  val isOperator: Boolean = false,
                  val isInfix: Boolean = false)
