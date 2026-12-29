package dev.natsu.backend

import dev.natsu.test.TestPlatform
import kotlin.test.Test
import kotlin.test.assertEquals

class JvmPerformanceTest {
    private data class Case(val name: String, val source: String, val expected: String, val minRatio: Double, val rounds: Int = 3)

    private val cases = listOf(
        Case(
            "recursive-fib",
            """
            namespace bench

            def fib(n: Int): Int = if (n <= 1) n else fib(n - 1) + fib(n - 2)

            def main(): Unit @io = println("${'$'}{fib(24)}")
            """.trimIndent(),
            "46368\n",
            minRatio = 3.0,
        ),
        Case(
            "tailrec-sum",
            """
            namespace bench

            tailrec def sumTo(n: Long, acc: Long): Long =
              if (n <= 0) acc else sumTo(n - 1, acc + n)

            def main(): Unit @io = println("${'$'}{sumTo(200000, 0)}")
            """.trimIndent(),
            "20000100000\n",
            minRatio = 4.0,
        ),
        Case(
            "state-loop",
            """
            namespace bench

            def sumLoop(n: Int): Int = {
              let total by state(initial = 0)
              tailrec def go(k: Int): Int =
                if (k <= 0) total else { total = total + k; go(k - 1) }
              go(n)
            }

            def main(): Unit @io = println("${'$'}{sumLoop(20000)}")
            """.trimIndent(),
            "200010000\n",
            minRatio = 1.2,
            rounds = 1,
        ),
        Case(
            "closures",
            """
            namespace bench

            def apply(f: (Int) -> Int, n: Int): Int = f(n)

            def main(): Unit @io = {
              let inc = (x) => x + 1
              tailrec def loop(n: Int, acc: Int): Int = if (n <= 0) acc else loop(n - 1, apply(inc, acc))
              println("${'$'}{loop(30000, 0)}")
            }
            """.trimIndent(),
            "30000\n",
            minRatio = 1.5,
            rounds = 1,
        ),
    )

    @Test
    fun `compares interpreter and jvm throughput`() {
        val report = StringBuilder()
        val warnings = StringBuilder()
        report.appendLine("interpreter vs jvm (best of rounds, ms)")
        report.appendLine(String.format("%-16s %12s %12s %8s", "case", "interp", "jvm", "ratio"))
        cases.forEach { case ->
            val interpreted = TestPlatform.run(case.source)
            val compiled = TestPlatform.runJvm(case.source)
            assertEquals(interpreted.output, compiled.output, "backend mismatch for ${case.name}")
            assertEquals(case.expected, compiled.output, "unexpected output for ${case.name}")
            val interpMs = bestOf(case.rounds) { TestPlatform.run(case.source) }
            val jvmMs = bestOf(case.rounds) { TestPlatform.runJvm(case.source) }
            val ratio = interpMs / jvmMs.coerceAtLeast(0.001)
            report.appendLine(String.format("%-16s %12.2f %12.2f %8.2f",
                                            case.name,
                                            interpMs,
                                            jvmMs,
                                            ratio))
            // Regression signal only: CI must never fail on a noisy wall-clock measurement.
            if (ratio < case.minRatio) {
                warnings.appendLine(
                    String.format("WARNING: %s ratio %.2fx is below the %.2fx floor (jvm %.2f ms)",
                                  case.name, ratio, case.minRatio, jvmMs),
                )
            }
        }
        println(report)
        if (warnings.isNotEmpty()) {
            println("performance warnings (not fatal):")
            print(warnings)
        }
    }

    private fun bestOf(rounds: Int, action: () -> Unit): Double {
        var best = Double.MAX_VALUE
        repeat(rounds) {
            val start = System.nanoTime()
            action()
            val elapsed = (System.nanoTime() - start) / 1_000_000.0
            if (elapsed < best) best = elapsed
        }
        return best
    }
}
