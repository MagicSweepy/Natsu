package dev.natsu.command

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StdlibCommandTest {
    @Test
    fun `lists bundled modules`() {
        assertEquals("natsu\nnatsu.collection\nnatsu.core\nnatsu.effects\nnatsu.io\nnatsu.optics\nnatsu.text\n", stdlibListText())
    }

    @Test
    fun `dumps every source file of a bundled module`() {
        val text = stdlibDumpText("natsu.collection")
        assertNotNull(text)
        assertTrue(text.contains("--- stdlib/natsu/collection/Iterator.nat ---"))
        assertTrue(text.contains("--- stdlib/natsu/collection/List.nat ---"))
        assertTrue(text.contains("namespace natsu.collection"))
    }

    @Test
    fun `reports unknown bundled modules`() {
        assertNull(stdlibDumpText("natsu.missing"))
    }
}
