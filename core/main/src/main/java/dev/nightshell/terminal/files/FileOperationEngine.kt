package dev.nightshell.terminal.files

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

enum class ConflictPolicy { ASK, SKIP, REPLACE, KEEP_BOTH }

data class Conflict(val source: File, val destination: File)

data class TransferProgress(
    val label: String,
    val currentName: String,
    val totalBytes: Long,
    val doneBytes: Long,
    val totalFiles: Int,
    val doneFiles: Int,
    val bytesPerSecond: Long,
    val startedAt: Long,
    val paused: Boolean
) {
    val percent: Int
        get() = if (totalBytes <= 0L) 0 else ((doneBytes * 100) / totalBytes).toInt().coerceIn(0, 100)

    val etaSeconds: Long
        get() {
            if (bytesPerSecond <= 0L || totalBytes <= doneBytes) return 0
            return (totalBytes - doneBytes) / bytesPerSecond
        }
}

data class TransferRecord(
    val label: String,
    val detail: String,
    val success: Boolean,
    val finishedAt: Long
)

data class OperationOutcome(val message: String, val success: Boolean)

sealed interface UndoAction {
    val label: String

    data class MoveBack(override val label: String, val pairs: List<Pair<File, File>>) : UndoAction
    data class DeleteCreated(override val label: String, val paths: List<File>) : UndoAction
    data class RestoreTrash(override val label: String, val ids: List<String>) : UndoAction
}

sealed interface OperationRequest {
    data class Copy(val sources: List<File>, val destination: File, val move: Boolean) : OperationRequest
    data class Delete(val sources: List<File>) : OperationRequest
    data class Rename(val source: File, val newName: String) : OperationRequest
    data class CreateFile(val directory: File, val name: String) : OperationRequest
    data class CreateFolder(val directory: File, val name: String) : OperationRequest
}

private data class OperationResult(
    val undo: UndoAction? = null,
    val errors: List<String> = emptyList(),
    val didWork: Boolean = false
)

class FileOperationEngine(private val context: Context) {

    private val trash = TrashStore(context)
    private val _progress = MutableStateFlow<TransferProgress?>(null)
    val progress: StateFlow<TransferProgress?> = _progress.asStateFlow()
    private val _history = MutableStateFlow<List<TransferRecord>>(emptyList())
    val history: StateFlow<List<TransferRecord>> = _history.asStateFlow()
    private val _undoStack = MutableStateFlow<List<UndoAction>>(emptyList())
    val undoStack: StateFlow<List<UndoAction>> = _undoStack.asStateFlow()
    private val _outcome = MutableStateFlow<OperationOutcome?>(null)
    val outcome: StateFlow<OperationOutcome?> = _outcome.asStateFlow()

    @Volatile private var paused = false
    @Volatile private var cancelled = false
    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    fun start(
        scope: CoroutineScope,
        request: OperationRequest,
        onConflict: suspend (Conflict) -> ConflictPolicy
    ): Boolean {
        if (isRunning) return false
        paused = false
        cancelled = false
        val label = request.label()
        job = scope.launch(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            try {
                val result = execute(request, onConflict)
                if (result.undo != null && (result.didWork || result.errors.isEmpty())) {
                    _undoStack.update { it + result.undo }
                }
                val message = if (result.errors.isEmpty()) {
                    "$label finished"
                } else {
                    "$label finished with ${result.errors.size} error(s)"
                }
                _outcome.value = OperationOutcome(message, result.errors.isEmpty())
                record(label, result, started)
            } catch (cancelledError: CancellationException) {
                _outcome.value = OperationOutcome("$label cancelled", false)
            } catch (error: Exception) {
                _outcome.value = OperationOutcome("$label failed: ${error.message}", false)
                record(label, OperationResult(errors = listOf(error.message.orEmpty())), started)
            } finally {
                paused = false
                _progress.value = null
            }
        }
        return true
    }

    fun pause() {
        if (!isRunning) return
        paused = true
        _progress.update { it?.copy(paused = true) }
    }

    fun resume() {
        if (!isRunning) return
        paused = false
        _progress.update { it?.copy(paused = false) }
    }

    fun cancel() {
        cancelled = true
        job?.cancel()
    }

    fun clearOutcome() {
        _outcome.value = null
    }

