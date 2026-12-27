package dev.natsu.source

import dev.natsu.syntax.Span

data class ModuleSourceSegment(val source: SourceFile,
                               val mergedStart: Int,
                               val mergedEnd: Int,
                               val removedStart: Int,
                               val removedLength: Int)

class ModuleSourceMap(val segments: List<ModuleSourceSegment>) {
    data class Origin(val source: SourceFile, val span: Span)

    fun origin(span: Span): Origin? {
        val segment = segmentFor(span.start) ?: segmentFor(span.end - 1) ?: return null
        val start = mapOffset(segment, span.start)
        val end = mapOffset(segment, span.end.coerceAtMost(segment.mergedEnd))
        return Origin(segment.source, Span(start, end.coerceAtLeast(start)))
    }

    fun translate(file: String, span: Span): Pair<String, Span> {
        val origin = origin(span) ?: return file to span
        return origin.source.path to origin.span
    }

    fun mergedOffset(file: String, offset: Int): Int? {
        val segment = segments.firstOrNull { it.source.path == file } ?: return null
        val local = offset.coerceIn(0, segment.source.text.length)
        val mergedLocal = if (local < segment.removedStart) local else local - segment.removedLength
        return (segment.mergedStart + mergedLocal).coerceIn(segment.mergedStart, segment.mergedEnd)
    }

    private fun segmentFor(offset: Int): ModuleSourceSegment? =
        segments.lastOrNull { offset >= it.mergedStart && offset < it.mergedEnd }
            ?: segments.firstOrNull { offset == it.mergedEnd }

    private fun mapOffset(segment: ModuleSourceSegment, offset: Int): Int {
        val local = (offset - segment.mergedStart).coerceIn(0, segment.mergedEnd - segment.mergedStart)
        return if (local < segment.removedStart) local else local + segment.removedLength
    }
}
