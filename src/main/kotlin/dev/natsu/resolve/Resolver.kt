package dev.natsu.resolve

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.syntax.AssignExpr
import dev.natsu.syntax.BinaryExpr
import dev.natsu.syntax.BlockExpr
import dev.natsu.syntax.BoolLiteralExpr
import dev.natsu.syntax.CallExpr
import dev.natsu.syntax.CharLiteralExpr
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.ConstructorPattern
import dev.natsu.syntax.Decl
import dev.natsu.syntax.DeclStatement
import dev.natsu.syntax.EffectDecl
import dev.natsu.syntax.EnumDecl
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
import dev.natsu.syntax.ModuleAST
import dev.natsu.syntax.ObjectDecl
import dev.natsu.syntax.OrPattern
import dev.natsu.syntax.Pattern
import dev.natsu.syntax.Span
import dev.natsu.syntax.StringInterpolationPart
import dev.natsu.syntax.StringLiteralExpr
import dev.natsu.syntax.SuperExpr
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.TupleExpr
import dev.natsu.syntax.TupleIndexExpr
import dev.natsu.syntax.TuplePattern
import dev.natsu.syntax.UnaryExpr
import dev.natsu.syntax.UnitLiteralExpr
import dev.natsu.syntax.UsingDecl
import dev.natsu.syntax.VariableExpr
import dev.natsu.syntax.VariablePattern
import dev.natsu.syntax.Visibility
import dev.natsu.syntax.WildcardPattern

class Resolver(private val diagnostics: DiagnosticPool) {
    private val values = Scope(null)
    private val types = Scope(null)
    private val imports = hashSetOf<String>()
    private var wildcardImport = false

    private companion object {
        const val RESUME = "resume"

        val BUILTIN_VALUES = setOf("println", "print", "readln")
        val BUILTIN_TYPES = setOf(
            "Byte", "Short", "Int", "Long", "Float", "Double", "Bool", "String", "Char", "Unit",
        )
    }

    fun resolve(module: ModuleAST): Scope {
        collectImports(module.usings)
        module.declarations.forEach { declare(it) }
        module.declarations.forEach { resolveDeclaration(it, values) }
        return values
    }

    private fun collectImports(usings: List<UsingDecl>) {
        usings.forEach { using ->
            when {
                using.wildcard           -> wildcardImport = true
                using.names.isNotEmpty() -> imports.addAll(using.names)
                else                     -> imports.add(using.path.text.substringAfterLast('.'))
            }
        }
    }

    private fun declare(decl: Decl) {
        when (decl) {
            is FunctionDecl -> defineValue(decl.name, SymbolKind.FUNCTION, decl.span, decl.modifiers.visibility)
            is LetDecl      -> {
                if (decl.pattern == null) {
                    defineValue(decl.name, SymbolKind.VALUE, decl.span, decl.modifiers.visibility)
                } else {
                    declarePattern(decl.pattern, values)
                }
            }
            is EffectDecl   -> {
                defineType(decl.name, SymbolKind.EFFECT, decl.span)
                decl.operations.forEach { defineValue(it.name, SymbolKind.OPERATION, it.span) }
            }
            is TraitDecl    -> defineType(decl.name, SymbolKind.TRAIT, decl.span, decl.modifiers.visibility)
            is ClassDecl    -> {
                defineType(decl.name, SymbolKind.CLASS, decl.span, decl.modifiers.visibility)
                defineValue(decl.name, SymbolKind.CONSTRUCTOR, decl.span, decl.modifiers.visibility)
            }
            is ObjectDecl   -> defineValue(decl.name, SymbolKind.OBJECT, decl.span, decl.modifiers.visibility)
            is EnumDecl     -> {
                defineType(decl.name, SymbolKind.ENUM, decl.span, decl.modifiers.visibility)
                decl.cases.forEach { case ->
                    if (case.name == decl.name) {
                        diagnostics.error("Constructor '${case.name}' cannot share the enum name", case.span)
                    }
                    defineValue(case.name, SymbolKind.CONSTRUCTOR, case.span)
                }
            }
            is ExposeDecl   -> defineValue(decl.name, SymbolKind.EXPOSE, decl.span, decl.modifiers.visibility)
        }
    }