    suspend fun undoLast() {
        val action = _undoStack.value.lastOrNull() ?: return
        paused = false
        cancelled = false
        val started = System.currentTimeMillis()
        val context = OpContext("Undo ${action.label}", 0, 0)
        try {
            when (action) {
                is UndoAction.MoveBack -> action.pairs.forEach { (current, original) ->
                    context.checkpoint()
                    if (original.exists()) {
                        context.error("${original.name} already exists")
                    } else {
                        moveInto(current, original, context)
                    }
                }
                is UndoAction.DeleteCreated -> action.paths
                    .sortedByDescending { it.absolutePath.length }
                    .forEach { deleteTree(it) }
                is UndoAction.RestoreTrash -> action.ids.forEach { id ->
                    context.checkpoint()
                    val entry = trash.entries().firstOrNull { it.id == id } ?: return@forEach
                    val original = File(entry.originalPath)
                    if (original.exists()) {
                        context.error("${entry.name} already exists")
                    } else {
                        moveInto(File(entry.trashPath), original, context)
                        trash.remove(id)
                    }
                }
            }
            _undoStack.update { it.dropLast(1) }
            val message = if (context.errors.isEmpty()) {
                "Undone: ${action.label}"
            } else {
                "Undone with ${context.errors.size} error(s)"
            }
            _outcome.value = OperationOutcome(message, context.errors.isEmpty())
            record("Undo ${action.label}", OperationResult(errors = context.errors), started)
        } catch (cancelledError: CancellationException) {
            _outcome.value = OperationOutcome("Undo cancelled", false)
        } catch (error: Exception) {
            _outcome.value = OperationOutcome("Undo failed: ${error.message}", false)
        } finally {
            _progress.value = null
        }
    }

    fun trashStore(): TrashStore = trash

    suspend fun restoreTrash(entry: TrashStore.Entry): Boolean {
        val original = File(entry.originalPath)
        if (original.exists()) {
            _outcome.value = OperationOutcome("${entry.name} already exists", false)
            return false
        }
        val progress = OpContext("Restore ${entry.name}", entry.size, 1)
        return try {
            moveInto(File(entry.trashPath), original, progress)
            trash.remove(entry.id)
            _outcome.value = OperationOutcome("Restored ${entry.name}", true)
            true
        } catch (error: Exception) {
            _outcome.value = OperationOutcome("Restore failed: ${error.message}", false)
            false
        } finally {
            _progress.value = null
        }
    }

    private suspend fun execute(
        request: OperationRequest,
        onConflict: suspend (Conflict) -> ConflictPolicy
    ): OperationResult = when (request) {
        is OperationRequest.Copy -> copyInternal(request, onConflict)
        is OperationRequest.Delete -> deleteInternal(request.sources)
        is OperationRequest.Rename -> renameInternal(request)
        is OperationRequest.CreateFile -> createInternal(request.directory, request.name, false)
        is OperationRequest.CreateFolder -> createInternal(request.directory, request.name, true)
    }

    private suspend fun copyInternal(
        request: OperationRequest.Copy,
        onConflict: suspend (Conflict) -> ConflictPolicy
    ): OperationResult {
        val destinationDir = request.destination
        if (!destinationDir.isDirectory) throw IOException("Destination is not a folder")
        val plan = request.sources.map { it to File(destinationDir, it.name) }
        plan.forEach { (source, _) ->
            val sourcePath = source.canonicalPath
            val destinationPath = destinationDir.canonicalPath
            if (destinationPath == sourcePath || destinationPath.startsWith(sourcePath + File.separator)) {
                throw IOException("Cannot copy ${source.name} into itself")
            }
            if (isSymlink(source) && source.isDirectory) {
                throw IOException("Cannot copy the symlink ${source.name}")
            }
        }

        val (totalBytes, totalFiles) = measure(request.sources)
        if (totalBytes > 0) ensureFreeSpace(destinationDir, totalBytes)

        val context = OpContext(
            label = if (request.move) "Move" else "Copy",
            totalBytes = totalBytes,
            totalFiles = totalFiles
        )
        val created = mutableListOf<File>()
        val movedPairs = mutableListOf<Pair<File, File>>()
        var processedAny = false

        for ((source, initialDestination) in plan) {
            context.checkpoint()
            context.currentName = source.name
            val destination = resolveConflict(source, initialDestination, onConflict) ?: continue
            try {
                if (request.move) {
                    moveInto(source, destination, context)
                    movedPairs.add(destination to source)
                } else {
                    copyInto(source, destination, context)
                    created.add(destination)
                }
                processedAny = true
            } catch (cancelledError: CancellationException) {
                throw cancelledError
            } catch (error: Exception) {
                context.error("${source.name}: ${error.message}")
            }
        }

        val undo = when {
            !processedAny -> null
            request.move -> UndoAction.MoveBack("move", movedPairs)
            else -> UndoAction.DeleteCreated("copy", created)
        }
        return OperationResult(undo, context.errors, processedAny)
    }

