package dev.natsu.type

import dev.natsu.syntax.FunctionDecl

class FunctionSignature(val decl: FunctionDecl,
                        val typeParams: List<TVar>,
                        val classParams: List<TVar>,
                        val paramTypes: List<Type>,
                        val resultType: Type,
                        val row: Row,
                        val type: Type,
                        val scheme: Scheme,
                        val typeScope: TypeScope,
                        val owner: String?,
                        val isMethod: Boolean,
                        val receiverType: Type? = null)