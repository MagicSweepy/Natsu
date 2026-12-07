package dev.natsu.runtime

import dev.natsu.core.CExpr

data class ExposeMember(val params: List<RuntimeParameter>, val body: CExpr)