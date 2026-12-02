package dev.nightshell.terminal.ui.screens.files

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.nightshell.terminal.files.Conflict
import dev.nightshell.terminal.files.ConflictPolicy
import dev.nightshell.terminal.files.FileItem
import dev.nightshell.terminal.files.FileOperationEngine
import dev.nightshell.terminal.files.FileRepository
import dev.nightshell.terminal.files.FileSort
import dev.nightshell.terminal.files.OperationRequest
import dev.nightshell.terminal.files.RootInfo
import dev.nightshell.terminal.files.StorageAccess
import dev.nightshell.terminal.files.StorageRoot
import dev.nightshell.terminal.files.TrashStore
import dev.nightshell.terminal.files.VPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class FileManagerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = FileRepository(application)
    val engine = FileOperationEngine(application)

    var path by mutableStateOf(VPath(StorageRoot.UBUNTU_HOME))
        private set
    var items by mutableStateOf<List<FileItem>>(emptyList())
        private set
    var listingTotal by mutableStateOf(0)
        private set
    var listingTruncated by mutableStateOf(false)
        private set
    var roots by mutableStateOf<List<RootInfo>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var query by mutableStateOf("")
        private set
    var searchResults by mutableStateOf<List<FileItem>?>(null)
        private set
    var searching by mutableStateOf(false)
        private set
    var showHidden by mutableStateOf(false)
        private set
    var sort by mutableStateOf(FileSort.NAME_ASC)
        private set
    var selection by mutableStateOf<Set<String>>(emptySet())
        private set
    var clipboard by mutableStateOf<Clipboard?>(null)
        private set
    var conflict by mutableStateOf<Conflict?>(null)
        private set
    var trashEntries by mutableStateOf<List<TrashStore.Entry>>(emptyList())
        private set
    var properties by mutableStateOf<FileItem?>(null)
        private set
    var hasSharedAccess by mutableStateOf(StorageAccess.hasSharedAccess(application))
        private set

    data class Clipboard(val files: List<File>, val move: Boolean)

    private var conflictAnswer: CompletableDeferred<ConflictPolicy>? = null
    private var searchJob: Job? = null
    private var loadJob: Job? = null
    private var propertiesJob: Job? = null
    private var loadGeneration = 0

    val visibleItems: List<FileItem> get() = searchResults ?: items
    val selectedItems: List<FileItem>
        get() = visibleItems.filter { it.file.absolutePath in selection }
    val isSelecting: Boolean get() = selection.isNotEmpty()

    init {
        load()
        viewModelScope.launch {
            engine.outcome.collect { outcome ->
                if (outcome != null) {
                    message = outcome.message
                    engine.clearOutcome()
                    load()
                }
            }
        }
    }

    fun load() {
        loadJob?.cancel()
        val generation = ++loadGeneration
        val targetPath = path
        val targetHidden = showHidden
        val targetSort = sort
        loadJob = viewModelScope.launch {
            loading = true
            error = null
            try {
                val (listing, rootInfos) = withContext(Dispatchers.IO) {
                    repository.scan(targetPath, targetHidden, targetSort) to repository.roots()
                }
                if (generation != loadGeneration) return@launch
                items = listing.items
                listingTotal = listing.totalCount
                listingTruncated = listing.truncated
                roots = rootInfos
                hasSharedAccess = StorageAccess.hasSharedAccess(getApplication())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation != loadGeneration) return@launch
                items = emptyList()
                listingTotal = 0
                listingTruncated = false
                error = failure.message ?: "Cannot open ${targetPath.displayPath}"
            }
            if (generation == loadGeneration) loading = false
        }
    }

    fun open(vpath: VPath) {
        path = vpath
        query = ""
        searchResults = null
        selection = emptySet()
        load()
    }

    fun openRoot(root: StorageRoot) {
        open(VPath(root))
    }

    fun goUp(): Boolean {
        val parent = path.parent() ?: return false
        open(parent)
        return true
    }

    fun refresh() = load()

    fun updateShowHidden(value: Boolean) {
        showHidden = value
        load()
    }

    fun updateSort(value: FileSort) {
        sort = value
        load()
    }

    fun updateQuery(value: String) {
        query = value
        searchJob?.cancel()
        if (value.isBlank()) {
            searchResults = null
            searching = false
            return
        }
        searching = true
        searchJob = viewModelScope.launch {
            delay(220)
            val results = withContext(Dispatchers.IO) {
                try {
                    repository.search(path, value, showHidden)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
            }
            if (query == value) {
                searchResults = results
                searching = false
            }
        }
    }

    fun clearQuery() = updateQuery("")

    fun toggleSelection(item: FileItem) {
        val key = item.file.absolutePath
        selection = if (key in selection) selection - key else selection + key
    }

    fun selectAll() {
        selection = visibleItems.map { it.file.absolutePath }.toSet()
    }

    fun clearSelection() {
        selection = emptySet()
    }

    fun copySelection(move: Boolean) {
        val files = selectedItems.map { it.file }
        if (files.isEmpty()) return
        clipboard = Clipboard(files, move)
        selection = emptySet()
        message = if (move) {
            "${files.size} item(s) ready to move"
        } else {
            "${files.size} item(s) copied"
        }
    }

    fun paste() {
        val pending = clipboard ?: return
        val started = engine.start(
            viewModelScope,
            OperationRequest.Copy(pending.files, path.file(getApplication()), pending.move),
            ::askConflict
        )
        if (!started) {
            message = "Another transfer is still running"
            return
        }
        if (pending.move) clipboard = null
    }

    fun deleteSelection() {
        val files = selectedItems.map { it.file }
        if (files.isEmpty()) return
        if (!engine.start(viewModelScope, OperationRequest.Delete(files), ::askConflict)) {
            message = "Another transfer is still running"
        }
        selection = emptySet()
    }

    fun rename(item: FileItem, newName: String) {
        if (!engine.start(
                viewModelScope,
                OperationRequest.Rename(item.file, newName),
                ::askConflict
            )
        ) {
            message = "Another transfer is still running"
        }
    }

    fun createFile(name: String) {
        if (!engine.start(
                viewModelScope,
                OperationRequest.CreateFile(path.file(getApplication()), name),
                ::askConflict
            )
        ) {
            message = "Another transfer is still running"
        }
    }

    fun createFolder(name: String) {
        if (!engine.start(
                viewModelScope,
                OperationRequest.CreateFolder(path.file(getApplication()), name),
                ::askConflict
            )
        ) {
            message = "Another transfer is still running"
        }
    }

    fun showProperties(item: FileItem) {
        properties = item
        propertiesJob?.cancel()
        propertiesJob = viewModelScope.launch {
            val detailed = withContext(Dispatchers.IO) {
                repository.stat(item.path) ?: item
            }
            properties = detailed
        }
    }

    fun dismissProperties() {
        properties = null
    }

    fun undo() {
        viewModelScope.launch {
            engine.undoLast()
            load()
        }
    }

    fun clearMessage() {
        message = null
    }

    fun clearError() {
        error = null
    }

    fun refreshAccess() {
        hasSharedAccess = StorageAccess.hasSharedAccess(getApplication())
        load()
    }

    fun refreshTrash() {
        viewModelScope.launch {
            trashEntries = withContext(Dispatchers.IO) { engine.trashStore().entries() }
        }
    }

    fun restoreFromTrash(entry: TrashStore.Entry) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { engine.restoreTrash(entry) }
            trashEntries = withContext(Dispatchers.IO) { engine.trashStore().entries() }
            load()
        }
    }

    fun deleteFromTrash(entry: TrashStore.Entry) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { engine.trashStore().deletePermanently(entry) }
            trashEntries = withContext(Dispatchers.IO) { engine.trashStore().entries() }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { engine.trashStore().empty() }
            trashEntries = emptyList()
        }
    }

    fun resolveConflict(policy: ConflictPolicy) {
        val deferred = conflictAnswer
        conflictAnswer = null
        conflict = null
        deferred?.complete(policy)
    }

    fun cancelConflict() {
        resolveConflict(ConflictPolicy.SKIP)
    }

    private suspend fun askConflict(current: Conflict): ConflictPolicy {
        val deferred = CompletableDeferred<ConflictPolicy>()
        conflictAnswer = deferred
        conflict = current
        return try {
            deferred.await()
        } finally {
            if (conflictAnswer === deferred) conflictAnswer = null
            if (conflict === current) conflict = null
        }
    }

    override fun onCleared() {
        engine.cancel()
        super.onCleared()
    }
}
