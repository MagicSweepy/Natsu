package dev.natsu.backend.runtime

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

object NatsuRuntime {
    private var reader: BufferedReader? = null

    @JvmStatic
    fun useInput(stream: InputStream) {
        reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
    }

    @JvmStatic
    fun readln(): String {
        val current = reader ?: BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8)).also { reader = it }
        return current.readLine() ?: ""
    }

    @JvmStatic
    fun print(value: Any?) {
        System.out.print(render(value))
    }

    @JvmStatic
    fun println(value: Any?) {
        System.out.println(render(value))
    }

    @JvmStatic
    fun noMatch(): Any? = throw IllegalStateException("No matching branch")

    @JvmStatic
    fun panic(value: Any?): Any? = throw IllegalStateException("panic: ${render(value)}")

    @JvmStatic
    fun render(value: Any?): String = when {
        value == null     -> "()"
        value is Array<*> -> value.joinToString(", ", "(", ")") { render(it) }
        else              -> value.toString()
    }

    @JvmStatic
    fun add(left: Any?, right: Any?): Any?
        = if (left is String && right is String) left + right else numeric(left, right, '+')

    @JvmStatic
    fun subtract(left: Any?, right: Any?): Any? = numeric(left, right, '-')

    @JvmStatic
    fun multiply(left: Any?, right: Any?): Any? = numeric(left, right, '*')

    @JvmStatic
    fun divide(left: Any?, right: Any?): Any? = numeric(left, right, '/')

    @JvmStatic
    fun remainder(left: Any?, right: Any?): Any? = numeric(left, right, '%')

    @JvmStatic
    fun bitAnd(left: Any?, right: Any?): Any = asLong(left) and asLong(right)

    @JvmStatic
    fun bitOr(left: Any?, right: Any?): Any = asLong(left) or asLong(right)

    @JvmStatic
    fun and(left: Any?, right: Any?): Any = asBool(left) && asBool(right)

    @JvmStatic
    fun or(left: Any?, right: Any?): Any = asBool(left) || asBool(right)

    @JvmStatic
    fun not(value: Any?): Any = !asBool(value)

    @JvmStatic
    fun negate(value: Any?): Any = when (value) {
        is Double -> -value
        else      -> -asLong(value)
    }

    @JvmStatic
    fun positive(value: Any?): Any? = when (value) {
        is Double -> value
        is Long   -> value
        else      -> asLong(value)
    }

    @JvmStatic
    fun equal(left: Any?, right: Any?): Any = valuesEqual(left, right)

    @JvmStatic
    fun notEqual(left: Any?, right: Any?): Any = !valuesEqual(left, right)

    @JvmStatic
    fun less(left: Any?, right: Any?): Any = compare(left, right) < 0

    @JvmStatic
    fun lessEqual(left: Any?, right: Any?): Any = compare(left, right) <= 0

    @JvmStatic
    fun greater(left: Any?, right: Any?): Any = compare(left, right) > 0

    @JvmStatic
    fun greaterEqual(left: Any?, right: Any?): Any = compare(left, right) >= 0

    private fun numeric(left: Any?, right: Any?, operator: Char): Any {
        if (left is Double || right is Double) {
            val l = asDouble(left)
            val r = asDouble(right)
            return when (operator) {
                '+'  -> l + r
                '-'  -> l - r
                '*'  -> l * r
                '/'  -> if (r == 0.0) throw ArithmeticException("Division by zero") else l / r
                else -> if (r == 0.0) throw ArithmeticException("Division by zero") else l % r
            }
        }
        val l = asLong(left)
        val r = asLong(right)
        return when (operator) {
            '+'  -> l + r
            '-'  -> l - r
            '*'  -> l * r
            '/'  -> if (r == 0L) throw ArithmeticException("Division by zero") else l / r
            else -> if (r == 0L) throw ArithmeticException("Division by zero") else l % r
        }
    }

    private fun asLong(value: Any?): Long = when (value) {
        is Long  -> value
        is Int   -> value.toLong()
        is Short -> value.toLong()
        is Byte  -> value.toLong()
        else     -> throw IllegalStateException("Expected an integer, found $value")
    }

    private fun asDouble(value: Any?): Double = when (value) {
        is Double -> value
        is Long   -> value.toDouble()
        is Int    -> value.toDouble()
        else      -> throw IllegalStateException("Expected a number, found $value")
    }

    private fun asBool(value: Any?): Boolean = value as? Boolean
        ?: throw IllegalStateException("Expected a boolean, found $value")

    private fun compare(left: Any?, right: Any?): Int = when {
        left is Long && right is Long       -> left.compareTo(right)
        left is Double && right is Double   -> left.compareTo(right)
        left is String && right is String   -> left.compareTo(right)
        left is Char && right is Char       -> left.compareTo(right)
        else                                -> throw IllegalStateException("Values are not comparable: $left, $right")
    }

    @JvmStatic
    fun valuesEqual(left: Any?, right: Any?): Boolean = when {
        left == null && right == null      -> true
        left is Array<*> && right is Array<*> -> left.size == right.size && left.indices.all { valuesEqual(left[it], right[it]) }
        left is Long && right is Long      -> left == right
        left is Double && right is Double  -> left == right
        left is Boolean && right is Boolean -> left == right
        left is Char && right is Char      -> left == right
        left is String && right is String  -> left == right
        else                               -> left == right
    }
}
