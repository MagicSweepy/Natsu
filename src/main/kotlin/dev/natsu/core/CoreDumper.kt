package dev.natsu.core

import dev.natsu.syntax.ConstructorPattern
import dev.natsu.syntax.LiteralPattern
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.TuplePattern
import dev.natsu.syntax.VariablePattern
import dev.natsu.syntax.WildcardPattern
import dev.natsu.type.RowVar
import dev.natsu.type.TVar
import dev.natsu.type.TypePrinter

class CoreDumper {
    private val builder = StringBuilder()
    private var indent = 0

    fun dump(program: CoreProgram): String {
        line("core")
        indent++
        program.values.forEach { value ->
            line("value ${value.name}: ${TypePrinter.print(value.type)}")
            indent++
            dumpExpr(value.value)
            indent--
        }
        program.functions.forEach { dumpFunction(it) }
        indent--
        return builder.toString().trimEnd()
    }

    private fun dumpFunction(function: CFunction) {
        val params = function.params.joinToString(", ") { "${it.name}: ${TypePrinter.print(it.type)}" }
        val typeParams = if (function.typeParams.isEmpty()) "" else function.typeParams.joinToString(", ", "[", "]") { typeParam(it) }
        line("def ${function.name}$typeParams($params): ${TypePrinter.print(function.resultType)} @${TypePrinter.printRow(function.row)}")
        if (function.rowParams.isNotEmpty()) {
            line("rows ${function.rowParams.joinToString(", ") { rowParam(it) }}")
        }
        indent++
        dumpExpr(function.body)
        indent--
    }

    private fun dumpExpr(expression: CExpr) {
        when (expression) {
            is CAtomExpr    -> line("atom ${atomText(expression.atom)}")
            is CLet         -> {
                line("let ${expression.name}: ${TypePrinter.print(expression.value.type)}")
                indent++
                dumpExpr(expression.value)
                dumpExpr(expression.body)
                indent--
            }
            is CSeq         -> {
                line("seq")
                indent++
                dumpExpr(expression.head)
                dumpExpr(expression.tail)
                indent--
            }
            is CIf          -> {
                line("if")
                indent++
                line("condition ${atomText(expression.condition)}")
                dumpExpr(expression.thenBranch)
                dumpExpr(expression.elseBranch)
                indent--
            }
            is CApply       -> {
                line("apply ${atomText(expression.callee)}")
                indent++
                expression.arguments.forEach { line("arg ${atomText(it)}") }
                indent--
            }
            is CTuple       -> {
                line("tuple ${TypePrinter.print(expression.type)}")
                indent++
                expression.elements.forEach { line(atomText(it)) }
                indent--
            }
            is CSelect      -> {
                line("select ${expression.name} : ${TypePrinter.print(expression.type)}")
                indent++
                line(atomText(expression.receiver))
                indent--
            }
            is CIndex       -> {
                line("index ${expression.index} : ${TypePrinter.print(expression.type)}")
                indent++
                line(atomText(expression.receiver))
                indent--
            }
            is CUnary       -> line("unary ${expression.operator.symbol} ${atomText(expression.operand)}")
            is CBinary      -> line("binary ${expression.operator.symbol} ${atomText(expression.left)} ${atomText(expression.right)}")
            is CMatch       -> {
                line("match ${atomText(expression.scrutinee)}")
                indent++
                expression.branches.forEach { branch ->
                    line("branch ${patternText(branch.pattern)}")
                    indent++
                    branch.guard?.let { dumpExpr(it) }
                    dumpExpr(branch.body)
                    indent--
                }
                indent--
            }
            is CHandle      -> {
                line("handle")
                indent++
                dumpExpr(expression.action)
                expression.clauses.forEach { clause ->
                    line("clause ${clause.operation}(${clause.params.joinToString(", ")})")
                    indent++
                    dumpExpr(clause.body)
                    indent--
                }
                indent--
            }
            is CThrow       -> line("throw ${atomText(expression.value)}")
            is CCatch       -> {
                line("catch ${expression.binding}")
                indent++
                dumpExpr(expression.action)
                dumpExpr(expression.handler)
                indent--
            }
            is CStateGet    -> line("get ${expression.name} : ${TypePrinter.print(expression.type)}")
            is CStateSet    -> line("set ${expression.name} ${atomText(expression.value)}")
            is CStateLet    -> {
                line("state ${expression.name}")
                indent++
                dumpExpr(expression.initial)
                dumpExpr(expression.body)
                indent--
            }
            is CLetFun      -> {
                val params = expression.params.joinToString(", ") { "${it.name}: ${TypePrinter.print(it.type)}" }
                line("letfun ${expression.name}($params): ${TypePrinter.print(expression.resultType)} @${TypePrinter.printRow(expression.row)}")
                indent++
                dumpExpr(expression.body)
                dumpExpr(expression.rest)
                indent--
            }
        }
    }

    private fun atomText(atom: CAtom): String = when (atom) {
        is CUnitAtom       -> "()"
        is CIntAtom        -> atom.value.toString()
        is CDoubleAtom     -> atom.value.toString()
        is CBoolAtom       -> atom.value.toString()
        is CCharAtom       -> "'${atom.value}'"
        is CStringAtom     -> "\"" + atom.parts.joinToString("") { part ->
            when (part) {
                is CTextPart          -> part.text
                is CInterpolationPart -> "\${${atomText(part.atom)}}"
            }
        } + "\""
        is CVarAtom        -> atom.name
        is CLambdaAtom     -> "<lambda(${atom.params.joinToString(", ") { it.name }})>"
    }

    private fun patternText(pattern: Pattern?): String = when (pattern) {
        null                  -> "_"
        is WildcardPattern    -> "_"
        is VariablePattern    -> pattern.name
        is LiteralPattern     -> "<literal>"
        is ConstructorPattern -> pattern.name + if (pattern.arguments.isEmpty()) "" else pattern.arguments.joinToString(", ", "(", ")") {
            patternText(it)
        }
        is TuplePattern       -> pattern.elements.joinToString(", ", "(", ")") { patternText(it) }
        is OrPattern          -> pattern.alternatives.joinToString(" | ") { patternText(it) }
    }

    private fun typeParam(param: TVar): String = param.name ?: "t${param.id}"

    private fun rowParam(param: RowVar): String = param.name ?: "row${param.id}"

    private fun line(text: String) {
        repeat(indent) { builder.append("  ") }
        builder.append(text).append('\n')
    }
}
