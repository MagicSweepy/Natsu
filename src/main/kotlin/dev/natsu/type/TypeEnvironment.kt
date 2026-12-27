package dev.natsu.type

data class TypeHeader(val name: String, val kind: Kind, val paramKinds: List<Kind> = emptyList()) {
    companion object {
        fun of(name: String, paramKinds: List<Kind>): TypeHeader
            = TypeHeader(name, if (paramKinds.isEmpty()) Star else Arrow(paramKinds.size), paramKinds)

        fun external(name: String): TypeHeader = TypeHeader(name, Unknown)
    }
}

class TypeEnvironment {
    private val headers = linkedMapOf<String, TypeHeader>()

    fun define(header: TypeHeader) {
        headers[header.name] = header
    }

    fun find(name: String): TypeHeader? = headers[name]

    fun names(): List<String> = headers.keys.toList()
}