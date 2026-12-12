package dev.natsu.core

import dev.natsu.type.RowVar
import dev.natsu.type.TVar
import dev.natsu.type.TypePrinter

class CoreDumper {
    private val builder = StringBuilder()
    private var indent = 0

    fun dump(program: CoreProgram): String {
        line("core")
        indent++
        program.values.forEach { dumpValue(it) }
        program.functions.forEach { dumpFunction(it) }
        program.classes.forEach { dumpClass(it) }
        program.traits.forEach { dumpTrait(it) }
        program.enums.forEach { dumpEnum(it) }
        program.effects.forEach { dumpEffect(it) }
        program.objects.forEach { dumpObject(it) }
        program.exposes.forEach { dumpExpose(it) }
        indent--
        return builder.toString().trimEnd()
    }

    private fun dumpValue(value: CValue) {
        value.pattern?.let { pattern ->
            line("value-pattern ${patternText(pattern)}: ${TypePrinter.print(value.type)}")
        } ?: line("value ${value.name}: ${TypePrinter.print(value.type)}")
        indent++
        dumpExpr(value.value)
        indent--
    }

    private fun dumpFunction(function: CFunction) {
        val params = function.params.joinToString(", ") { param(it) }
        val typeParams = if (function.typeParams.isEmpty()) "" else function.typeParams.joinToString(", ", "[", "]") { typeParam(it) }
        line("def ${function.name}$typeParams($params): ${TypePrinter.print(function.resultType)} @${TypePrinter.printRow(function.row)}")
        if (function.rowParams.isNotEmpty()) {
            line("rows ${function.rowParams.joinToString(", ") { rowParam(it) }}")
        }
        indent++
        dumpExpr(function.body)
        indent--
    }

    private fun dumpClass(type: CClass) {
        val params = type.params.joinToString(", ") { parameter ->
            (if (parameter.isField) "let " else "") + parameter.name + describe(parameter.type, parameter.byName)
        }
        val header = StringBuilder("class ${type.name}($params)")
        type.parent?.let { parent ->
            header.append(" :: ").append(parent.name)
        }
        if (type.traits.isNotEmpty())
            header.append(" :: ").append(type.traits.joinToString(", "))
        line(header.toString())
        indent++
        type.parent?.arguments?.forEach { argument ->
            line("parent-arg")
            indent++
            dumpExpr(argument)
            indent--
        }
        type.fields.forEach { field ->
            val lazyMarker = if (field.lazy) "lazy " else ""
            line("${lazyMarker}field ${field.name}: ${TypePrinter.print(field.type)}")
            indent++
            dumpExpr(field.initializer)
            indent--
        }
        type.methods.forEach { dumpMethod(it) }
        indent--
    }

    private fun dumpTrait(type: CTrait) {
        line("trait ${type.name}")
        indent++
        type.methods.forEach { dumpMethod(it) }
        indent--
    }

    private fun dumpEnum(type: CEnum) {
        val header = if (type.traits.isEmpty()) "enum ${type.name}" else "enum ${type.name} :: ${type.traits.joinToString(", ")}"
        line(header)
        indent++
        type.cases.forEach { case ->
            val fields = case.fields.joinToString(", ") { param(it) }
            line("case ${case.name}($fields)")
        }
        type.methods.forEach { dumpMethod(it) }
        indent--
    }

    private fun dumpEffect(type: CEffect) {
        line("effect ${type.name}")
        indent++
        type.operations.forEach { operation ->
            line("op ${operation.name}/${operation.arity}")
        }
        indent--
    }

    private fun dumpObject(type: CObject) {
        val header = StringBuilder("object ${type.name}")
        type.parent?.let { parent -> header.append(" :: ").append(parent.name) }
        if (type.traits.isNotEmpty())
            header.append(" :: ").append(type.traits.joinToString(", "))
        line(header.toString())
        indent++
        type.parent?.arguments?.forEach { argument ->
            line("parent-arg")
            indent++
            dumpExpr(argument)
            indent--
        }
        type.fields.forEach { field ->
            val lazyMarker = if (field.lazy) "lazy " else ""
            line("${lazyMarker}field ${field.name}: ${TypePrinter.print(field.type)}")
            indent++
            dumpExpr(field.initializer)
            indent--
        }
        type.methods.forEach { dumpMethod(it) }
        indent--
    }

    private fun dumpExpose(type: CExpose) {
        val params = type.params.joinToString(", ") { param(it) }
        val listMarker = if (type.hasParameterList) "(...)" else ""
        line("expose ${type.name}$listMarker($params)")
        indent++
        type.members.forEach { dumpMethod(it) }
        indent--
    }

    private fun dumpMethod(method: CMethod) {
        val params = method.params.joinToString(", ") { param(it) }
        val typeParams = if (method.typeParams.isEmpty()) "" else method.typeParams.joinToString(", ", "[", "]") { typeParam(it) }
        line("def ${method.name}$typeParams($params): ${TypePrinter.print(method.resultType)} @${TypePrinter.printRow(method.row)}")
        indent++
        dumpExpr(method.body)
        indent--
    }

