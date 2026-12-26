package dev.natsu.type

import dev.natsu.diagnostic.Diagnostic
import dev.natsu.scope.Reference
import dev.natsu.syntax.ExposeDecl
import dev.natsu.syntax.Expr
import dev.natsu.syntax.FunctionDecl
import dev.natsu.syntax.LambdaParameter

data class TypeCheckResult(val diagnostics: List<Diagnostic>,
                           val inferred: Map<String, Type>,
                           val expressionTypes: Map<Expr, Type>,
                           val lambdaParameterTypes: Map<LambdaParameter, Type>,
                           val localFunctionSignatures: Map<FunctionDecl, FunctionSignature>,
                           val localExposeParameters: Map<ExposeDecl, List<Type>>,
                           val universe: TypeUniverse,
                           val signatures: Map<String, FunctionSignature> = emptyMap(),
                           val memberReferences: List<Reference> = emptyList())