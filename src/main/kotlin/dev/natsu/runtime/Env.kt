package dev.natsu.runtime

class Env(private val globals: MutableMap<String, Value>, private val frame: Frame?) {
    fun define(name: String, value: Value): Env = Env(globals, Frame(name, value, frame))

    fun lookup(name: String): Value? {
        var current = frame
        while (current != null) {
            if (current.name == name)
                return current.value
            current = current.parent
        }
        return globals[name]
    }

    fun setGlobal(name: String, value: Value) {
        globals[name] = value
    }
}