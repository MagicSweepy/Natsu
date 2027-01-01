package dev.natsu.builtin

import dev.natsu.type.ClosedRow
import dev.natsu.type.Fresh
import dev.natsu.type.RowLabel
import dev.natsu.type.Scheme
import dev.natsu.type.TConst
import dev.natsu.type.TFun
import dev.natsu.type.TVar
import dev.natsu.type.Type

/**
 * A compiler builtin. The same [name] is the runtime method on both backends: `NatsuRuntime.<name>` on the
 * JVM (Object arguments in, Object result out) and an entry in the interpreter's builtin table.
 */
class Builtin(
    val name: String,
    val arity: Int,
    val withSpan: Boolean = false,
    val scheme: (Fresh) -> Scheme,
    val internal: Boolean = false,
)

object Builtins {
    private val pure = ClosedRow(emptySet())
    private val io = ClosedRow(setOf(RowLabel("io")))

    private fun monomorphic(params: List<Type>, result: Type, row: ClosedRow): (Fresh) -> Scheme = { fresh ->
        Scheme(emptyList(), emptyList(), TFun(params, result, row))
    }

    private fun polymorphic(build: (TVar) -> TFun): (Fresh) -> Scheme = { fresh ->
        val variable = fresh.typeVar(0)
        Scheme(listOf(variable), emptyList(), build(variable))
    }

    private fun string(name: String, arity: Int, result: Type, params: List<Type> = List(arity) { TConst("String") }) =
        Builtin(name, arity, scheme = monomorphic(params, result, pure))

    val all: List<Builtin> = listOf(
        Builtin("println", 1, scheme = monomorphic(listOf(TConst("String")), TConst("Unit"), io)),
        Builtin("print", 1, scheme = monomorphic(listOf(TConst("String")), TConst("Unit"), io)),
        Builtin("readln", 0, scheme = monomorphic(emptyList(), TConst("String"), io)),
        Builtin("panic", 1, withSpan = true, scheme = polymorphic { payload ->
            TFun(listOf(payload), TConst("Nothing"), pure)
        }),
        Builtin("show", 1, scheme = polymorphic { value ->
            TFun(listOf(value), TConst("String"), pure)
        }),
        string("stringLength", 1, TConst("Int")),
        string("stringCharAt", 2, TConst("Char"), listOf(TConst("String"), TConst("Int"))),
        string("stringSubstring", 3, TConst("String"), listOf(TConst("String"), TConst("Int"), TConst("Int"))),
        string("stringIndexOf", 2, TConst("Int")),
        string("stringStartsWith", 2, TConst("Bool")),
        string("stringEndsWith", 2, TConst("Bool")),
        string("stringUpperCase", 1, TConst("String")),
        string("stringLowerCase", 1, TConst("String")),
        string("stringTrim", 1, TConst("String")),
        string("stringCompare", 2, TConst("Int")),
        Builtin("charCode", 1, scheme = monomorphic(listOf(TConst("Char")), TConst("Int"), pure)),
        Builtin("charFromCode", 1, scheme = monomorphic(listOf(TConst("Int")), TConst("Char"), pure)),
        Builtin("intAbs", 1, scheme = monomorphic(listOf(TConst("Int")), TConst("Int"), pure)),
        Builtin("intMin", 2, scheme = monomorphic(listOf(TConst("Int"), TConst("Int")), TConst("Int"), pure)),
        Builtin("intMax", 2, scheme = monomorphic(listOf(TConst("Int"), TConst("Int")), TConst("Int"), pure)),
        Builtin("doubleAbs", 1, scheme = monomorphic(listOf(TConst("Double")), TConst("Double"), pure)),
        Builtin("doubleMin", 2, scheme = monomorphic(listOf(TConst("Double"), TConst("Double")), TConst("Double"), pure)),
        Builtin("doubleMax", 2, scheme = monomorphic(listOf(TConst("Double"), TConst("Double")), TConst("Double"), pure)),
        Builtin("intToDouble", 1, scheme = monomorphic(listOf(TConst("Int")), TConst("Double"), pure)),
        Builtin("doubleToInt", 1, scheme = monomorphic(listOf(TConst("Double")), TConst("Int"), pure)),
        Builtin("intToString", 2, scheme = monomorphic(listOf(TConst("Int"), TConst("Int")), TConst("String"), pure)),
        numericBinary("__numericAdd"),
        numericBinary("__numericSubtract"),
        numericBinary("__numericMultiply"),
        numericBinary("__numericDivide"),
        numericBinary("__numericRemainder"),
        numericConversion("__numericToByte", "Byte"),
        numericConversion("__numericToShort", "Short"),
        numericConversion("__numericToInt", "Int"),
        numericConversion("__numericToLong", "Long"),
        numericConversion("__numericToFloat", "Float"),
        numericConversion("__numericToDouble", "Double"),
    )

    private fun numericBinary(name: String): Builtin = Builtin(name, 2, scheme = { fresh ->
        val type = fresh.typeVar(0)
        Scheme(listOf(type), emptyList(), TFun(listOf(type, type), type, pure))
    }, internal = true)

    private fun numericConversion(name: String, result: String): Builtin = Builtin(name, 1, scheme = { fresh ->
        val type = fresh.typeVar(0)
        Scheme(listOf(type), emptyList(), TFun(listOf(type), TConst(result), pure))
    }, internal = true)

    val byName: Map<String, Builtin> = all.associateBy { it.name }

    val internalNames: Set<String> = byName.values.filter { it.internal }.map { it.name }.toSet()

    val names: Set<String> = byName.keys - internalNames
}
