package dev.natsu.backend

object JvmNames {
    private const val PREFIX = "natsu/gen/"

    fun split(qualified: String): Pair<String, String>
        = if ('#' in qualified) qualified.substringBeforeLast('#') to qualified.substringAfterLast('#')
          else "" to qualified

    fun module(namespace: String): String
        = if (namespace.isEmpty()) "${PREFIX}Module" else PREFIX + namespace.replace('.', '/') + "/Module"

    fun type(qualified: String): String {
        if (qualified.startsWith(PREFIX)) return qualified
        val (namespace, name) = split(qualified)
        return if (namespace.isEmpty()) PREFIX + name else PREFIX + namespace.replace('.', '/') + "/" + name
    }

    fun moduleBinaryName(namespace: String): String = module(namespace).replace('/', '.')

    fun methodName(name: String): String = if (name == "/") "\$div" else name

    fun namespaceOf(owner: String?): String? {
        if (owner == null) return null
        if ('#' in owner) return owner.substringBeforeLast('#')
        if (!owner.startsWith(PREFIX)) return null
        val rest = owner.removePrefix(PREFIX)
        val directory = rest.substringBeforeLast('/', "")
        return directory.replace('/', '.')
    }
}
