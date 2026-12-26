package dev.natsu.scope

import dev.natsu.source.ModuleSourceMap
import dev.natsu.syntax.ConstructorPattern
import dev.natsu.syntax.FieldAccessExpr
import dev.natsu.syntax.ModuleAST

class ModuleScope(val namespace: String,
                  val moduleId: String,
                  val file: String,
                  val module: ModuleAST,
                  val values: Scope,
                  val types: Scope,
                  val enumCases: Map<String, List<Symbol>>,
                  val effectOperations: Map<String, List<Symbol>>,
                  val imports: ImportScope,
                  val qualifiedAccess: Map<FieldAccessExpr, QualifiedValue> = emptyMap(),
                  val qualifiedConstructors: Map<ConstructorPattern, QualifiedValue> = emptyMap(),
                  val declaredMembers: Map<String, Map<String, Symbol>> = emptyMap(),
                  val references: List<Reference> = emptyList(),
                  val sourceMap: ModuleSourceMap? = null)
