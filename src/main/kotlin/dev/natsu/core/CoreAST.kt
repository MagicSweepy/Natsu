package dev.natsu.core

import dev.natsu.syntax.BinaryOperator
import dev.natsu.syntax.Span
import dev.natsu.syntax.UnaryOperator
import dev.natsu.type.Row
import dev.natsu.type.RowVar
import dev.natsu.type.TVar
import dev.natsu.type.Type

data class CParam(val name: String, val type: Type, val byName: Boolean = false)

data class CClassParam(val name: String, val type: Type, val byName: Boolean, val isField: Boolean)

data class CField(val name: String, val initializer: CExpr, val lazy: Boolean, val type: Type, val span: Span)

data class CMethod(val name: String,
                   val typeParams: List<TVar>,
                   val rowParams: List<RowVar>,
                   val params: List<CParam>,
                   val resultType: Type,
                   val row: Row,
                   val body: CExpr,
                   val span: Span,
                   val tailrec: Boolean = false,
                   val isInline: Boolean = false,
                   val isOpen: Boolean = false)

data class CMethodSignature(val name: String,
                            val typeParams: List<TVar>,
                            val rowParams: List<RowVar>,
                            val params: List<CParam>,
                            val resultType: Type,
                            val row: Row,
                            val span: Span)

data class CParentClass(val name: String, val arguments: List<CExpr>, val span: Span)

data class CClass(val name: String,
                  val typeParams: List<TVar>,
                  val params: List<CClassParam>,
                  val parent: CParentClass?,
                  val traits: List<String>,
                  val fields: List<CField>,
                  val methods: List<CMethod>,
                  val span: Span,
                  val abstractMethods: List<CMethodSignature> = emptyList())

data class CTrait(val name: String,
                  val typeParams: List<TVar>,
                  val methods: List<CMethod>,
                  val span: Span,
                  val abstractMethods: List<CMethodSignature> = emptyList(),
                  val parents: List<String> = emptyList())

data class CEnumCase(val name: String, val fields: List<CParam>, val span: Span)

data class CEnum(val name: String,
                 val typeParams: List<TVar>,
                 val traits: List<String>,
                 val cases: List<CEnumCase>,
                 val methods: List<CMethod>,
                 val span: Span)

data class COperation(val name: String, val arity: Int, val span: Span)

data class CEffect(val name: String,
                   val typeParams: List<TVar>,
                   val operations: List<COperation>,
                   val span: Span)

data class CObject(val name: String,
                   val parent: CParentClass?,
                   val traits: List<String>,
                   val fields: List<CField>,
                   val methods: List<CMethod>,
                   val span: Span)

data class CExpose(val name: String,
                   val typeParams: List<TVar>,
                   val params: List<CParam>,
                   val hasParameterList: Boolean,
                   val members: List<CMethod>,
                   val targetType: Type,
                   val span: Span)

data class CFunction(val name: String,
                     val typeParams: List<TVar>,
                     val rowParams: List<RowVar>,
                     val params: List<CParam>,
                     val resultType: Type,
                     val row: Row,
                     val body: CExpr,
                     val span: Span,
                     val tailrec: Boolean = false,
                     val isInline: Boolean = false)

data class CLetFun(val name: String,
                   val typeParams: List<TVar>,
                   val rowParams: List<RowVar>,
                   val params: List<CParam>,
                   val resultType: Type,
                   val row: Row,
                   val body: CExpr,
                   val rest: CExpr,
                   val tailrec: Boolean,
                   override val span: Span) : CExpr {
    override val type: Type get() = rest.type
}

data class CValue(val name: String,
                  val pattern: CPattern?,
                  val value: CExpr,
                  val lazy: Boolean,
                  val type: Type,
                  val span: Span)