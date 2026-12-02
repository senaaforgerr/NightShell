package dev.nightshell.terminal.ui.screens.editor

import androidx.compose.ui.text.TextRange
import dev.nightshell.terminal.files.StorageRoot
import dev.nightshell.terminal.files.TextFileIO
import dev.nightshell.terminal.files.VPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EditorTabTest {

    @Test
    fun wordWrapStartsDisabled() {
        val tab = newTab("fun main() {}")
        assertFalse(tab.wordWrap)
    }

    @Test
    fun undoAndRedoRestoreTextAndSelection() {
        val tab = newTab("abc")
        tab.selection = TextRange(3)
        tab.recordUndo()
        tab.text = "abcd"
        tab.selection = TextRange(4)

        assertTrue(tab.undo())
        assertEquals("abc", tab.text)
        assertEquals(TextRange(3), tab.selection)

        assertTrue(tab.redo())
        assertEquals("abcd", tab.text)
        assertEquals(TextRange(4), tab.selection)
    }

    @Test
    fun undoHistoryIsBoundedByCharactersForLargeDocuments() {
        val tab = newTab("x".repeat(2 * 1024 * 1024))
        repeat(10) {
            tab.recordUndo()
            tab.text += "y"
        }

        assertTrue(tab.undoStack.size <= 4)
        assertTrue(tab.undoStack.sumOf { it.first.length } <= 8 * 1024 * 1024)
    }

    private fun newTab(text: String): EditorTab = EditorTab(
        file = File("NightShellTest.kt"),
        path = VPath(StorageRoot.APP),
        initialText = text,
        charset = "UTF-8",
        bom = false,
        lineEnding = TextFileIO.LF,
        lastModified = 0L,
        readOnly = false
    )
}
