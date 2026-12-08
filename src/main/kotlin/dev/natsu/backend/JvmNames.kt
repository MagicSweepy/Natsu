package dev.natsu.backend

object JvmNames {
    private const val PREFIX = "natsu/gen/"

    fun split(qualified: String): Pair<String, String>
        = if ('#' in qualified) qualified.substringBeforeLast('#') to qualified.substringAfterLast('#')
          else "" to qualified

    fun module(namespace: String): String
        = if (namespace.isEmpty()) "${PREFIX}Module" else PREFIX + namespace.replace('.', '/') + "/Module"

    fun type(qualified: String): String {
        val (namespace, name) = split(qualified)
        return if (namespace.isEmpty()) PREFIX + name else PREFIX + namespace.replace('.', '/') + "/" + name
    }

    fun moduleBinaryName(namespace: String): String = module(namespace).replace('/', '.')
}
