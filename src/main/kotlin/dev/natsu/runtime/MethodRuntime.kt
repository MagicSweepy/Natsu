package dev.natsu.runtime

import dev.natsu.syntax.Expr

class MethodRuntime(val name: String,
                    val params: List<RuntimeParameter>,
                    val body: Expr)