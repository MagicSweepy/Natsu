package dev.natsu.runtime

import dev.natsu.syntax.Argument
import dev.natsu.syntax.Expr

data class ClassRuntime(override val name: String,
                        val params: List<RuntimeParameter>,
                        val constructorFields: Set<String>,
                        val parent: ClassRuntime?,
                        val parentArguments: List<Argument>,
                        val traits: List<TraitRuntime>,
                        val fieldInitializers: List<FieldRuntime>,
                        override val methods: Map<String, MethodRuntime>) : MethodOwner

data class TraitRuntime(override val name: String,
                        override val methods: Map<String, MethodRuntime>) : MethodOwner

class FieldRuntime(val name: String, val initializer: Expr, val isLazy: Boolean)