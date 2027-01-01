package dev.natsu.type

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.syntax.AssignExpr
import dev.natsu.syntax.BinaryExpr
import dev.natsu.syntax.BlockExpr
import dev.natsu.syntax.CallExpr
import dev.natsu.syntax.CatchExpr
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.Decl
import dev.natsu.syntax.DeclStatement
import dev.natsu.syntax.EffectDecl
import dev.natsu.syntax.EnumDecl
import dev.natsu.syntax.Expr
import dev.natsu.syntax.ExprStatement
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.FieldAccessExpr
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.HandleExpr
import dev.natsu.syntax.IfExpr
import dev.natsu.syntax.InfixExpr
import dev.natsu.syntax.LambdaExpr
import dev.natsu.syntax.LetDecl
import dev.natsu.syntax.MatchExpr
import dev.natsu.syntax.ModuleAST
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.StringInterpolationPart
import dev.natsu.syntax.StringLiteralExpr
import dev.natsu.syntax.ThrowExpr
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.TupleExpr
import dev.natsu.syntax.TupleIndexExpr
import dev.natsu.syntax.UnaryExpr
import dev.natsu.syntax.VariableExpr

class TailrecChecker(private val diagnostics: DiagnosticPool) {
    fun check(module: ModuleAST) {
        module.declarations.forEach { scanDecl(it) }
    }

    private fun scanDecl(decl: Decl) {
        when (decl) {
            is FunctionDecl -> {
                validate(decl)
                decl.body?.let { scanExpr(it) }
            }
            is LetDecl      -> {
                decl.initializer?.let { scanExpr(it) }
                decl.byHandler?.let { scanExpr(it.initial) }
            }
            is ClassDecl    -> decl.members.forEach { scanDecl(it) }
            is ObjectDecl   -> decl.members.forEach { scanDecl(it) }
            is TraitDecl    -> decl.members.forEach { scanDecl(it) }
            is EnumDecl     -> decl.members.forEach { scanDecl(it) }
            is ExposeDecl   -> decl.members.forEach { scanDecl(it) }
            is EffectDecl   -> Unit
        }
    }

    private fun scanExpr(expression: Expr) {
        when (expression) {
            is BlockExpr         -> expression.statements.forEach { statement ->
                when (statement) {
                    is ExprStatement -> scanExpr(statement.expression)
                    is DeclStatement -> scanDecl(statement.declaration)
                }
            }
            is CallExpr          -> {
                scanExpr(expression.callee)
                expression.arguments.forEach { scanExpr(it.value) }
            }
            is FieldAccessExpr   -> scanExpr(expression.receiver)
            is UnaryExpr         -> scanExpr(expression.operand)
            is BinaryExpr        -> {
                scanExpr(expression.left)
                scanExpr(expression.right)
            }
            is InfixExpr         -> {
                scanExpr(expression.left)
                scanExpr(expression.right)
            }
            is AssignExpr        -> {
                scanExpr(expression.target)
                scanExpr(expression.value)
            }
            is IfExpr            -> {
                scanExpr(expression.condition)
                scanExpr(expression.thenBranch)
                expression.elseBranch?.let { scanExpr(it) }
            }
            is LambdaExpr        -> scanExpr(expression.body)
            is MatchExpr         -> {
                scanExpr(expression.scrutinee)
                expression.branches.forEach { branch ->
                    branch.guard?.let { scanExpr(it) }
                    scanExpr(branch.body)
                }
            }
            is HandleExpr        -> {
                scanExpr(expression.action)
                expression.clauses.forEach { scanExpr(it.body) }
            }
            is ThrowExpr         -> scanExpr(expression.value)
            is CatchExpr         -> {
                scanExpr(expression.action)
                scanExpr(expression.handler)
            }
            is TupleExpr         -> expression.elements.forEach { scanExpr(it) }
            is TupleIndexExpr    -> scanExpr(expression.receiver)
            is StringLiteralExpr -> expression.parts.forEach { part ->
                if (part is StringInterpolationPart) {
                    scanExpr(part.expression)
                }
            }
            else               -> Unit
        }
    }

