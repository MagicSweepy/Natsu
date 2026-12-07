package dev.natsu.runtime

import dev.natsu.core.CExpr
import dev.natsu.core.CMethod

class MethodRuntime(val name: String,
                    val params: List<RuntimeParameter>,
                    val body: CExpr) {
    constructor(method: CMethod) : this(method.name,
                                        method.params.map { RuntimeParameter(it.name, it.byName) },
                                        method.body)
}