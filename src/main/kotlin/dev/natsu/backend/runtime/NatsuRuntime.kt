package dev.natsu.backend.runtime

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

object NatsuRuntime {
    /**
     * Runtime verification switches. Enabled by default; disable with `-Dnatsu.checks=false` or
     * `NATSU_RUNTIME_CHECKS=0` to measure or ship the unchecked fast path.
     */
    @JvmField
    var checks: Boolean =
        System.getProperty("natsu.checks")?.lowercase() != "false" &&
            System.getenv("NATSU_RUNTIME_CHECKS")?.lowercase() != "0"

    private var reader: BufferedReader? = null

    @JvmStatic
    fun useInput(stream: InputStream) {
        reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
    }

    @JvmStatic
    fun readln(): Any? {
        val current = reader ?: BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8)).also { reader = it }
        return current.readLine() ?: ""
    }

    @JvmStatic
    fun print(value: Any?): Any? {
        System.out.print(render(value))
        return null
    }

    @JvmStatic
    fun println(value: Any?): Any? {
        System.out.println(render(value))
        return null
    }

    @JvmStatic
    fun show(value: Any?): Any? = render(value)

    @JvmStatic
    fun stringLength(value: Any?): Any? = string(value).length.toLong()

    @JvmStatic
    fun stringCharAt(value: Any?, index: Any?): Any? = string(value)[index(index, string(value).length)]

    @JvmStatic
    fun stringSubstring(value: Any?, begin: Any?, end: Any?): Any? {
        val text = string(value)
        val from = index(begin, text.length)
        val to = index(end, text.length)
        return text.substring(from, to)
    }

    @JvmStatic
    fun stringIndexOf(value: Any?, needle: Any?): Any? = string(value).indexOf(string(needle)).toLong()

    @JvmStatic
    fun stringStartsWith(value: Any?, prefix: Any?): Any? = string(value).startsWith(string(prefix))

    @JvmStatic
    fun stringEndsWith(value: Any?, suffix: Any?): Any? = string(value).endsWith(string(suffix))

    @JvmStatic
    fun stringUpperCase(value: Any?): Any? = string(value).uppercase()

    @JvmStatic
    fun stringLowerCase(value: Any?): Any? = string(value).lowercase()

    @JvmStatic
    fun stringTrim(value: Any?): Any? = string(value).trim()

    @JvmStatic
    fun stringCompare(value: Any?, other: Any?): Any? = string(value).compareTo(string(other)).toLong()

    @JvmStatic
    fun charCode(value: Any?): Any? = (value as Char).code.toLong()

    @JvmStatic
    fun charFromCode(value: Any?): Any? = (value as Number).toInt().toChar()

    @JvmStatic
    fun intAbs(value: Any?): Any? = Math.abs(asLong(value))

    @JvmStatic
    fun intMin(left: Any?, right: Any?): Any? = minOf(asLong(left), asLong(right))

    @JvmStatic
    fun intMax(left: Any?, right: Any?): Any? = maxOf(asLong(left), asLong(right))

    @JvmStatic
    fun doubleAbs(value: Any?): Any? = Math.abs(asDouble(value))

    @JvmStatic
    fun doubleMin(left: Any?, right: Any?): Any? = Math.min(asDouble(left), asDouble(right))

    @JvmStatic
    fun doubleMax(left: Any?, right: Any?): Any? = Math.max(asDouble(left), asDouble(right))

    @JvmStatic
    fun intToDouble(value: Any?): Any? = asLong(value).toDouble()

    @JvmStatic
    fun doubleToInt(value: Any?): Any? = asDouble(value).toInt().toLong()

    @JvmStatic
    fun truncateByte(value: Long): Long = value.toByte().toLong()

    @JvmStatic
    fun truncateShort(value: Long): Long = value.toShort().toLong()

    @JvmStatic
    fun truncateInt(value: Long): Long = value.toInt().toLong()

    @JvmStatic
    fun intToString(value: Any?, radix: Any?): Any? {
        val base = asLong(radix).toInt()
        if (base < 2 || base > 36) {
            throw NatsuRuntimeException("Radix must be between 2 and 36, got $base", null, 0, 0)
        }
        return java.lang.Long.toString(asLong(value), base)
    }

    @JvmStatic
    fun noMatch(): Any? = noMatch(null, 0, 0)

    @JvmStatic
    fun noMatch(module: String?, start: Int, end: Int): Any? =
        throw NatsuRuntimeException("No matching branch", module, start, end)

    @JvmStatic
    fun panic(value: Any?): Any? = panic(value, null, 0, 0)

    @JvmStatic
    fun panic(value: Any?, module: String?, start: Int, end: Int): Any? =
        throw NatsuRuntimeException("panic: ${render(value)}", module, start, end)

    @JvmStatic
    fun render(value: Any?): String = when {
        value == null     -> "()"
        value is Array<*> -> value.joinToString(", ", "(", ")") { render(it) }
        else              -> value.toString()
    }

    @JvmStatic
    fun __numericToByte(value: Any?): Any? =
        if (value is Double) value.toInt().toByte().toLong() else asLong(value).toByte().toLong()

    @JvmStatic
    fun __numericToShort(value: Any?): Any? =
        if (value is Double) value.toInt().toShort().toLong() else asLong(value).toShort().toLong()

    @JvmStatic
    fun __numericToInt(value: Any?): Any? =
        if (value is Double) value.toInt().toLong() else asLong(value).toInt().toLong()

    @JvmStatic
    fun __numericToLong(value: Any?): Any? =
        if (value is Double) value.toLong() else asLong(value)

    @JvmStatic
    fun __numericToFloat(value: Any?): Any? = numericDouble(value)

    @JvmStatic
    fun __numericToDouble(value: Any?): Any? = numericDouble(value)

    private fun numericDouble(value: Any?): Double = when (value) {
        is Double -> value
        is Float  -> value.toDouble()
        is Number -> value.toDouble()
        else      -> asDouble(value)
    }

    @JvmStatic
    fun __numericAdd(left: Any?, right: Any?): Any? = add(left, right)

    @JvmStatic
    fun __numericSubtract(left: Any?, right: Any?): Any? = subtract(left, right)

    @JvmStatic
    fun __numericMultiply(left: Any?, right: Any?): Any? = multiply(left, right)

    @JvmStatic
    fun __numericDivide(left: Any?, right: Any?): Any? = divide(left, right)

    @JvmStatic
    fun __numericRemainder(left: Any?, right: Any?): Any? = remainder(left, right)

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

    private fun string(value: Any?): String = value as? String
        ?: throw IllegalStateException("Expected a string, found $value")

    private fun index(value: Any?, length: Int): Int {
        val index = asLong(value).toInt()
        if (index < 0 || index > length) {
            throw NatsuRuntimeException("String index $index is out of bounds (length $length)", null, 0, 0)
        }
        return index
    }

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

    private var handlers: HandlerFrame? = null

    @JvmStatic
    fun currentHandlers(): HandlerFrame? = handlers

    @JvmStatic
    fun setHandlers(frame: HandlerFrame?) {
        handlers = frame
    }

    @JvmStatic
    fun run(step: Step): Any? {
        var current = step
        while (true) {
            val continuation = current.continuation
            if (continuation != null) {
                current = continuation.invoke(current.value)
                continue
            }
            val thunk = current.thunk ?: return current.value
            val saved = handlers
            handlers = current.handlers
            try {
                current = thunk.run()
            } finally {
                handlers = saved
            }
        }
    }

    @JvmStatic
    fun call(continuation: Cont, value: Any?): Step = Step.cont(continuation, value)

    @JvmStatic
    fun moreThunk(thunk: Thunk): Step = Step.more(thunk)

    @JvmStatic
    fun resume(frame: HandlerFrame, resume: Cont, clause: Cont, value: Any?): Step {
        frame.push(clause)
        return Step.cont(resume, value)
    }

    @JvmStatic
    fun handle(frame: HandlerFrame, action: ActionBody): Step = Step.more {
        val saved = handlers
        handlers = frame
        try {
            try {
                action.run(HandlerExit(frame))
            } catch (error: NatsuThrow) {
                val clause = frame.clauses["\$throw"] ?: throw error
                clause.invoke(arrayOf(error.payload), DoneCont(), frame)
            }
        } finally {
            handlers = saved
        }
    }

    @JvmStatic
    fun noMatchStep(): Step = noMatchStep(null, 0, 0)

    @JvmStatic
    fun noMatchStep(module: String?, start: Int, end: Int): Step =
        throw NatsuRuntimeException("No matching branch", module, start, end)

    @JvmStatic
    fun runHandle(frame: HandlerFrame, action: ActionBody): Any? = run(handle(frame, action))

    @JvmStatic
    fun forceValue(value: Any?): Any? = when (value) {
        is NatsuCpsFunction -> run(Step.more { value.invoke(emptyArray(), DoneCont()) })
        else                -> value
    }

    @JvmStatic
    fun drive(action: ActionBody): Any? = run(Step.more { action.run(DoneCont()) })

    @JvmStatic
    fun perform(operation: String, arguments: Array<Any?>, resume: Cont): Step =
        perform(operation, arguments, resume, null, 0, 0)

    @JvmStatic
    fun perform(operation: String,
                arguments: Array<Any?>,
                resume: Cont,
                module: String?,
                start: Int,
                end: Int): Step {
        var frame = handlers
        while (frame != null && !frame.clauses.containsKey(operation)) {
            frame = frame.outer
        }
        if (frame == null) {
            if (operation == "\$throw")
                throw NatsuThrow(arguments.firstOrNull(), module, start, end)
            throw NatsuRuntimeException("Unhandled effect operation '$operation'", module, start, end)
        }
        val clause = frame.clauses.getValue(operation)
        val snapshot = if (states.isEmpty()) emptyList() else snapshotStates(frame.outer)
        var resumer: Cont = if (snapshot.isEmpty()) resume else SnapshotCont(resume, snapshot)
        if (checks && frame.singleShot) resumer = SingleShotResumer(resumer, module, start, end)
        val saved = handlers
        handlers = frame.outer
        try {
            return clause.invoke(arguments, resumer, frame)
        } finally {
            handlers = saved
        }
    }

    class StateEntry(val key: String, @JvmField val value: Any?, @JvmField val owner: HandlerFrame? = null)

    fun snapshotStates(outer: HandlerFrame?): List<StateEntry> =
        states.filter { entry -> !isOuterState(entry.owner, outer) }

    fun restoreStates(snapshot: List<StateEntry>) {
        snapshot.forEach { entry ->
            val index = states.indexOfLast { it.key == entry.key }
            if (index >= 0) states[index] = StateEntry(entry.key, entry.value, entry.owner)
            else states.add(entry)
        }
    }

    private fun isOuterState(owner: HandlerFrame?, outer: HandlerFrame?): Boolean {
        if (owner == null) return true
        var current = outer
        while (current != null) {
            if (current === owner) return true
            current = current.outer
        }
        return false
    }

    private val states = ArrayList<StateEntry>()

    @JvmStatic
    fun statePush(key: String, initial: Any?) {
        states.add(StateEntry(key, initial, handlers))
    }

    @JvmStatic
    fun statePop(key: String) {
        for (index in states.indices.reversed()) {
            if (states[index].key == key) {
                states.removeAt(index)
                return
            }
        }
    }

    @JvmStatic
    fun stateGet(key: String): Any? = stateGet(key, null, 0, 0)

    @JvmStatic
    fun stateGet(key: String, module: String?, start: Int, end: Int): Any? {
        for (index in states.indices.reversed()) {
            if (states[index].key == key) return states[index].value
        }
        throw NatsuRuntimeException("State '$key' is out of scope", module, start, end)
    }

    @JvmStatic
    fun stateSet(key: String, value: Any?) {
        stateSet(key, value, null, 0, 0)
    }

    @JvmStatic
    fun stateSet(key: String, value: Any?, module: String?, start: Int, end: Int) {
        for (index in states.indices.reversed()) {
            if (states[index].key == key) {
                // Replace instead of mutate so older snapshots keep their observed value.
                states[index] = StateEntry(key, value, states[index].owner)
                return
            }
        }
        throw NatsuRuntimeException("State '$key' is out of scope", module, start, end)
    }
}
