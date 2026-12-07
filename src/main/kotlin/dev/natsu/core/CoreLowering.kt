package dev.natsu.core

import dev.natsu.scope.ResolveResult
import dev.natsu.syntax.ASTNode
import dev.natsu.syntax.AssignExpr
import dev.natsu.syntax.BinaryExpr
import dev.natsu.syntax.BlockExpr
import dev.natsu.syntax.BlockStatement
import dev.natsu.syntax.BoolLiteralExpr
import dev.natsu.syntax.CallExpr
import dev.natsu.syntax.CatchExpr
import dev.natsu.syntax.CharLiteralExpr
import dev.natsu.syntax.Decl
import dev.natsu.syntax.DeclStatement
import dev.natsu.syntax.Expr
import dev.natsu.syntax.ExprStatement
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.FieldAccessExpr
import dev.natsu.syntax.FloatLiteralExpr
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.HandleExpr
import dev.natsu.syntax.IfExpr
import dev.natsu.syntax.IntLiteralExpr
import dev.natsu.syntax.LambdaExpr
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.LiteralPattern
import dev.natsu.syntax.MatchExpr
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.StringInterpolationPart
import dev.natsu.syntax.StringLiteralExpr
import dev.natsu.syntax.StringTextPart
import dev.natsu.syntax.ThrowExpr
import dev.natsu.syntax.TupleExpr
import dev.natsu.syntax.TupleIndexExpr
import dev.natsu.syntax.TuplePattern
import dev.natsu.syntax.UnaryExpr
import dev.natsu.syntax.UnitLiteralExpr
import dev.natsu.syntax.VariableExpr
import dev.natsu.syntax.VariablePattern
import dev.natsu.syntax.WildcardPattern
import dev.natsu.syntax.ConstructorPattern
import dev.natsu.type.TConst
import dev.natsu.type.Type
import dev.natsu.type.TypeCheckResult

class CoreLowering(private val resolved: ResolveResult, private val checked: TypeCheckResult) {
    private val universe = checked.universe
    private var fresh = 0

    private sealed interface Local {
        data class Plain(val name: String) : Local
        data class State(val name: String) : Local
    }

    fun lower(): CoreProgram {
        val functions = arrayListOf<CFunction>()
        val values = arrayListOf<CValue>()
        resolved.moduleScope.module.declarations.forEach { declaration ->
            when (declaration) {
                is FunctionDecl -> {
                    val body = declaration.body ?: return@forEach
                    val signature = universe.signatureOf(declaration) ?: return@forEach
                    val env = signature.decl.params.associate { parameter ->
                        parameter.name to Local.Plain(parameter.name)
                    }
                    val lowered = lower(body, env)
                    functions.add(
                        CFunction(
                            declaration.name,
                            signature.typeParams,
                            signature.scheme.rowVars,
                            signature.decl.params.mapIndexed { index, parameter ->
                                CParam(parameter.name, signature.paramTypes[index])
                            },
                            signature.resultType,
                            signature.row,
                            lowered,
                            declaration.span,
                        ),
                    )
                }
                is LetDecl -> {
                    if (declaration.pattern != null || declaration.byHandler != null || declaration.modifiers.isLazy)
                        throw unsupported(declaration, "top-level lazy/destructuring/state let in core lowering")
                    val initializer = declaration.initializer ?: return@forEach
                    values.add(CValue(declaration.name, lower(initializer, emptyMap()), typeOf(initializer), declaration.span))
                }
                is ObjectDecl, is ExposeDecl -> Unit
                else -> Unit
            }
        }
        return CoreProgram(functions, values)
    }

    private fun lower(expression: Expr, env: Map<String, Local>): CExpr = when (expression) {
        is IntLiteralExpr    -> CAtomExpr(CIntAtom(expression.value ?: 0L, typeOf(expression), expression.span))
        is FloatLiteralExpr  -> CAtomExpr(CDoubleAtom(expression.value ?: 0.0, typeOf(expression), expression.span))
        is BoolLiteralExpr   -> CAtomExpr(CBoolAtom(expression.value, typeOf(expression), expression.span))
        is CharLiteralExpr   -> CAtomExpr(CCharAtom(expression.value, typeOf(expression), expression.span))
        is UnitLiteralExpr   -> CAtomExpr(CUnitAtom(TConst("Unit"), expression.span))
        is StringLiteralExpr -> lowerString(expression, env)
        is VariableExpr      -> variable(expression, env)
        is FieldAccessExpr   -> {
            val builder = Builder(env)
            val receiver = builder.atom(expression.receiver)
            builder.finish(CSelect(receiver, expression.name, typeOf(expression), expression.span))
        }
        is CallExpr          -> {
            val builder = Builder(env)
            val callee = builder.atom(expression.callee)
            val arguments = expression.arguments.map { builder.atom(it.value) }
            builder.finish(CApply(callee, arguments, typeOf(expression), expression.span))
        }
        is UnaryExpr         -> {
            val builder = Builder(env)
            val operand = builder.atom(expression.operand)
            builder.finish(CUnary(expression.operator, operand, typeOf(expression), expression.span))
        }
        is BinaryExpr        -> {
            val builder = Builder(env)
            val left = builder.atom(expression.left)
            val right = builder.atom(expression.right)
            builder.finish(CBinary(expression.operator, left, right, typeOf(expression), expression.span))
        }
        is AssignExpr        -> lowerAssign(expression, env)
        is BlockExpr         -> lowerBlock(expression, env)
        is IfExpr            -> lowerIf(expression, env)
        is LambdaExpr        -> CAtomExpr(lowerLambda(expression, env))
        is HandleExpr        -> lowerHandle(expression, env)
        is ThrowExpr         -> {
            val builder = Builder(env)
            val value = builder.atom(expression.value)
            builder.finish(CThrow(value, typeOf(expression), expression.span))
        }
        is CatchExpr         -> lowerCatch(expression, env)
        is MatchExpr         -> lowerMatch(expression, env)
        is TupleExpr         -> {
            val builder = Builder(env)
            val elements = expression.elements.map { builder.atom(it) }
            builder.finish(CTuple(elements, typeOf(expression), expression.span))
        }
        is TupleIndexExpr    -> {
            val builder = Builder(env)
            val receiver = builder.atom(expression.receiver)
            builder.finish(CIndex(receiver, expression.index, typeOf(expression), expression.span))
        }
        is dev.natsu.syntax.SuperExpr -> throw unsupported(expression, "super in core lowering")
    }