    private fun defineValue(name: String, kind: SymbolKind, span: Span, visibility: Visibility = Visibility.PUBLIC) {
        val existing = values.lookupLocal(name)
        if (existing != null) {
            if (isCompanion(existing.kind, kind))
                return
            diagnostics.error("Duplicate declaration of '$name'", span)
            return
        }
        values.define(Symbol(name, kind, span, visibility))
    }

    private fun isCompanion(first: SymbolKind, second: SymbolKind): Boolean =
        (first == SymbolKind.CONSTRUCTOR && second == SymbolKind.OBJECT) ||
            (first == SymbolKind.OBJECT && second == SymbolKind.CONSTRUCTOR)

    private fun defineType(name: String, kind: SymbolKind, span: Span, visibility: Visibility = Visibility.PUBLIC) {
        if (!types.define(Symbol(name, kind, span, visibility))) {
            diagnostics.error("Duplicate declaration of '$name'", span)
        }
    }

    private fun declarePattern(pattern: Pattern, scope: Scope) {
        when (pattern) {
            is WildcardPattern    -> Unit
            is VariablePattern    -> scope.define(Symbol(pattern.name, SymbolKind.LOCAL, pattern.span))
            is ConstructorPattern -> pattern.arguments.forEach { declarePattern(it, scope) }
            is TuplePattern       -> pattern.elements.forEach { declarePattern(it, scope) }
            is OrPattern          -> declarePattern(pattern.alternatives.first(), scope)
            is LiteralPattern     -> resolveExpr(pattern.expression, scope)
        }
    }

    private fun resolveDeclaration(decl: Decl, scope: Scope) {
        when (decl) {
            is FunctionDecl -> resolveFunction(decl, scope)
            is LetDecl      -> {
                decl.initializer?.let { resolveExpr(it, scope) }
                decl.byHandler?.let { resolveExpr(it.initial, scope) }
            }
            is EffectDecl   -> Unit
            is TraitDecl    -> decl.members.forEach { resolveMember(it) }
            is ClassDecl    -> resolveClass(decl)
            is ObjectDecl   -> decl.members.forEach { resolveMember(it) }
            is EnumDecl     -> decl.members.forEach { resolveMember(it) }
            is ExposeDecl   -> resolveExpose(decl)
        }
    }

    private fun resolveClass(decl: ClassDecl) {
        val scope = Scope(values)
        decl.params.filter { it.isField }.forEach { scope.define(Symbol(it.name, SymbolKind.FIELD, it.span)) }
        decl.members.forEach { member ->
            when (member) {
                is FunctionDecl -> resolveFunction(member, scope)
                is LetDecl      -> member.initializer?.let { resolveExpr(it, scope) }
                else            -> Unit
            }
        }
    }

    private fun resolveFunction(decl: FunctionDecl, enclosing: Scope) {
        val scope = Scope(enclosing)
        decl.params.forEach { scope.define(Symbol(it.name, SymbolKind.PARAMETER, it.span)) }
        decl.body?.let { resolveExpr(it, scope) }
    }

    private fun resolveExpose(decl: ExposeDecl) {
        val scope = Scope(values)
        decl.params.forEach { scope.define(Symbol(it.name, SymbolKind.PARAMETER, it.span)) }
        decl.members.forEach { member ->
            if (member is FunctionDecl) {
                resolveFunction(member, scope)
            } else {
                resolveMember(member)
            }
        }
    }

    private fun resolveMember(decl: Decl) {
        when (decl) {
            is FunctionDecl -> resolveFunction(decl, values)
            is LetDecl      -> decl.initializer?.let { resolveExpr(it, values) }
            else            -> Unit
        }
    }

