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
    fun `formats extension declarations`() {
        val input = "namespace app\n\ndef [A] Box[A].unwrap():A=self\n"
        val expected = "namespace app\n\ndef [A] Box[A].unwrap(): A = self\n"
        val formatted = NatsuFormatter.format(input)

        assertEquals(expected, formatted)
        assertEquals(formatted, NatsuFormatter.format(formatted))
    }

    @Test
    fun `formats symbolic names and operator declarations`() {
        val input = "namespace app\n\nclass ¥(let value:Int)\n\noperator def +(a:¥,b:¥):¥=a\n\ndef main():Unit={\nlet box=¥(1)\nbox.!().value\n}\n"
        val expected = "namespace app\n\nclass ¥(let value: Int)\n\noperator def +(a: ¥, b: ¥): ¥ = a\n\ndef main(): Unit = {\n  let box = ¥(1)\n  box.!().value\n}\n"
        val formatted = NatsuFormatter.format(input)

        assertEquals(expected, formatted)
        assertEquals(formatted, NatsuFormatter.format(formatted))
    }

    @Test
    fun `preserves comment and string lines`() {
        val input = "namespace app\n\n// keep  spaces\ndef main(): String = \"a  b\"\n"
        assertEquals(input, NatsuFormatter.format(input))
    }

    @Test
    fun `indents lines without changing their content`() {
        val input = "namespace app\n\ndef main(): Unit = {\n// comment\nlet value=1\nvalue\n}\n"
        val expected = "namespace app\n\ndef main(): Unit = {\n  // comment\n  let value=1\n  value\n}\n"

        val once = NatsuFormatter.indent(input)

        assertEquals(expected, once)
        assertEquals(once, NatsuFormatter.indent(once))
    }
}
