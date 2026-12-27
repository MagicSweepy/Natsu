package dev.natsu.type

import dev.natsu.diagnostic.DiagnosticEdit
import dev.natsu.diagnostic.DiagnosticFix
import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.diagnostic.Suggestions
import dev.natsu.scope.ModuleTable
import dev.natsu.syntax.ByNeedTypeAST
import dev.natsu.syntax.ClassDecl
import dev.natsu.syntax.Decl
import dev.natsu.syntax.EffectAnnotation
import dev.natsu.syntax.EffectDecl
import dev.natsu.syntax.EffectLabel
import dev.natsu.syntax.EnumDecl
import dev.natsu.syntax.FunctionTypeAST
import dev.natsu.syntax.NamedTypeAST
import dev.natsu.syntax.QualifiedName
import dev.natsu.syntax.Span
import dev.natsu.syntax.TraitDecl
import dev.natsu.syntax.TupleTypeAST
import dev.natsu.syntax.TypeAST
import dev.natsu.syntax.TypeLambdaAST
import dev.natsu.syntax.TypeParam
import dev.natsu.syntax.UnitTypeAST
import dev.natsu.syntax.WildcardTypeAST

class TypeResolver(private val fresh: Fresh,
                   private val environment: TypeEnvironment,
                   private val modules: ModuleTable,
                   private val diagnostics: DiagnosticPool,
                   private val level: Int,
                   private val rows: RowScope = RowScope(fresh, null)) {
    fun resolve(type: TypeAST, scope: TypeScope, expected: Kind = Star): Type = when (type) {
        is NamedTypeAST    -> resolveNamed(type, scope, expected)
        is FunctionTypeAST -> {
            val params = type.params.map { resolve(it, scope, Star) }
            val result = resolve(type.result, scope, Star)
            val row = type.effect?.let { resolveEffect(it, scope) } ?: ClosedRow(emptySet())
            checkKind(Star, expected, type.span)
            TFun(params, result, row)
        }
        is TupleTypeAST    -> {
            val elements = type.elements.map { resolve(it, scope, Star) }
            checkKind(Star, expected, type.span)
            TTuple(elements)
        }
        is UnitTypeAST     -> {
            checkKind(Star, expected, type.span)
            TConst("Unit")
        }
        is WildcardTypeAST -> {
            diagnostics.error("Wildcard types are only valid in kind parameter lists (TODO)", type.span)
            fresh.typeVar(level)
        }
        is TypeLambdaAST   -> resolveTypeLambda(type, scope, expected)
        is ByNeedTypeAST   -> resolve(type.type, scope, expected)
    }

    fun resolveEffect(annotation: EffectAnnotation, scope: TypeScope): Row {
        val labels = annotation.labels.map { label -> resolveEffectLabel(label, scope) }.toSet()
        val variable = annotation.rowVariable
        return if (variable == null) {
            ClosedRow(labels)
        } else {
            OpenRow(labels, rows.findOrCreate(variable, level, rigid = true))
        }
    }

    private fun resolveEffectLabel(label: EffectLabel, scope: TypeScope): RowLabel {
        if (label.name == "exn") {
            val payload = when (label.arguments.size) {
                0    -> fresh.typeVar(0).also { it.inferred = true }
                1    -> resolve(label.arguments[0], scope, Star)
                else -> {
                    diagnostics.error("Exception effect takes one payload type", label.span)
                    TConst("String")
                }
            }
            return RowLabel("exn", listOf(payload))
        }
        val header = environment.find(label.name)
        if (header == null) {
            if (label.arguments.isNotEmpty()) {
                diagnostics.error("Effect '${label.name}' does not take type parameters", label.span)
            }
            return RowLabel(label.name)
        }
        if (label.arguments.size != header.paramKinds.size) {
            diagnostics.error(
                "Effect '${label.name}' expects ${header.paramKinds.size} type argument(s), found ${label.arguments.size}",
                label.span,
            )
        }
        val arguments = label.arguments.mapIndexed { index, argument ->
            resolve(argument, scope, header.paramKinds.getOrElse(index) { Star })
        }
        return RowLabel(label.name, arguments)
    }

    private fun resolveNamed(type: NamedTypeAST, scope: TypeScope, expected: Kind): Type {
        if (type.name.parts.size > 1) {
            val header = qualifiedHeader(type.name)
            if (header == null) {
                val modulePath = type.name.parts.dropLast(1).joinToString(".")
                val diagnosticSpan = type.name.span
                val module = modules.find(modulePath)
                val fixes = if (module == null) {
                    moduleNameFixes(type.name, modulePath)
                } else {
                    symbolFixes(type.name, module)
                }
                diagnostics.error(
                    "Unknown type '${type.name.text}'",
                    diagnosticSpan,
                    code = "unknown-type",
                    fixes = fixes,
                )
                return fresh.typeVar(level, Unknown)
            }
            return applyHeader(header, type.arguments, scope, expected, type.span)
        }

        val name = type.name.parts[0]
        val parameter = scope.find(name)
        if (parameter != null) {
            return applyParameter(parameter.typeVar, type.arguments, scope, expected, type.span)
        }

        val header = environment.find(name)
        if (header == null) {
            diagnostics.error(
                "Unknown type '$name'",
                type.name.span,
                code = "unknown-type",
                fixes = typeFixes(name, type.name.span, scope),
            )
            return fresh.typeVar(level, Unknown)
        }
        return applyHeader(header, type.arguments, scope, expected, type.span)
    }

    private fun typeFixes(name: String, span: Span, scope: TypeScope): List<DiagnosticFix> {
        val candidates = LinkedHashSet<String>()
        candidates.addAll(environment.names())
        candidates.addAll(scope.names())
        return Suggestions.nearest(name, candidates).map { candidate ->
            DiagnosticFix(
                "Replace '$name' with '$candidate'",
                listOf(DiagnosticEdit(span, candidate)),
            )
        }
    }

    private fun moduleNameFixes(name: QualifiedName, module: String): List<DiagnosticFix> {
        val candidates = modules.all().map { it.namespace }
        val last = lastPartSpan(name)
        val moduleSpan = Span(name.span.start, (last.start - 1).coerceAtLeast(name.span.start))
        return Suggestions.nearest(module, candidates).map { candidate ->
            DiagnosticFix(
                "Replace module '$module' with '$candidate'",
                listOf(DiagnosticEdit(moduleSpan, candidate)),
            )
        }
    }

    private fun symbolFixes(name: QualifiedName, module: dev.natsu.scope.ModuleScope): List<DiagnosticFix> {
        val candidates = module.types.lookupLocalAll().map { it.name } +
            module.enumCases.keys +
            module.effectOperations.keys
        val last = name.parts.last()
        return Suggestions.nearest(last, candidates).map { candidate ->
            DiagnosticFix(
                "Replace '$last' with '$candidate'",
                listOf(DiagnosticEdit(lastPartSpan(name), candidate)),
            )
        }
    }

    private fun lastPartSpan(name: QualifiedName): Span {
        val end = name.span.end
        val last = name.parts.lastOrNull() ?: return name.span
        return Span((end - last.length).coerceAtLeast(name.span.start), end)
    }

    private fun applyHeader(header: TypeHeader,
                            arguments: List<TypeAST>,
                            scope: TypeScope,
                            expected: Kind,
                            span: Span): Type {
        if (arguments.isNotEmpty() && arguments.any { it is WildcardTypeAST }) {
            diagnostics.error("Partial type application is not supported; write a type lambda (TODO)", span)
        }
        val kind = header.kind
        return when (kind) {
            is Unknown -> {
                val resolved = arguments.map { resolve(it, scope, Star) }
                checkKind(Star, expected, span)
                if (arguments.isEmpty()) TConst(header.name, kind) else TApp(TConst(header.name, kind), resolved)
            }
            is Star    -> {
                if (arguments.isNotEmpty()) {
                    diagnostics.error("Type '${header.name}' does not take type arguments", span)
                }
                arguments.forEach { resolve(it, scope, Star) }
                checkKind(Star, expected, span)
                TConst(header.name, Star)
            }
            is Arrow   -> {
                val resolved = arguments.mapIndexed { index, argument ->
                    resolve(argument, scope, header.paramKinds.getOrElse(index) { Star })
                }
                if (arguments.isNotEmpty() && arguments.size != kind.arity) {
                    diagnostics.error("Type '${header.name}' expects ${kind.arity} type argument(s), found ${arguments.size}", span)
                }
                if (arguments.isEmpty()) {
                    if (expected == Star) {
                        diagnostics.error("Type '${header.name}' expects ${kind.arity} type argument(s)", span)
                        return TConst(header.name, kind)
                    }
                    checkKind(kind, expected, span)
                    return TConst(header.name, kind)
                }
                checkKind(Star, expected, span)
                TApp(TConst(header.name, kind), resolved)
            }
        }
    }

    private fun applyParameter(variable: TVar,
                               arguments: List<TypeAST>,
                               scope: TypeScope,
                               expected: Kind,
                               span: Span): Type {
        if (arguments.isNotEmpty() && arguments.any { it is WildcardTypeAST }) {
            diagnostics.error("Partial type application is not supported; write a type lambda (TODO)", span)
        }
        val kind = variable.kind
        if (kind is Arrow) {
            val resolved = arguments.map { resolve(it, scope, Star) }
            if (arguments.isNotEmpty() && arguments.size != kind.arity) {
                diagnostics.error("Type constructor '${variable.name}' expects ${kind.arity} type argument(s), found ${arguments.size}", span)
            }
            if (arguments.isEmpty()) {
                if (expected == Star) {
                    return variable
                }
                checkKind(kind, expected, span)
                return variable
            }
            checkKind(Star, expected, span)
            return TApp(variable, resolved)
        }

        if (arguments.isNotEmpty()) {
            diagnostics.error("Type '${variable.name}' does not take type arguments", span)
        }
        checkKind(kind, expected, span)
        return variable
    }

    private fun resolveTypeLambda(type: TypeLambdaAST, scope: TypeScope, expected: Kind): Type {
        val inner = TypeScope(scope)
        val parameters = type.params.map { parameter ->
            val variable = fresh.typeVar(level, kindOf(parameter), parameter.name, rigid = true)
            inner.define(parameter.name, TypeParamInfo(variable))
            variable
        }
        val body = resolve(type.body, inner, Star)
        val kind = Arrow(parameters.size)
        checkKind(kind, expected, type.span)
        return TLambda(parameters, body)
    }

    private fun qualifiedHeader(name: QualifiedName): TypeHeader? {
        val module = modules.find(name.parts.dropLast(1).joinToString(".")) ?: return null
        val declaration = module.module.declarations.firstOrNull { declarationName(it) == name.parts.last() }
            ?: return null
        val parameters = typeParameters(declaration)
        return TypeHeader.of(name.parts.last(), parameters.map { kindOf(it) })
    }

    private fun declarationName(decl: Decl): String? = when (decl) {
        is EffectDecl -> decl.name
        is EnumDecl   -> decl.name
        is TraitDecl  -> decl.name
        is ClassDecl  -> decl.name
        else          -> null
    }

    private fun typeParameters(decl: Decl): List<TypeParam> = when (decl) {
        is EffectDecl -> decl.typeParams
        is EnumDecl   -> decl.typeParams
        is TraitDecl  -> decl.typeParams
        is ClassDecl  -> decl.typeParams
        else          -> emptyList()
    }

    private fun kindOf(parameter: TypeParam): Kind
        = if (parameter.kindParams.isEmpty()) Star else Arrow(parameter.kindParams.size)

    private fun checkKind(actual: Kind, expected: Kind, span: Span) {
        if (actual == Unknown || expected == Unknown || actual == expected)
            return
        diagnostics.error("Expected ${describe(expected)}, found ${describe(actual)}", span)
    }

    private fun describe(kind: Kind): String = when (kind) {
        is Star    -> "a proper type"
        is Arrow   -> "a type constructor of arity ${kind.arity}"
        is Unknown -> "a type"
    }
}