    private fun dumpExpr(expression: CExpr) {
        when (expression) {
            is CAtomExpr        -> line("atom ${atomText(expression.atom)}")
            is CLet             -> {
                line("let ${expression.name}: ${TypePrinter.print(expression.value.type)}")
                indent++
                dumpExpr(expression.value)
                dumpExpr(expression.body)
                indent--
            }
            is CLazyLet         -> {
                line("lazy let ${expression.name}: ${TypePrinter.print(expression.value.type)}")
                indent++
                dumpExpr(expression.value)
                dumpExpr(expression.body)
                indent--
            }
            is CLetPattern      -> {
                line("let-pattern ${patternText(expression.pattern)}")
                indent++
                dumpExpr(expression.value)
                dumpExpr(expression.body)
                indent--
            }
            is CSeq             -> {
                line("seq")
                indent++
                dumpExpr(expression.head)
                dumpExpr(expression.tail)
                indent--
            }
            is CIf              -> {
                line("if")
                indent++
                line("condition ${atomText(expression.condition)}")
                dumpExpr(expression.thenBranch)
                dumpExpr(expression.elseBranch)
                indent--
            }
            is CApply           -> {
                line("apply ${atomText(expression.callee)}")
                indent++
                expression.arguments.forEach { argument ->
                    when (argument) {
                        is CStrictArgument   -> line("arg ${atomText(argument.atom)}")
                        is CDeferredArgument -> {
                            line("arg-by-name")
                            indent++
                            dumpExpr(argument.expression)
                            indent--
                        }
                    }
                }
                indent--
            }
            is CTuple           -> {
                line("tuple ${TypePrinter.print(expression.type)}")
                indent++
                expression.elements.forEach { line(atomText(it)) }
                indent--
            }
            is CSelect          -> {
                line("select ${expression.name} : ${TypePrinter.print(expression.type)}")
                indent++
                line(atomText(expression.receiver))
                indent--
            }
            is CIndex           -> {
                line("index ${expression.index} : ${TypePrinter.print(expression.type)}")
                indent++
                line(atomText(expression.receiver))
                indent--
            }
            is CUnary           -> line("unary ${expression.operator.symbol} ${atomText(expression.operand)}")
            is CBinary          -> line("binary ${expression.operator.symbol} ${atomText(expression.left)} ${atomText(expression.right)}")
            is CMatch           -> {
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
            is CHandle          -> {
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
            is CThrow           -> line("throw ${atomText(expression.value)}")
            is CCatch           -> {
                line("catch ${expression.binding}")
                indent++
                dumpExpr(expression.action)
                dumpExpr(expression.handler)
                indent--
            }
            is CStateGet        -> line("get ${expression.name} : ${TypePrinter.print(expression.type)}")
            is CStateSet        -> line("set ${expression.name} ${atomText(expression.value)}")
            is CStateLet        -> {
                line("state ${expression.name}")
                indent++
                dumpExpr(expression.initial)
                dumpExpr(expression.body)
                indent--
            }
            is CForce           -> line("force ${atomText(expression.target)}")
            is CObjectLiteral   -> {
                line("object ${expression.name}")
                indent++
                expression.parent?.let { parent ->
                    line("parent ${parent.name}")
                    indent++
                    parent.arguments.forEach { dumpExpr(it) }
                    indent--
                }
                expression.fields.forEach { field ->
                    line("field ${field.name}: ${TypePrinter.print(field.type)}")
                    indent++
                    dumpExpr(field.initializer)
                    indent--
                }
                expression.methods.forEach { dumpMethod(it) }
                indent--
            }
            is CExposeLiteral   -> {
                line("expose ${expression.name}")
                indent++
                expression.members.forEach { dumpMethod(it) }
                indent--
            }
            is CLetFun          -> {
                val params = expression.params.joinToString(", ") { param(it) }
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
        is CSelfAtom       -> "self"
        is CLambdaAtom     -> "<lambda(" + atom.params.joinToString(", ") { it.name } + ")>"
        is CSuperAtom      -> "<super${atom.traitName?.let { "[$it]" } ?: ""}>"
    }

    private fun patternText(pattern: CPattern?): String = when (pattern) {
        null                     -> "_"
        CWildcardPattern         -> "_"
        is CVarPattern           -> pattern.name
        is CLiteralPattern       -> atomText(pattern.atom)
        is CCtorPattern          -> pattern.name + if (pattern.arguments.isEmpty()) "" else pattern.arguments.joinToString(", ", "(", ")") {
            patternText(it)
        }
        is CTuplePattern         -> pattern.elements.joinToString(", ", "(", ")") { patternText(it) }
        is COrPattern            -> pattern.alternatives.joinToString(" | ") { patternText(it) }
    }

    private fun param(param: CParam): String = param.name + describe(param.type, param.byName)

    private fun describe(type: dev.natsu.type.Type, byName: Boolean): String
        = (if (byName) " => " else ": ") + TypePrinter.print(type)

    private fun typeParam(variable: TVar): String = variable.name ?: "t${variable.id}"

    private fun rowParam(variable: RowVar): String = variable.name ?: "row${variable.id}"

    private fun line(text: String) {
        repeat(indent) { builder.append("  ") }
        builder.append(text).append('\n')
    }
}