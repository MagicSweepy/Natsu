package dev.natsu.type

class TypeMismatchException(val expected: Type, val actual: Type) : RuntimeException()