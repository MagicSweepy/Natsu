package dev.natsu.type

class RowMismatchException(val expected: Row, val actual: Row) : RuntimeException()