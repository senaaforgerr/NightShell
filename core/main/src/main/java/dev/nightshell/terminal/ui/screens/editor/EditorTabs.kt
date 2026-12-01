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
    val readOnly: Boolean
) {
    var text by mutableStateOf(initialText)
    var selection by mutableStateOf(TextRange.Zero)
    var dirty by mutableStateOf(false)
    var charset by mutableStateOf(charset)
    var lineEnding by mutableStateOf(lineEnding)
    var wordWrap by mutableStateOf(true)
    var fontSize by mutableStateOf(14f)
    var externalChange by mutableStateOf(false)
    var lastKnownModified by mutableStateOf(lastModified)

    val name: String get() = file.name
    val undoStack = ArrayDeque<Pair<String, TextRange>>()
    val redoStack = ArrayDeque<Pair<String, TextRange>>()

    fun recordUndo() {
        undoStack.addLast(text to selection)
        if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo(): Boolean {
        val previous = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(text to selection)
        text = previous.first
        selection = previous.second
        dirty = true
        return true
    }

    fun redo(): Boolean {
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(text to selection)
        text = next.first
        selection = next.second
        dirty = true
        return true
    }

    private companion object {
        const val MAX_UNDO = 200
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
