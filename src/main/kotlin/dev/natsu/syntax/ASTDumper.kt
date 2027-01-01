package dev.natsu.syntax

class ASTDumper {
    private val builder = StringBuilder()
    private var indent = 0

    fun dump(module: ModuleAST): String {
        line("module")
        indent++
        module.namespace?.let { line("namespace ${it.name.text}") }
        module.usings.forEach { dumpUsing(it) }
        module.declarations.forEach { dumpDecl(it) }
        indent--
        return builder.toString().trimEnd()
    }

    private fun dumpUsing(using: UsingDecl) {
        when {
            using.wildcard           -> line("using ${using.path.text}.*")
            using.names.isNotEmpty() -> line("using ${using.path.text}.{${using.names.joinToString(", ")}}")
            else                     -> line("using ${using.path.text}")
        }
    }

    private fun dumpDecl(decl: Decl) {
        when (decl) {
            is FunctionDecl -> dumpFunction(decl)
            is LetDecl      -> dumpLet(decl)
            is EffectDecl   -> dumpEffect(decl)
            is TraitDecl    -> dumpTrait(decl)
            is ClassDecl    -> dumpClass(decl)
            is ObjectDecl   -> dumpObject(decl)
            is ExposeDecl   -> dumpExpose(decl)
            is EnumDecl     -> dumpEnum(decl)
        }
    }

    private fun dumpFunction(decl: FunctionDecl) {
        val signature = buildString {
            append(modifiersText(decl.modifiers))
            append("def ")
            if (decl.receiverType != null) {
                append(typeParamsText(decl.typeParams))
                append(' ')
                append(typeText(decl.receiverType))
                append('.')
                append(decl.name)
            } else {
                append(decl.name)
                append(typeParamsText(decl.typeParams))
            }
            append(paramsText(decl.params))
            decl.returnType?.let { append(": ").append(typeText(it)) }
            decl.effect?.let { append(' ').append(effectText(it)) }
        }
        line(signature)
        if (decl.body != null) {
            indent++
            dumpExpr(decl.body)
            indent--
        }
    }

    private fun dumpLet(decl: LetDecl) {
        val prefix = buildString {
            append(modifiersText(decl.modifiers))
            append("let ")
            if (decl.pattern != null) {
                append(patternText(decl.pattern))
            } else {
                append(decl.name)
            }
            decl.type?.let { append(": ").append(typeText(it)) }
        }
        when {
            decl.byHandler != null   -> {
                line("$prefix by state(${inlineExpr(decl.byHandler.initial)})")
            }
            decl.initializer != null -> {
                line("$prefix =")
                indent++
                dumpExpr(decl.initializer)
                indent--
            }
            else                     -> line(prefix)
        }
    }

    private fun dumpEnum(decl: EnumDecl) {
        val header = buildString {
            append(modifiersText(decl.modifiers))
            append("enum ")
            append(decl.name)
            append(typeParamsText(decl.typeParams))
            if (decl.parents.isNotEmpty()) {
                append(" :: ")
                append(decl.parents.joinToString(", ") { parentText(it) })
            }
        }
        line(header)
        indent++
        decl.cases.forEach { case ->
            line("case " + caseText(case))
        }
        decl.members.forEach { dumpDecl(it) }
        indent--
    }

    private fun caseText(case: CaseDecl): String = buildString {
        append(case.name)
        if (case.fields.isNotEmpty()) {
            append(
                case.fields.joinToString(", ", prefix = "(", postfix = ")") { field ->
                    (field.name?.let { "$it: " } ?: "") + typeText(field.type)
                },
            )
        }
    }

    private fun dumpEffect(decl: EffectDecl) {
        line("effect ${decl.name}${typeParamsText(decl.typeParams)}")
        indent++
        decl.operations.forEach { operation ->
            line("operation ${operation.name}${paramsText(operation.params)}: " + typeText(operation.returnType))
        }
        indent--
    }

    private fun dumpTrait(decl: TraitDecl) {
        line("${modifiersText(decl.modifiers)}trait ${decl.name}${typeParamsText(decl.typeParams)}")
        indent++
        decl.members.forEach { dumpDecl(it) }
        indent--
    }

    private fun dumpClass(decl: ClassDecl) {
        val header = buildString {
            append(modifiersText(decl.modifiers))
            append("class ")
            append(decl.name)
            append(typeParamsText(decl.typeParams))
            if (decl.constructorVisibility != Visibility.PUBLIC) {
                append(' ').append(visibilityText(decl.constructorVisibility))
            }
            if (decl.hasConstructorParameterList) {
                append(paramsText(decl.params))
            }
            if (decl.parents.isNotEmpty()) {
                append(" :: ")
                append(decl.parents.joinToString(", ") { parentText(it) })
            }
        }
        line(header)
        indent++
        decl.members.forEach { dumpDecl(it) }
        indent--
    }