    private fun lowerString(expression: StringLiteralExpr, env: Map<String, Local>): CExpr {
        val builder = Builder(env)
        val parts = expression.parts.map { part ->
            when (part) {
                is StringTextPart          -> CTextPart(part.text)
                is StringInterpolationPart -> CInterpolationPart(builder.atom(part.expression))
            }
        }
        return builder.finish(CAtomExpr(CStringAtom(parts, typeOf(expression), expression.span)))
    }

    private fun lowerIf(expression: IfExpr, env: Map<String, Local>): CExpr {
        val builder = Builder(env)
        val condition = builder.atom(expression.condition)
        val elseBranch = expression.elseBranch ?: throw unsupported(expression, "if without else in core lowering")
        return builder.finish(CIf(condition, lower(expression.thenBranch, env), lower(elseBranch, env), typeOf(expression), expression.span))
    }

    private fun lowerLambda(expression: LambdaExpr, env: Map<String, Local>): CLambdaAtom {
        val params = expression.params.map { parameter ->
            val type = checked.lambdaParameterTypes[parameter]
                ?: throw unsupported(parameter.span, "missing lambda parameter type in core lowering")
            CParam(parameter.name, type)
        }
        val inner = env + expression.params.map { it.name to Local.Plain(it.name) }
        return CLambdaAtom(params, lower(expression.body, inner), typeOf(expression), expression.span)
    }

    private fun lowerHandle(expression: HandleExpr, env: Map<String, Local>): CExpr {
        val clauses = expression.clauses.map { clause ->
            val inner = env + clause.params.map { it to Local.Plain(it) } + ("resume" to Local.Plain("resume"))
            CHandlerClause(clause.operation, clause.params, lower(clause.body, inner), clause.span)
        }
        return CHandle(lower(expression.action, env), clauses, typeOf(expression), expression.span)
    }

    private fun lowerCatch(expression: CatchExpr, env: Map<String, Local>): CExpr {
        val inner = if (expression.binding == "_") env else env + (expression.binding to Local.Plain(expression.binding))
        return CCatch(lower(expression.action, env),
                      expression.binding,
                      lower(expression.handler, inner),
                      typeOf(expression),
                      expression.span)
    }

    private fun lowerMatch(expression: MatchExpr, env: Map<String, Local>): CExpr {
        val builder = Builder(env)
        val scrutinee = builder.atom(expression.scrutinee)
        val branches = expression.branches.map { branch ->
            val names = linkedSetOf<String>()
            branch.pattern?.let { collectPatternNames(it, names) }
            val inner = env + names.map { it to Local.Plain(it) }
            CMatchBranch(branch.pattern,
                         branch.guard?.let { lower(it, inner) },
                         lower(branch.body, inner),
                         branch.span)
        }
        return builder.finish(CMatch(scrutinee, branches, typeOf(expression), expression.span))
    }

    private fun variable(expression: VariableExpr, env: Map<String, Local>): CExpr {
        val type = typeOf(expression)
        return when (val local = env[expression.name]) {
            is Local.State -> CStateGet(local.name, type, expression.span)
            is Local.Plain -> CAtomExpr(CVarAtom(local.name, type, expression.span))
            null           -> CAtomExpr(CVarAtom(expression.name, type, expression.span))
        }
    }

    private fun lowerAssign(expression: AssignExpr, env: Map<String, Local>): CExpr {
        val target = expression.target as? VariableExpr
            ?: throw unsupported(expression, "assignment target in core lowering")
        val local = env[target.name]
            ?: throw unsupported(expression, "assignment to non-local in core lowering")
        val state = local as? Local.State
            ?: throw unsupported(expression, "assignment to non-state binding in core lowering")
        val builder = Builder(env)
        val value = builder.atom(expression.value)
        return builder.finish(CStateSet(state.name, value, TConst("Unit"), expression.span))
    }

