package dev.natsu.type

import dev.natsu.diagnostic.DiagnosticPool
import dev.natsu.scope.ModuleTable
import dev.natsu.scope.ResolveResult
import dev.natsu.syntax.FunctionDecl

object TypeCheck {
    fun check(resolved: ResolveResult,
              modules: ModuleTable = ModuleTable.EMPTY,
              imported: Map<FunctionDecl, FunctionSignature> = emptyMap(),
              cached: Map<String, FunctionSignature> = emptyMap()): TypeCheckResult {
        val diagnostics = DiagnosticPool()
        TailrecChecker(diagnostics).check(resolved.moduleScope.module)
        val fresh = Fresh()
        val unifier = Unifier(fresh)
        val universe = TypeUniverse(resolved.moduleScope, modules, diagnostics, fresh, imported, cached).build()
        val checker = TypeChecker(universe, diagnostics, fresh, unifier)
        val inferred = checker.check()
        return TypeCheckResult(diagnostics.items,
                               inferred,
                               checker.expressionTypes,
                               checker.lambdaParameterTypes,
                               checker.localFunctionSignatures,
                               checker.localExposeParameters,
                               universe,
                               universe.exportedSignatures(),
                               checker.memberReferences,
                               checker.extensionSelections,
                               checker.operatorSelections,
                               checker.infixSelections,
                               checker.varargCalls)
    }
}