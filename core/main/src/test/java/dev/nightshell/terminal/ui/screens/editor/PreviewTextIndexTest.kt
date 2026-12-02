package dev.nightshell.terminal.ui.screens.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewTextIndexTest {

    @Test
    fun emptyTextStillHasOneLineAndOneSegment() {
        val index = PreviewTextIndex("")

        assertEquals(1, index.lineCount)
        assertEquals(1, index.segmentCount)
        assertEquals("", index.segment(0))
    }

    @Test
    fun trailingNewlineAddsAnEmptyLine() {
        val index = PreviewTextIndex("first\n")

        assertEquals(2, index.lineCount)
        assertEquals("first", index.segment(0))
        assertEquals("", index.segment(1))
    }

    @Test
    fun longLinesAreSplitIntoBoundedSegments() {
        val index = PreviewTextIndex("a".repeat(5_000), maxSegmentChars = 2_000)

        assertEquals(1, index.lineCount)
        assertEquals(3, index.segmentCount)
        assertEquals(2_000, index.segment(0).length)
        assertEquals(2_000, index.segment(1).length)
        assertEquals(1_000, index.segment(2).length)
        assertEquals(2_000, index.longestSegment)
    }

    @Test
    fun segmentsKeepLineBreaksBetweenRows() {
        val index = PreviewTextIndex("one\ntwo\nthree")

        assertEquals(3, index.lineCount)
        assertEquals("one", index.segment(0))
        assertEquals("two", index.segment(1))
        assertEquals("three", index.segment(2))
    }
}