    private suspend fun deleteInternal(sources: List<File>): OperationResult {
        val (totalBytes, totalFiles) = measure(sources)
        val context = OpContext("Move to trash", totalBytes, totalFiles)
        val ids = mutableListOf<String>()
        for (source in sources) {
            context.checkpoint()
            context.currentName = source.name
            try {
                val sourceSize = totalSize(source)
                val sourceIsDirectory = source.isDirectory
                val target = trash.targetFor(source)
                moveInto(source, target, context)
                val entry = TrashStore.Entry(
                    id = UUID.randomUUID().toString(),
                    originalPath = source.absolutePath,
                    trashPath = target.absolutePath,
                    name = source.name,
                    size = sourceSize,
                    isDirectory = sourceIsDirectory,
                    deletedAt = System.currentTimeMillis()
                )
                trash.add(entry)
                ids.add(entry.id)
            } catch (cancelledError: CancellationException) {
                throw cancelledError
            } catch (error: Exception) {
                context.error("${source.name}: ${error.message}")
            }
        }
        val undo = if (ids.isEmpty()) null else UndoAction.RestoreTrash("delete", ids)
        return OperationResult(undo, context.errors, ids.isNotEmpty())
    }

    private fun renameInternal(request: OperationRequest.Rename): OperationResult {
        val source = request.source
        val name = request.newName.trim()
        if (name.isEmpty() || name.contains('/') || name.contains('\u0000')) {
            return OperationResult(errors = listOf("Invalid name"))
        }
        if (name == source.name) return OperationResult(didWork = false)
        val destination = File(source.parentFile, name)
        if (destination.exists()) return OperationResult(errors = listOf("$name already exists"))
        if (!source.renameTo(destination)) {
            return OperationResult(errors = listOf("Cannot rename ${source.name}"))
        }
        return OperationResult(UndoAction.MoveBack("rename", listOf(destination to source)), didWork = true)
    }

    private fun createInternal(directory: File, rawName: String, folder: Boolean): OperationResult {
        val name = rawName.trim()
        if (name.isEmpty() || name.contains('/') || name.contains('\u0000')) {
            return OperationResult(errors = listOf("Invalid name"))
        }
        val target = File(directory, name)
        if (target.exists()) return OperationResult(errors = listOf("$name already exists"))
        val created = if (folder) target.mkdirs() else runCatching { target.createNewFile() }.getOrDefault(false)
        if (!created) return OperationResult(errors = listOf("Cannot create $name"))
        return OperationResult(UndoAction.DeleteCreated("create", listOf(target)), didWork = true)
    }

    private suspend fun resolveConflict(
        source: File,
        destination: File,
        onConflict: suspend (Conflict) -> ConflictPolicy
    ): File? {
        if (!destination.exists()) return destination
        val policy = onConflict(Conflict(source, destination))
        return when (policy) {
            ConflictPolicy.SKIP -> null
            ConflictPolicy.REPLACE -> {
                deleteTree(destination)
                if (destination.exists()) throw IOException("Cannot replace ${destination.name}")
                destination
            }
            ConflictPolicy.KEEP_BOTH -> uniqueDestination(destination)
            ConflictPolicy.ASK -> destination
        }
    }

    private fun uniqueDestination(destination: File): File {
        val parent = destination.parentFile ?: return destination
        val name = destination.name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (index < 10_000) {
            val candidate = File(parent, "$base ($index)$extension")
            if (!candidate.exists()) return candidate
            index++
        }
        return File(parent, "$base-${System.currentTimeMillis()}$extension")
    }

    private suspend fun copyInto(source: File, destination: File, context: OpContext) {
        if (isSymlink(source)) {
            context.error("${source.name}: symlink skipped")
            return
        }
        if (source.isDirectory) {
            if (!destination.exists() && !destination.mkdirs()) {
                throw IOException("Cannot create ${destination.name}")
            }
            val children = source.listFiles() ?: throw IOException("Cannot read ${source.name}")
            for (child in children) {
                context.checkpoint()
                copyInto(child, File(destination, child.name), context)
            }
        } else {
            copyFile(source, destination, context)
            context.fileDone()
        }
    }

