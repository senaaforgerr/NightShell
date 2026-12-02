package dev.nightshell.terminal.ui.screens.editor

/**
 * Maps the text of a large read-only preview to display rows without splitting the
 * whole document into thousands of strings. Very long lines are cut into fixed-size
 * segments so a single minified line cannot force a huge text layout.
 */
internal class PreviewTextIndex(
    private val text: String,
    private val maxSegmentChars: Int = DEFAULT_SEGMENT_CHARS
) {
    private val starts: IntArray
    private val ends: IntArray

    val lineCount: Int
    val segmentCount: Int
    val longestSegment: Int

    init {
        require(maxSegmentChars > 0) { "maxSegmentChars must be positive" }
        var startArray = IntArray(64)
        var endArray = IntArray(64)
        var count = 0
        var longest = 0
        var lines = 0
        var lineStart = 0

        while (lineStart <= text.length) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
            lines++
            var segmentStart = lineStart
            do {
                val segmentEnd = minOf(segmentStart + maxSegmentChars, lineEnd)
                if (count == startArray.size) {
                    startArray = startArray.copyOf(count * 2)
                    endArray = endArray.copyOf(count * 2)
                }
                startArray[count] = segmentStart
                endArray[count] = segmentEnd
                longest = maxOf(longest, segmentEnd - segmentStart)
                count++
                segmentStart = segmentEnd
            } while (segmentStart < lineEnd)

            if (lineEnd == text.length) break
            lineStart = lineEnd + 1
        }

        starts = startArray.copyOf(count)
        ends = endArray.copyOf(count)
        lineCount = lines
        segmentCount = count
        longestSegment = longest
    }

    fun segment(index: Int): String = text.substring(starts[index], ends[index])

    private companion object {
        const val DEFAULT_SEGMENT_CHARS = 2_000
    }
}
