package dev.natsu.type

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.syntax.BoolLiteralExpr
import dev.natsu.syntax.CharLiteralExpr
import dev.natsu.syntax.ConstructorPattern
import dev.natsu.syntax.Expr
import dev.natsu.syntax.FloatLiteralExpr
import dev.natsu.syntax.IntLiteralExpr
import dev.natsu.syntax.LiteralPattern
import dev.natsu.syntax.MatchExpr
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.StringInterpolationPart
import dev.natsu.syntax.StringLiteralExpr
import dev.natsu.syntax.StringTextPart
import dev.natsu.syntax.TuplePattern
import dev.natsu.syntax.UnitLiteralExpr
import dev.natsu.syntax.VariablePattern
import dev.natsu.syntax.WildcardPattern

class MatchChecker(private val universe: TypeUniverse,
                   private val diagnostics: DiagnosticPool) {
    private sealed interface Simple {
        data object Wild : Simple

        data class Ctor(val key: String, val arguments: List<Simple>) : Simple
    }

    private data class Shape(val key: String, val argumentTypes: List<Type>)

    private sealed interface Signature {
        data class Finite(val shapes: List<Shape>) : Signature

        data object Infinite : Signature
    }

    fun check(scrutinee: Type, expression: MatchExpr) {
        val types = listOf(scrutinee)
        val matrix = arrayListOf<List<Simple>>()
        var defaultCount = 0

        expression.branches.forEachIndexed { index, branch ->
            if (branch.pattern == null) {
                defaultCount++
                if (defaultCount > 1) {
                    diagnostics.error("Only one default branch is allowed", branch.span)
                }
                if (index != expression.branches.lastIndex) {
                    diagnostics.error("Default branch must be the last branch", branch.span)
                }
            }
            val alternatives = branch.pattern?.let { expand(it) } ?: listOf(Simple.Wild)
            val rows = alternatives.map { listOf(it) }
            val useful = rows.any { row -> isUseful(matrix, row, types) }
            if (!useful) {
                diagnostics.warning("this branch is unreachable", branch.span)
            }
            if (branch.guard == null) {
                matrix.addAll(rows)
            }
        }

        if (isUseful(matrix, listOf(Simple.Wild), types)) {
            diagnostics.error(missingMessage(scrutinee, matrix), expression.span)
        }
    }

    private fun isUseful(matrix: List<List<Simple>>, query: List<Simple>, types: List<Type>): Boolean {
        if (query.isEmpty())
            return matrix.isEmpty()
        // A fully wildcard row covers every query of the same width; without this the recursive
        // descent through self-referential enums (List) never terminates.
        if (matrix.any { row -> row.size >= query.size && row.all { it is Simple.Wild } })
            return false

        val head = query.first()
        val type = types.first()
        val tailQuery = query.drop(1)
        val tailTypes = types.drop(1)
        return when (head) {
            Simple.Wild      -> {
                when (val signature = signatureOf(type)) {
                    is Signature.Finite   -> signature.shapes.any { shape ->
                        isUseful(
                            specialize(matrix, shape),
                            List(shape.argumentTypes.size) { Simple.Wild } + tailQuery,
                            shape.argumentTypes + tailTypes,
                        )
                    }
                    is Signature.Infinite -> isUseful(defaultMatrix(matrix), tailQuery, tailTypes)
                }
            }
            is Simple.Ctor   -> {
                val shape = when (val signature = signatureOf(type)) {
                    is Signature.Finite   -> signature.shapes.firstOrNull { it.key == head.key } ?: return false
                    is Signature.Infinite -> Shape(head.key, emptyList())
                }
                if (head.arguments.size != shape.argumentTypes.size)
                    return false
                isUseful(
                    specialize(matrix, shape),
                    head.arguments + tailQuery,
                    shape.argumentTypes + tailTypes,
                )
            }
        }
    }

    private fun specialize(matrix: List<List<Simple>>, shape: Shape): List<List<Simple>> {
        val result = arrayListOf<List<Simple>>()
        matrix.forEach { row ->
            if (row.isEmpty())
                return@forEach
            when (val head = row.first()) {
                Simple.Wild      -> result.add(
                    List(shape.argumentTypes.size) { Simple.Wild } + row.drop(1),
                )
                is Simple.Ctor   -> {
                    if (head.key == shape.key) {
                        result.add(head.arguments + row.drop(1))
                    }
                }
            }
        }
        return result
    }

    private fun defaultMatrix(matrix: List<List<Simple>>): List<List<Simple>> =
        matrix.filter { it.isNotEmpty() && it.first() is Simple.Wild }.map { it.drop(1) }

    private fun signatureOf(type: Type): Signature = when (val pruned = TypeOps.prune(type)) {
        is TConst -> when (pruned.name) {
            "Bool" -> Signature.Finite(listOf(Shape("true", emptyList()), Shape("false", emptyList())))
            "Unit" -> Signature.Finite(listOf(Shape("unit", emptyList())))
            else   -> enumSignature(pruned.name, emptyList())
        }
        is TApp   -> {
            val owner = TypeOps.prune(pruned.const)
            if (owner is TConst)
                enumSignature(owner.name, pruned.args)
            else
                Signature.Infinite
        }
        is TTuple -> Signature.Finite(listOf(Shape("tuple", pruned.elements)))
        else      -> Signature.Infinite
    }

    private fun enumSignature(name: String, arguments: List<Type>): Signature {
        val enum = universe.enums[name] ?: return Signature.Infinite
        val parameterMap = if (enum.typeParams.size == arguments.size) {
            enum.typeParams.zip(arguments).toMap()
        } else {
            emptyMap()
        }
        val shapes = enum.cases.map { case ->
            Shape(case.name, case.fieldTypes.map { TypeOps.substitute(it, parameterMap, emptyMap()) })
        }
        return Signature.Finite(shapes)
    }

    private fun expand(pattern: Pattern): List<Simple> = when (pattern) {
        is WildcardPattern    -> listOf(Simple.Wild)
        is VariablePattern    -> listOf(Simple.Wild)
        is LiteralPattern     -> listOf(literal(pattern.expression))
        is ConstructorPattern -> cartesian(pattern.arguments.map { expand(it) }).map { arguments ->
            Simple.Ctor(pattern.name.substringAfterLast('.'), arguments)
        }
        is TuplePattern       -> cartesian(pattern.elements.map { expand(it) }).map { elements ->
            Simple.Ctor("tuple", elements)
        }
        is OrPattern          -> pattern.alternatives.flatMap { expand(it) }
    }

    private fun cartesian(parts: List<List<Simple>>): List<List<Simple>> {
        var result = listOf(emptyList<Simple>())
        parts.forEach { part ->
            result = result.flatMap { prefix -> part.map { prefix + it } }
        }
        return result
    }

    private fun literal(expression: Expr): Simple.Ctor = when (expression) {
        is BoolLiteralExpr   -> Simple.Ctor(if (expression.value) "true" else "false", emptyList())
        is UnitLiteralExpr   -> Simple.Ctor("unit", emptyList())
        is IntLiteralExpr    -> Simple.Ctor("int:${expression.raw.replace("_", "")}", emptyList())
        is FloatLiteralExpr  -> Simple.Ctor("float:${expression.raw.replace("_", "")}", emptyList())
        is CharLiteralExpr   -> Simple.Ctor("char:${expression.value.code}", emptyList())
        is StringLiteralExpr -> Simple.Ctor("string:${stringLiteral(expression)}", emptyList())
        else                 -> Simple.Ctor("literal:$expression", emptyList())
    }

    private fun stringLiteral(expression: StringLiteralExpr): String
        = expression.parts.joinToString("") { part ->
            when (part) {
                is StringTextPart          -> part.text
                is StringInterpolationPart -> part.expression.toString()
            }
        }

    private fun missingMessage(type: Type, matrix: List<List<Simple>>): String {
        val prefix = "match is not exhaustive"
        val signature = signatureOf(type)
        if (signature is Signature.Finite) {
            val covered = matrix.mapNotNull { row ->
                (row.firstOrNull() as? Simple.Ctor)?.key
            }.toSet()
            val missing = signature.shapes.firstOrNull { it.key !in covered }
            if (missing != null) {
                return "$prefix: missing case ${missing.key} for ${TypePrinter.print(type)}"
            }
        }
        return "$prefix; add a default branch"
    }
}
