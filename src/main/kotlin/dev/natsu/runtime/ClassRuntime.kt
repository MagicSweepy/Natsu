package dev.natsu.runtime

import dev.natsu.core.CExpr

class ClassRuntime(override val name: String,
                   val params: List<RuntimeParameter>,
                   val constructorFields: Set<String>,
                   val parent: ClassRuntime?,
                   val parentArguments: List<CExpr>,
                   val traits: List<TraitRuntime>,
                   val fieldInitializers: List<FieldRuntime>,
                   override val methods: Map<String, MethodRuntime>) : MethodOwner

class TraitRuntime(override val name: String,
                   override val methods: Map<String, MethodRuntime>) : MethodOwner

class EnumRuntime(override val name: String,
                  override val methods: Map<String, MethodRuntime>,
                  val traits: List<TraitRuntime>) : MethodOwner

class FieldRuntime(val name: String, val initializer: CExpr, val isLazy: Boolean)