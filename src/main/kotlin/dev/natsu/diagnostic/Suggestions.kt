package dev.natsu.diagnostic

object Suggestions {
    fun nearest(target: String, candidates: Iterable<String>, limit: Int = 3): List<String> {
        val threshold = maxOf(1, target.length / 3)
        return candidates.asSequence()
            .filter { it.isNotEmpty() && it != target }
            .distinct()
            .map { candidate -> candidate to distance(target, candidate) }
            .filter { (_, distance) -> distance <= threshold }
            .sortedWith(compareBy<Pair<String, Int>> { it.second }.thenBy { it.first })
            .take(limit)
            .map { it.first }
            .toList()
    }

    fun distance(left: String, right: String): Int {
        val previous = IntArray(right.length + 1) { it }
        val current = IntArray(right.length + 1)
        for (i in 1..left.length) {
            current[0] = i
            for (j in 1..right.length) {
                val cost = if (left[i - 1] == right[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost,
                )
            }
            current.copyInto(previous)
        }
        return previous[right.length]
    }
}
