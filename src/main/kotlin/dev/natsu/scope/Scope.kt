package dev.natsu.scope

class Scope(private val parent: Scope?) {
    private val symbols = linkedMapOf<String, Symbol>()

    fun define(symbol: Symbol): Boolean = symbols.putIfAbsent(symbol.name, symbol) == null

    fun lookup(name: String): Symbol? = symbols[name] ?: parent?.lookup(name)

    fun lookupLocal(name: String): Symbol? = symbols[name]

    fun lookupLocalAll(): List<Symbol> = symbols.values.toList()
}