    private fun validate(decl: FunctionDecl) {
        if (!decl.modifiers.isTailrec || decl.body == null)
            return
        val name = decl.name
        walk(decl.body, tail = true, name = name, decl = decl)
    }

    private fun walk(expression: Expr, tail: Boolean, name: String, decl: FunctionDecl) {
        when (expression) {
            is CallExpr          -> {
                val callee = expression.callee
                if (isSelfCall(callee, name, decl)) {
                    if (!tail) {
                        diagnostics.error("tailrec call to '$name' is not in tail position", expression.span)
                    }
                    if (callee is FieldAccessExpr) {
                        walk(callee.receiver, false, name, decl)
                    }
                    expression.arguments.forEach { walk(it.value, false, name, decl) }
                } else {
                    walk(callee, false, name, decl)
                    expression.arguments.forEach { walk(it.value, false, name, decl) }
                }
            }
            is BlockExpr         -> expression.statements.forEachIndexed { index, statement ->
                val last = index == expression.statements.lastIndex
                when (statement) {
                    is ExprStatement -> walk(statement.expression, tail && last, name, decl)
                    is DeclStatement -> scanLocalDeclaration(statement.declaration, name, decl)
                }
            }
            is IfExpr            -> {
                walk(expression.condition, false, name, decl)
                walk(expression.thenBranch, tail, name, decl)
                expression.elseBranch?.let { walk(it, tail, name, decl) }
            }
            is MatchExpr         -> {
                walk(expression.scrutinee, false, name, decl)
                expression.branches.forEach { branch ->
                    branch.guard?.let { walk(it, false, name, decl) }
                    walk(branch.body, tail, name, decl)
                }
            }
            is LambdaExpr        -> walk(expression.body, false, name, decl)
            is HandleExpr        -> {
                walk(expression.action, false, name, decl)
                expression.clauses.forEach { walk(it.body, false, name, decl) }
            }
            is ThrowExpr         -> walk(expression.value, false, name, decl)
            is CatchExpr         -> {
                walk(expression.action, false, name, decl)
                walk(expression.handler, false, name, decl)
            }
            is FieldAccessExpr   -> walk(expression.receiver, false, name, decl)
            is UnaryExpr         -> walk(expression.operand, false, name, decl)
            is BinaryExpr        -> {
                walk(expression.left, false, name, decl)
                walk(expression.right, false, name, decl)
            }
            is InfixExpr         -> {
                walk(expression.left, false, name, decl)
                walk(expression.right, false, name, decl)
            }
            is AssignExpr        -> {
                walk(expression.target, false, name, decl)
                walk(expression.value, false, name, decl)
            }
            is TupleExpr         -> expression.elements.forEach { walk(it, false, name, decl) }
            is TupleIndexExpr    -> walk(expression.receiver, false, name, decl)
            is StringLiteralExpr -> expression.parts.forEach { part ->
                if (part is StringInterpolationPart) {
                    walk(part.expression, false, name, decl)
                }
            }
            else                 -> Unit
        }
    }

    private fun isSelfCall(callee: Expr, name: String, decl: FunctionDecl): Boolean =
        callee is VariableExpr && callee.name == name ||
            (decl.receiverType != null && callee is FieldAccessExpr && callee.name == name)

    private fun scanLocalDeclaration(decl: Decl, name: String, owner: FunctionDecl) {
        when (decl) {
            is LetDecl      -> {
                decl.initializer?.let { walk(it, false, name, owner) }
                decl.byHandler?.let { walk(it.initial, false, name, owner) }
            }
            is FunctionDecl -> {
                scanDecl(decl)
                decl.body?.let { walk(it, false, name, owner) }
            }
            is ObjectDecl   -> decl.members.forEach { scanDecl(it) }
            is ExposeDecl   -> decl.members.forEach { scanDecl(it) }
            else            -> Unit
        }
    }
}
