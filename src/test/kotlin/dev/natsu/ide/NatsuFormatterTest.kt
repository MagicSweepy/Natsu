package dev.natsu.ide

import kotlin.test.Test
import kotlin.test.assertEquals

class NatsuFormatterTest {
    @Test
    fun `formats indentation and token spacing`() {
        val input = """
            namespace app

            def main(limit:Int):Int={
            let count=1
            count+limit
            }
        """.trimIndent()
        val expected = """
            namespace app

            def main(limit: Int): Int = {
              let count = 1
              count + limit
            }
        """.trimIndent()

        assertEquals(expected, NatsuFormatter.format(input))
    }

    @Test
    fun `preserves comment and string lines`() {
        val input = "namespace app\n\n// keep  spaces\ndef main(): String = \"a  b\"\n"
        assertEquals(input, NatsuFormatter.format(input))
    }
}
