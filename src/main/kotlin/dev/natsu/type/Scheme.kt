package dev.natsu.type

data class Scheme(val typeVars: List<TVar>,
                  val rowVars: List<RowVar>,
                  val type: Type)