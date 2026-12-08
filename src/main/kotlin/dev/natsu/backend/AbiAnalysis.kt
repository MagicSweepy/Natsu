package dev.natsu.backend

import dev.natsu.backend.ir.Abi
import dev.natsu.type.ClosedRow
import dev.natsu.type.Row
import dev.natsu.type.TypeOps

object AbiAnalysis {
    private val directLabels = setOf("io", "exn")

    fun of(row: Row): Abi {
        val pruned = TypeOps.pruneRow(row)
        return if (pruned is ClosedRow && pruned.labels.all { it.name in directLabels }) Abi.DIRECT else Abi.CPS
    }
}