    private fun dumpObject(decl: ObjectDecl) {
        val header = buildString {
            append(modifiersText(decl.modifiers))
            append("object ")
            append(decl.name)
            if (decl.parents.isNotEmpty()) {
                append(" :: ")
                append(decl.parents.joinToString(", ") { parentText(it) })
            }
        }
        line(header)
        indent++
        decl.members.forEach { dumpDecl(it) }
        indent--
    }

    private fun dumpExpose(decl: ExposeDecl) {
        line(
            buildString {
                append(modifiersText(decl.modifiers))
                append("expose ")
                append(decl.name)
                append(typeParamsText(decl.typeParams))
                if (decl.hasParameterList) {
                    append(paramsText(decl.params))
                }
                append(": ")
                append(typeText(decl.type))
            },
        )
        indent++
        decl.members.forEach { dumpDecl(it) }
        indent--
    }

    private fun dumpExpr(expression: Expr) {
        when (expression) {
            is IntLiteralExpr    -> line("int ${expression.raw}")
            is FloatLiteralExpr  -> line("float ${expression.raw}")
            is BoolLiteralExpr   -> line("bool ${expression.value}")
            is CharLiteralExpr   -> line("char '${escapeChar(expression.value)}'")
            is StringLiteralExpr -> dumpString(expression)
            is UnitLiteralExpr   -> line("unit")
            is VariableExpr      -> line("var ${expression.name}")
            is SuperExpr         -> {
                val traitName = expression.traitName
                line(if (traitName == null) "super" else "super[$traitName]")
            }
            is FieldAccessExpr   -> {
                line("field ${expression.name}")
                indent++
                dumpExpr(expression.receiver)
                indent--
            }
            is CallExpr          -> {
                line("call")
                indent++
                dumpExpr(expression.callee)
                expression.arguments.forEach { argument ->
                    val prefix = argument.name?.let { "$it = " } ?: "arg "
                    line(prefix.trimEnd())
                    indent++
                    dumpExpr(argument.value)
                    indent--
                }
                indent--
            }
            is UnaryExpr         -> {
                line("unary ${expression.operator.symbol}")
                indent++
                dumpExpr(expression.operand)
                indent--
            }
            is BinaryExpr        -> {
                line("binary ${expression.operator.symbol}")
                indent++
                dumpExpr(expression.left)
                dumpExpr(expression.right)
                indent--
            }
            is InfixExpr         -> {
                line("infix ${expression.name}")
                indent++
                dumpExpr(expression.left)
                dumpExpr(expression.right)
                indent--
            }
            is AssignExpr        -> {
                line("assign")
                indent++
                dumpExpr(expression.target)
                dumpExpr(expression.value)
                indent--
            }
            is BlockExpr         -> {
                line("block")
                indent++
                expression.statements.forEach { statement ->
                    when (statement) {
                        is ExprStatement -> dumpExpr(statement.expression)
                        is DeclStatement -> dumpDecl(statement.declaration)
                    }
                }
                indent--
            }
            is IfExpr            -> {
                line("if")
                indent++
                line("condition")
                indent++
                dumpExpr(expression.condition)
                indent--
                line("then")
                indent++
                dumpExpr(expression.thenBranch)
                indent--
                if (expression.elseBranch != null) {
                    line("else")
                    indent++
                    dumpExpr(expression.elseBranch)
                    indent--
                }
                indent--
            }
            is LambdaExpr        -> {
                val params = if (expression.implicitParams) "<implicit>" else expression.params.joinToString(", ") { param ->
                    param.name + (param.type?.let { ": ${typeText(it)}" } ?: "")
                }
                line("lambda $params")
                indent++
                dumpExpr(expression.body)
                indent--
            }
            is HandleExpr -> {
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
            is ThrowExpr -> {
                line("throw")
                indent++
                dumpExpr(expression.value)
                indent--
            }
            is CatchExpr -> {
                line("catch")
                indent++
                dumpExpr(expression.action)
                line("binding ${expression.binding}")
                dumpExpr(expression.handler)
                indent--
            }
            is MatchExpr -> {
                line("match")
                indent++
                dumpExpr(expression.scrutinee)
                expression.branches.forEach { branch ->
                    val header = buildString {
                        if (branch.pattern == null) {
                            append("default")
                        } else {
                            append("case ").append(patternText(branch.pattern))
                            branch.guard?.let { append(" if ").append(inlineExpr(it)) }
                        }
                        append(" ->")
                    }
                    line(header)
                    indent++
                    dumpExpr(branch.body)
                    indent--
                }
                indent--
            }
            is TupleExpr -> {
                line("tuple")
                indent++
                expression.elements.forEach { dumpExpr(it) }
                indent--
            }
            is TupleIndexExpr -> {
                line("tuple index ${expression.index}")
                indent++
                dumpExpr(expression.receiver)
                indent--
            }
        }
    }

    private fun dumpString(expression: StringLiteralExpr) {
        line("string")
        indent++
        expression.parts.forEach { part ->
            when (part) {
                is StringTextPart          -> line("text ${quote(part.text)}")
                is StringInterpolationPart -> {
                    line("interpolation")
                    indent++
                    dumpExpr(part.expression)
                    indent--
                }
            }
        }
        indent--
    }

    private fun typeText(type: TypeAST): String = when (type) {
        is NamedTypeAST    -> {
            val arguments = if (type.arguments.isEmpty()) {
                ""
            } else {
                type.arguments.joinToString(", ", prefix = "[", postfix = "]") { typeText(it) }
            }
            type.name.text + arguments
        }
        is FunctionTypeAST -> {
            val params = type.params.joinToString(", ") { typeText(it) }
            val effect = type.effect?.let { " ${effectText(it)}" } ?: ""
            "($params) -> ${typeText(type.result)}$effect"
        }
        is TupleTypeAST    -> type.elements.joinToString(", ", prefix = "(", postfix = ")") { typeText(it) }
        is UnitTypeAST     -> "Unit"
        is WildcardTypeAST -> "_"
        is TypeLambdaAST   -> {
            val params = type.params.joinToString(", ") { typeParamText(it) }
            "[$params] =>> ${typeText(type.body)}"
        }
        is ByNeedTypeAST   -> "=> ${typeText(type.type)}"
    }

    private fun patternText(pattern: Pattern): String = when (pattern) {
        is WildcardPattern    -> "_"
        is VariablePattern    -> pattern.name
        is LiteralPattern     -> inlineExpr(pattern.expression)
        is ConstructorPattern -> buildString {
            append(pattern.name)
            if (pattern.arguments.isNotEmpty()) {
                append(pattern.arguments.joinToString(", ", prefix = "(", postfix = ")") { patternText(it) })
            }
        }
        is TuplePattern       -> pattern.elements.joinToString(", ", prefix = "(", postfix = ")") { patternText(it) }
        is OrPattern          -> pattern.alternatives.joinToString(" | ") { patternText(it) }
    }

    private fun typeParamsText(params: List<TypeParam>): String
        = if (params.isEmpty()) "" else params.joinToString(", ", prefix = "[", postfix = "]") {
            typeParamText(it)
        }

    private fun typeParamText(param: TypeParam): String = buildString {
        append(variancePrefix(param.variance))
        append(param.name)
        if (param.kindParams.isNotEmpty()) {
            append(
                param.kindParams.joinToString(", ", prefix = "[", postfix = "]") {
                    variancePrefix(it.variance) + "_"
                },
            )
        }
    }

    private fun paramsText(params: List<Parameter>): String
        = params.joinToString(", ", prefix = "(", postfix = ")") { param ->
            buildString {
                if (param.isField) {
                    if (param.visibility != Visibility.PUBLIC) {
                        append(visibilityText(param.visibility)).append(' ')
                    }
                    append("let ")
                }
                if (param.isVararg) append("vararg ")
                append(param.name).append(": ").append(typeText(param.type))
            }
        }

    private fun parentText(parent: ParentRef): String = buildString {
        append(parent.name.text)
        if (parent.typeArguments.isNotEmpty()) {
            append(
                parent.typeArguments.joinToString(", ", prefix = "[", postfix = "]") { typeText(it) },
            )
        }
        if (parent.arguments.isNotEmpty()) {
            append(
                parent.arguments.joinToString(", ", prefix = "(", postfix = ")") {
                    (it.name?.let { name -> "$name = " } ?: "") + inlineExpr(it.value)
                }
            )
        }
    }

    private fun effectText(effect: EffectAnnotation): String = when {
        effect.pure                                           -> "@pure"
        effect.labels.isEmpty() && effect.rowVariable != null -> "@${effect.rowVariable}"
        effect.rowVariable == null && effect.labels.size == 1 -> "@${effectLabelText(effect.labels.first())}"
        else                                                  -> buildString {
            append("@(")
            append(effect.labels.joinToString(", ") { effectLabelText(it) })
            effect.rowVariable?.let { append(" | ").append(it) }
            append(')')
        }
    }

    private fun effectLabelText(label: EffectLabel): String
        = label.name + if (label.arguments.isEmpty()) "" else label.arguments.joinToString(", ", "[", "]") { typeText(it) }

    private fun modifiersText(modifiers: Modifiers): String = buildString {
        if (modifiers.visibility != Visibility.PUBLIC) {
            append(visibilityText(modifiers.visibility)).append(' ')
        }
        if (modifiers.isAbstract)
            append("abstract ")
        if (modifiers.isOpen)
            append("open ")
        if (modifiers.isOverride)
            append("override ")
        if (modifiers.isLazy)
            append("lazy ")
        if (modifiers.isTailrec)
            append("tailrec ")
        if (modifiers.isOperator)
            append("operator ")
        if (modifiers.isInfix)
            append("infix ")
        if (modifiers.isInline)
            append("inline ")
        if (modifiers.isNoninline)
            append("noninline ")
    }

    private fun visibilityText(visibility: Visibility): String = when (visibility) {
        Visibility.PUBLIC    -> "public"
        Visibility.PRIVATE   -> "private"
        Visibility.PROTECTED -> "protected"
        Visibility.PACKAGE   -> "package"
        Visibility.INTERNAL  -> "internal"
    }

    private fun variancePrefix(variance: Variance): String = when (variance) {
        Variance.INVARIANT     -> ""
        Variance.COVARIANT     -> "+"
        Variance.CONTRAVARIANT -> "-"
    }

    private fun inlineExpr(expression: Expr): String = when (expression) {
        is IntLiteralExpr    -> expression.raw
        is FloatLiteralExpr  -> expression.raw
        is BoolLiteralExpr   -> expression.value.toString()
        is CharLiteralExpr   -> "'${escapeChar(expression.value)}'"
        is StringLiteralExpr -> "\"" + expression.parts.joinToString("") { part ->
            when (part) {
                is StringTextPart -> escapeString(part.text)
                is StringInterpolationPart -> "\${${inlineExpr(part.expression)}}"
            }
        } + "\""
        is UnitLiteralExpr   -> "()"
        is VariableExpr      -> expression.name
        is SuperExpr         -> expression.traitName?.let { "super[$it]" } ?: "super"
        is FieldAccessExpr   -> inlineExpr(expression.receiver) + "." + expression.name
        is CallExpr          -> inlineExpr(expression.callee) + expression.arguments.joinToString(
            prefix = "(",
            postfix = ")",
        ) { (it.name?.let { name -> "$name = " } ?: "") + inlineExpr(it.value) }
        is UnaryExpr         -> expression.operator.symbol + inlineExpr(expression.operand)
        is BinaryExpr        -> "(${inlineExpr(expression.left)} ${expression.operator.symbol} " +
            "${inlineExpr(expression.right)})"
        is InfixExpr         -> "(${inlineExpr(expression.left)} ${expression.name} " +
            "${inlineExpr(expression.right)})"
        is AssignExpr        -> "${inlineExpr(expression.target)} = ${inlineExpr(expression.value)}"
        is BlockExpr         -> "<block>"
        is IfExpr            -> "<if>"
        is LambdaExpr        -> "<lambda>"
        is HandleExpr        -> "<handle>"
        is ThrowExpr         -> "<throw>"
        is CatchExpr         -> "<catch>"
        is MatchExpr         -> "<match>"
        is TupleExpr         -> expression.elements.joinToString(", ", prefix = "(", postfix = ")") { inlineExpr(it) }
        is TupleIndexExpr    -> inlineExpr(expression.receiver) + "." + expression.index
    }

    private fun quote(text: String): String = "\"" + escapeString(text) + "\""

    private fun escapeString(text: String): String = buildString {
        text.forEach { char ->
            when (char) {
                '\n' -> append("\\n")
                '\t' -> append("\\t")
                '\r' -> append("\\r")
                '"'  -> append("\\\"")
                '\\' -> append("\\\\")
                '$'  -> append("\\$")
                else -> append(char)
            }
        }
    }

    private fun escapeChar(char: Char): String = when (char) {
        '\n' -> "\\n"
        '\t' -> "\\t"
        '\r' -> "\\r"
        '\'' -> "\\'"
        '\\' -> "\\\\"
        else -> char.toString()
    }

    private fun line(text: String) {
        repeat(indent) { builder.append("  ") }
        builder.append(text).append('\n')
    }
}