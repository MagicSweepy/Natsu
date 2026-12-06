package dev.natsu.scope

import dev.natsu.syntax.Span

class ImportScope {
    private val values = linkedMapOf<String, MutableList<Symbol>>()
    private val types = linkedMapOf<String, MutableList<Symbol>>()

    var acceptsUnknownValues: Boolean = false
    var acceptsUnknownTypes: Boolean = false

    fun add(symbol: Symbol) {
        when (symbol.kind) {
            SymbolKind.TYPE,
            SymbolKind.CLASS,
            SymbolKind.TRAIT,
            SymbolKind.ENUM,
            SymbolKind.EFFECT -> addTo(types, symbol)
            else              -> addTo(values, symbol)
        }
    }

    fun addExternal(name: String, span: Span) {
        val symbol = Symbol(name, SymbolKind.EXTERNAL, span, namespace = "", module = "", file = "")
        addTo(values, symbol)
        addTo(types, symbol)
    }

    fun values(name: String): List<Symbol> = values[name].orEmpty()

    fun types(name: String): List<Symbol> = types[name].orEmpty()

    fun allValues(): List<Symbol> = values.values.flatten().distinct()

    fun allTypes(): List<Symbol> = types.values.flatten().distinct()

    private fun addTo(target: MutableMap<String, MutableList<Symbol>>, symbol: Symbol) {
        val list = target.getOrPut(symbol.name) { arrayListOf() }
        if (symbol !in list) {
            list.add(symbol)
        }
    }
}
