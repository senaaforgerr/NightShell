package dev.nightshell.terminal.ui.screens.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import dev.nightshell.terminal.files.VPath
import java.io.File

class EditorTab(
    var file: File,
    val path: VPath,
    initialText: String,
    charset: String,
    val bom: Boolean,
    lineEnding: String,
    lastModified: Long,
    val readOnly: Boolean,
    previewMode: Boolean = false,
    previewTruncated: Boolean = false,
    previewBytes: Long = 0L,
    totalBytes: Long = 0L
) {
    var text by mutableStateOf(initialText)
    var selection by mutableStateOf(TextRange.Zero)
    var dirty by mutableStateOf(false)
    var charset by mutableStateOf(charset)
    var lineEnding by mutableStateOf(lineEnding)
    var wordWrap by mutableStateOf(false)
    var fontSize by mutableStateOf(14f)
    var externalChange by mutableStateOf(false)
    var lastKnownModified by mutableStateOf(lastModified)
    var preview by mutableStateOf(previewMode)
    var previewTruncated by mutableStateOf(previewTruncated)
    var previewBytes by mutableStateOf(previewBytes)
    var totalBytes by mutableStateOf(totalBytes)

    val name: String get() = file.name
    val undoStack = ArrayDeque<Pair<String, TextRange>>()
    val redoStack = ArrayDeque<Pair<String, TextRange>>()

    fun recordUndo() {
        undoStack.addLast(text to selection)
        trim(undoStack)
        redoStack.clear()
    }

    fun undo(): Boolean {
        val previous = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(text to selection)
        trim(redoStack)
        text = previous.first
        selection = previous.second
        dirty = true
        return true
    }

    fun redo(): Boolean {
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(text to selection)
        trim(undoStack)
        text = next.first
        selection = next.second
        dirty = true
        return true
    }

    /**
     * A full-text snapshot per keystroke is only affordable for small documents. Bound the
     * history by characters as well as entries so a 2 MiB file cannot retain hundreds of
     * copies of itself.
     */
    private fun trim(stack: ArrayDeque<Pair<String, TextRange>>) {
        var chars = stack.sumOf { it.first.length }
        while (stack.size > MAX_UNDO || (chars > MAX_UNDO_CHARS && stack.size > 1)) {
            chars -= stack.removeFirst().first.length
        }
    }

    private companion object {
        const val MAX_UNDO = 200
        const val MAX_UNDO_CHARS = 8 * 1024 * 1024
    }
}

object EditorTabs {
    val tabs = mutableStateListOf<EditorTab>()
    var activeIndex by mutableStateOf(-1)
        private set
    private var pendingPath by mutableStateOf<VPath?>(null)

    val active: EditorTab? get() = tabs.getOrNull(activeIndex)

    fun request(path: VPath) {
        pendingPath = path
    }

    fun takePending(): VPath? {
        val value = pendingPath
        pendingPath = null
        return value
    }

    fun find(file: File): Int =
        tabs.indexOfFirst { it.file.absolutePath == file.absolutePath }

    fun add(tab: EditorTab) {
        val existing = find(tab.file)
        if (existing >= 0) {
            tabs[existing] = tab
            activeIndex = existing
        } else {
            tabs.add(tab)
            activeIndex = tabs.lastIndex
        }
    }

    fun activate(index: Int) {
        if (index in tabs.indices) activeIndex = index
    }

    fun close(index: Int) {
        if (index !in tabs.indices) return
        tabs.removeAt(index)
        activeIndex = when {
            tabs.isEmpty() -> -1
            activeIndex > index -> activeIndex - 1
            activeIndex == index -> index.coerceAtMost(tabs.lastIndex)
            else -> activeIndex
        }
    }

    fun closeActive() = close(activeIndex)
}