    private fun resolveExpr(expression: Expr, scope: Scope) {
        when (expression) {
            is IntLiteralExpr, is FloatLiteralExpr, is BoolLiteralExpr,
            is CharLiteralExpr, is UnitLiteralExpr -> Unit
            is VariableExpr     -> checkValue(expression.name, expression.span, scope)
            is StringLiteralExpr -> expression.parts.forEach { part ->
                if (part is StringInterpolationPart) {
                    resolveExpr(part.expression, scope)
                }
            }
            is FieldAccessExpr  -> resolveExpr(expression.receiver, scope)
            is CallExpr         -> {
                resolveExpr(expression.callee, scope)
                expression.arguments.forEach { resolveExpr(it.value, scope) }
            }
            is UnaryExpr        -> resolveExpr(expression.operand, scope)
            is BinaryExpr       -> {
                resolveExpr(expression.left, scope)
                resolveExpr(expression.right, scope)
            }
            is AssignExpr       -> {
                resolveExpr(expression.target, scope)
                resolveExpr(expression.value, scope)
            }
            is BlockExpr        -> resolveBlock(expression, scope)
            is IfExpr           -> {
                resolveExpr(expression.condition, scope)
                resolveExpr(expression.thenBranch, scope)
                expression.elseBranch?.let { resolveExpr(it, scope) }
            }
            is LambdaExpr       -> {
                val inner = Scope(scope)
                expression.params.forEach { inner.define(Symbol(it.name, SymbolKind.PARAMETER, it.span)) }
                resolveExpr(expression.body, inner)
            }
            is HandleExpr       -> {
                resolveExpr(expression.action, scope)
                expression.clauses.forEach { clause ->
                    val inner = Scope(scope)
                    clause.params.forEach { inner.define(Symbol(it, SymbolKind.PARAMETER, clause.span)) }
                    inner.define(Symbol(RESUME, SymbolKind.LOCAL, clause.span))
                    resolveExpr(clause.body, inner)
                }
            }
            is MatchExpr        -> {
                resolveExpr(expression.scrutinee, scope)
                expression.branches.forEach { branch ->
                    val inner = Scope(scope)
                    branch.pattern?.let { declarePattern(it, inner) }
                    branch.pattern?.let { checkConstructors(it, inner) }
                    branch.guard?.let { resolveExpr(it, inner) }
                    resolveExpr(branch.body, inner)
                }
            }
            is TupleExpr        -> expression.elements.forEach { resolveExpr(it, scope) }
            is TupleIndexExpr   -> resolveExpr(expression.receiver, scope)
            is SuperExpr        -> expression.traitName?.let { checkType(it, expression.span) }
        }
    }

    private fun checkConstructors(pattern: Pattern, scope: Scope) {
        when (pattern) {
            is ConstructorPattern -> {
                checkValue(pattern.name, pattern.span, scope)
                pattern.arguments.forEach { checkConstructors(it, scope) }
            }
            is TuplePattern   -> pattern.elements.forEach { checkConstructors(it, scope) }
            is OrPattern      -> pattern.alternatives.forEach { checkConstructors(it, scope) }
            is LiteralPattern -> resolveExpr(pattern.expression, scope)
            else              -> Unit
        }
    }

    private fun resolveBlock(block: BlockExpr, outer: Scope) {
        val scope = Scope(outer)
        block.statements.forEach { statement ->
            when (statement) {
                is ExprStatement -> resolveExpr(statement.expression, scope)
                is DeclStatement -> {
                    val decl = statement.declaration
                    when (decl) {
                        is LetDecl      -> {
                            decl.initializer?.let { resolveExpr(it, scope) }
                            decl.byHandler?.let { resolveExpr(it.initial, scope) }
                            if (decl.pattern != null) {
                                declarePattern(decl.pattern, scope)
                            } else {
                                scope.define(Symbol(decl.name, SymbolKind.LOCAL, decl.span))
                            }
                        }
                        is FunctionDecl -> {
                            scope.define(Symbol(decl.name, SymbolKind.FUNCTION, decl.span))
                            resolveFunction(decl, scope)
                        }
                        else            -> resolveDeclaration(decl, scope)
                    }
                }
            }
        }
    }

    private fun checkValue(name: String, span: Span, scope: Scope) {
        if (scope.lookup(name) != null)
            return
        if (name in imports || wildcardImport)
            return
        if (name in BUILTIN_VALUES)
            return
        diagnostics.error("Unknown name '$name'", span)
    }

    private fun checkType(name: String, span: Span) {
        if (types.lookup(name) != null)
            return
        if (name in imports || wildcardImport)
            return
        if (name in BUILTIN_TYPES)
            return
        diagnostics.error("Unknown type '$name'", span)
    }
}
