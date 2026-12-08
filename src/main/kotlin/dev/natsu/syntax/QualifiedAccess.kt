package dev.natsu.syntax

fun qualifiedPath(expression: Expr): List<String>? = when (expression) {
    is VariableExpr    -> listOf(expression.name)
    is FieldAccessExpr -> qualifiedPath(expression.receiver)?.plus(expression.name)
    else               -> null
}