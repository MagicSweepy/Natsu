package dev.natsu.type

import dev.natsu.scope.SymbolKind
import dev.natsu.syntax.Visibility

data class TypeMember(val name: String, val kind: SymbolKind)

class FieldInfo(val type: Type, val visibility: Visibility)

class MethodInfo(val classParams: List<TVar>,
                 val scheme: Scheme,
                 val visibility: Visibility,
                 val hasBody: Boolean = false,
                 val isOpen: Boolean = false,
                 val isOverride: Boolean = false,
                 val isOperator: Boolean = false,
                 val isInfix: Boolean = false,
                 val vararg: Boolean = false)

class ClassInfo(val name: String,
                val typeParams: List<TVar>,
                val fields: Map<String, FieldInfo>,
                val methods: Map<String, MethodInfo>,
                val parents: List<Type>,
                val constructor: Scheme?,
                val isAbstract: Boolean,
                val isOpen: Boolean = false,
                val isInline: Boolean = false,
                val namespace: String = "")

class ObjectInfo(val name: String,
                 val fields: Map<String, FieldInfo>,
                 val methods: Map<String, MethodInfo>,
                 val parents: List<Type>,
                 val isInline: Boolean = false,
                 val namespace: String = "")

class TraitInfo(val name: String,
                val typeParams: List<TVar>,
                val methods: Map<String, MethodInfo>,
                val parents: List<Type>)

class EnumInfo(val name: String,
               val typeParams: List<TVar>,
               val cases: List<CaseInfo>,
               val methods: Map<String, MethodInfo>,
               val parents: List<Type>,
               val namespace: String = "")

class CaseInfo(val name: String,
               val scheme: Scheme,
               val fieldNames: List<String?>,
               val fieldTypes: List<Type>)

class ExposeInfo(val name: String,
                 val typeParams: List<TVar>,
                 val paramTypes: List<Type>,
                 val target: Type,
                 val methods: Map<String, MethodInfo>,
                 val isInline: Boolean = false,
                 val namespace: String = "")

class EffectInfo(val name: String,
                 val typeParams: List<TVar>,
                 val operations: Map<String, OperationInfo>)

class OperationInfo(val name: String,
                    val scheme: Scheme,
                    val paramTypes: List<Type>,
                    val resultType: Type,
                    val effect: String)