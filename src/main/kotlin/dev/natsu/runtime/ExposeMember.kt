package dev.natsu.runtime

import dev.natsu.syntax.Expr

data class ExposeMember(val params: List<RuntimeParameter>, val body: Expr)