    private fun copyFile(source: File, destination: File, context: OpContext) {
        val parent = destination.parentFile ?: throw IOException("Invalid destination")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Cannot create ${parent.name}")
        val part = File(parent, destination.name + PART_SUFFIX)
        try {
            FileInputStream(source).use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        context.checkpointBlocking()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        context.advance(read.toLong())
                    }
                    output.fd.sync()
                }
            }
            if (destination.exists()) deleteTree(destination)
            if (!part.renameTo(destination)) {
                part.copyTo(destination, overwrite = true)
                part.delete()
            }
            destination.setLastModified(source.lastModified())
        } catch (error: Throwable) {
            part.delete()
            throw error
        }
    }

    private suspend fun moveInto(source: File, destination: File, context: OpContext) {
        if (source.absolutePath == destination.absolutePath) return
        val parent = destination.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        if (!destination.exists() && source.renameTo(destination)) {
            context.advance(totalSize(source))
            context.fileDone()
            return
        }
        copyInto(source, destination, context)
        deleteTree(source)
    }

    private fun deleteTree(file: File) {
        if (!file.exists() && !isSymlink(file)) return
        if (isSymlink(file) || !file.isDirectory) {
            file.delete()
            return
        }
        file.listFiles()?.forEach { deleteTree(it) }
        file.delete()
    }

    private fun measure(files: List<File>): Pair<Long, Int> {
        var bytes = 0L
        var count = 0
        val stack = ArrayDeque<File>()
        files.forEach { stack.addLast(it) }
        while (stack.isNotEmpty()) {
            val file = stack.removeLast()
            if (isSymlink(file)) continue
            if (file.isDirectory) {
                file.listFiles()?.forEach { stack.addLast(it) }
                count++
            } else {
                bytes += file.length()
                count++
            }
            if (count > MAX_MEASURE_ENTRIES) break
        }
        return bytes to count
    }

    private fun totalSize(file: File): Long = if (file.isDirectory) measure(listOf(file)).first else file.length()

    private fun ensureFreeSpace(directory: File, bytes: Long) {
        val available = runCatching { StatFs(directory.absolutePath).availableBytes }.getOrDefault(0L)
        if (available in 1 until (bytes + FREE_SPACE_MARGIN)) {
            throw IOException(
                "Not enough space: need ${bytes / (1024 * 1024)} MB, " +
                    "only ${available / (1024 * 1024)} MB free"
            )
        }
    }

    private fun record(
        label: String,
        result: OperationResult,
        started: Long
    ) {
        val detail = buildString {
            if (result.errors.isNotEmpty()) append("${result.errors.size} failed")
            if (result.errors.isNotEmpty()) append(" · ")
            append("${(System.currentTimeMillis() - started) / 1000}s")
        }
        _history.update { list ->
            (listOf(TransferRecord(label, detail, result.errors.isEmpty(), System.currentTimeMillis())) + list)
                .take(50)
        }
    }

    private fun OperationRequest.label(): String = when (this) {
        is OperationRequest.Copy -> if (move) "Move" else "Copy"
        is OperationRequest.Delete -> "Delete"
        is OperationRequest.Rename -> "Rename"
        is OperationRequest.CreateFile -> "New file"
        is OperationRequest.CreateFolder -> "New folder"
    }

    private fun isSymlink(file: File): Boolean = runCatching {
        val mode = android.system.Os.lstat(file.absolutePath).st_mode
        android.system.OsConstants.S_ISLNK(mode)
    }.getOrDefault(false)

    private inner class OpContext(
        private val label: String,
        private val totalBytes: Long,
        private val totalFiles: Int
    ) {
        val errors = mutableListOf<String>()
        var currentName: String = ""
        private var doneBytes = 0L
        private var doneFiles = 0
        private val startedAt = System.currentTimeMillis()
        private var lastEmit = 0L
        private var lastBlockingCheck = 0L

        fun checkpoint() {
            if (cancelled) throw CancellationException("Cancelled")
            if (paused) {
                emit(true)
                while (paused && !cancelled) {
                    Thread.sleep(120)
                }
                if (cancelled) throw CancellationException("Cancelled")
                emit(false)
            }
        }

        /** copyFile is not a suspend function, so pause/cancel are polled without delay. */
        fun checkpointBlocking() {
            if (cancelled) throw CancellationException("Cancelled")
            val now = System.currentTimeMillis()
            if (paused) {
                emit(true)
                while (paused && !cancelled) Thread.sleep(120)
                if (cancelled) throw CancellationException("Cancelled")
                emit(false)
            } else if (now - lastBlockingCheck > 250) {
                lastBlockingCheck = now
                emit(false)
            }
        }

        fun advance(bytes: Long) {
            doneBytes += bytes
            emit(false)
        }

        fun fileDone() {
            doneFiles++
        }

        fun error(message: String) {
            errors.add(message)
        }

        private fun emit(forcePaused: Boolean) {
            val now = System.currentTimeMillis()
            if (!forcePaused && now - lastEmit < 100) return
            lastEmit = now
            val elapsed = ((now - startedAt).coerceAtLeast(1)) / 1000.0
            val speed = (doneBytes / elapsed).toLong()
            _progress.value = TransferProgress(
                label = label,
                currentName = currentName,
                totalBytes = totalBytes,
                doneBytes = doneBytes,
                totalFiles = totalFiles,
                doneFiles = doneFiles,
                bytesPerSecond = speed,
                startedAt = startedAt,
                paused = paused
            )
        }
    }

    companion object {
        const val PART_SUFFIX = ".nightshell-part"
        private const val BUFFER_SIZE = 64 * 1024
        private const val FREE_SPACE_MARGIN = 8L * 1024 * 1024
        private const val MAX_MEASURE_ENTRIES = 200_000
    }
}
