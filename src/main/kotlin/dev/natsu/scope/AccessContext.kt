package dev.natsu.scope

data class AccessContext(val namespace: String,
                         val moduleId: String,
                         val file: String,
                         val owner: String? = null,
                         val supertypes: Set<String> = emptySet())
