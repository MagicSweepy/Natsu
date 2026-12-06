package dev.natsu.syntax

/**
 * A `Span` represent a standard **Source Location Metadata** (SLM) in pipeline.
 *
 * @property start The inclusive offset of the first char.
 * @property end   The exclusive offset of the char after the region.
 */
data class Span(val start: Int, val end: Int) {
    init {
        require(start <= end) { "span start must not exceed end: $start > $end" }
    }

    companion object {
        val NONE: Span = Span(0, 0)

        fun at(offset: Int): Span = Span(offset, offset)

        fun covering(first: Span, second: Span): Span = Span(first.start, second.end)
    }
}