    private fun lowerBlock(block: BlockExpr, env: Map<String, Local>): CExpr {
        if (block.statements.isEmpty())
            return CAtomExpr(CUnitAtom(TConst("Unit"), block.span))
        return lowerStatements(block.statements, 0, env)
    }

    private fun lowerStatements(statements: List<BlockStatement>, index: Int, env: Map<String, Local>): CExpr {
        val statement = statements[index]
        val last = index == statements.lastIndex
        return when (statement) {
            is ExprStatement -> {
                val value = lower(statement.expression, env)
                if (last) value else CSeq(value, lowerStatements(statements, index + 1, env), statement.span)
            }
            is DeclStatement -> lowerDeclaration(statement.declaration, statements, index, env)
        }
    }

    private fun lowerDeclaration(declaration: Decl,
                                 statements: List<BlockStatement>,
                                 index: Int,
                                 env: Map<String, Local>): CExpr = when (declaration) {
        is LetDecl      -> lowerLocalLet(declaration, statements, index, env)
        is FunctionDecl -> lowerLocalFunction(declaration, statements, index, env)
        else            -> throw unsupported(declaration.span, "local declaration in core lowering")
    }

    private fun lowerLocalLet(let: LetDecl,
                              statements: List<BlockStatement>,
                              index: Int,
                              env: Map<String, Local>): CExpr {
        if (let.pattern != null || let.modifiers.isLazy || let.initializer == null && let.byHandler == null)
            throw unsupported(let.span, "local destructuring/lazy let in core lowering")
        val initializer = let.initializer ?: let.byHandler?.initial
            ?: throw unsupported(let.span, "local let without initializer in core lowering")
        val initial = lower(initializer, env)
        val name = freshName(let.name)
        val state = let.byHandler != null
        val inner = env + (let.name to if (state) Local.State(name) else Local.Plain(name))
        val body = rest(statements, index, inner, let.span)
        return if (state) {
            CStateLet(name, initial, body, let.span)
        } else {
            CLet(name, initial, body, let.span)
        }
    }

    private fun lowerLocalFunction(function: FunctionDecl,
                                   statements: List<BlockStatement>,
                                   index: Int,
                                   env: Map<String, Local>): CExpr {
        val body = function.body
            ?: throw unsupported(function.span, "local function without body in core lowering")
        val signature = checked.localFunctionSignatures[function]
            ?: throw unsupported(function.span, "local function without signature in core lowering")
        val name = freshName(function.name)
        val params = function.params.mapIndexed { paramIndex, parameter ->
            CParam(parameter.name, signature.paramTypes[paramIndex])
        }
        val bodyEnv = env + (function.name to Local.Plain(name)) +
                function.params.map { it.name to Local.Plain(it.name) }
        val restEnv = env + (function.name to Local.Plain(name))
        return CLetFun(name,
                       signature.typeParams,
                       signature.scheme.rowVars,
                       params,
                       signature.resultType,
                       signature.row,
                       lower(body, bodyEnv),
                       rest(statements, index, restEnv, function.span),
                       function.span)
    }

    private fun rest(statements: List<BlockStatement>,
                     index: Int,
                     env: Map<String, Local>,
                     span: dev.natsu.syntax.Span): CExpr
        = if (index == statements.lastIndex) {
            CAtomExpr(CUnitAtom(TConst("Unit"), span))
        } else {
            lowerStatements(statements, index + 1, env)
        }

    private fun typeOf(expression: Expr): Type
        = checked.expressionTypes[expression]
            ?: throw unsupported(expression.span, "missing inferred type for core lowering")

    private fun freshName(source: String): String = "$source#${fresh++}"

    private fun unsupported(node: ASTNode, feature: String): CoreLoweringException
        = unsupported(node.span, feature)

    private fun unsupported(span: dev.natsu.syntax.Span?, feature: String): CoreLoweringException
        = CoreLoweringException("$feature (TODO)", span)

    private fun collectPatternNames(pattern: Pattern, target: MutableSet<String>) {
        when (pattern) {
            is WildcardPattern    -> Unit
            is VariablePattern    -> target.add(pattern.name)
            is LiteralPattern     -> Unit
            is TuplePattern       -> pattern.elements.forEach { collectPatternNames(it, target) }
            is ConstructorPattern -> pattern.arguments.forEach { collectPatternNames(it, target) }
            is OrPattern          -> pattern.alternatives.firstOrNull()?.let { collectPatternNames(it, target) }
        }
    }

    private inner class Builder(private val env: Map<String, Local>) {
        private val bindings = arrayListOf<CBinding>()

        fun atom(expression: Expr): CAtom {
            val lowered = lower(expression, env)
            if (lowered is CAtomExpr)
                return lowered.atom
            val name = freshName("tmp")
            bindings.add(CBinding(name, lowered))
            return CVarAtom(name, lowered.type, lowered.span)
        }

        fun finish(expression: CExpr): CExpr = bindings.foldRight(expression) { binding, body ->
            CLet(binding.name, binding.value, body, body.span)
        }
    }
}