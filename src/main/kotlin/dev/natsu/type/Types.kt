package dev.natsu.type

class TVar(val id: Int, val name: String?, var level: Int, val kind: Kind, val rigid: Boolean = false) : Type {
    var binding: Type? = null
    var inferred: Boolean = false
    var wildcard: Boolean = false

    override fun toString(): String = name ?: "t$id"
}

data class TConst(val name: String, val kind: Kind = Star) : Type

data class TApp(val const: Type, val args: List<Type>) : Type

data class TFun(val params: List<Type>, val result: Type, val row: Row) : Type

data class TTuple(val elements: List<Type>) : Type

data class TLambda(val params: List<TVar>, val body: Type) : Type