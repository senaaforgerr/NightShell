package dev.nightshell.terminal.files

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Deletes go to a trash folder on the same volume as the file, so the move stays an
 * atomic rename instead of a full copy across filesystems.
 */
class TrashStore(private val context: Context) {

    data class Entry(
        val id: String,
        val originalPath: String,
        val trashPath: String,
        val name: String,
        val size: Long,
        val isDirectory: Boolean,
        val deletedAt: Long
    )

    private val indexFile = File(context.filesDir, "trash/index.json")
    private val lock = Any()

    fun targetFor(source: File): File {
        val root = trashRootFor(source)
        val stamp = System.currentTimeMillis()
        val safeName = source.name.ifEmpty { "file" }
        val candidate = File(root, "$stamp-$safeName")
        if (!candidate.exists()) return candidate
        return File(root, "$stamp-${UUID.randomUUID().toString().take(8)}-$safeName")
    }

    fun add(entry: Entry) = synchronized(lock) {
        val entries = readIndex().toMutableList()
        entries.add(0, entry)
        writeIndex(entries)
    }

    fun remove(id: String) = synchronized(lock) {
        writeIndex(readIndex().filterNot { it.id == id })
    }

    fun entries(): List<Entry> = synchronized(lock) { readIndex() }

    fun deletePermanently(entry: Entry) {
        File(entry.trashPath).deleteRecursively()
        remove(entry.id)
    }

    fun empty(): Int {
        val entries = entries()
        entries.forEach { File(it.trashPath).deleteRecursively() }
        synchronized(lock) { writeIndex(emptyList()) }
        trashRoots().forEach { root -> root.listFiles()?.forEach { it.deleteRecursively() } }
        return entries.size
    }

    fun totalSize(): Long = entries().sumOf { it.size }

    private fun trashRootFor(source: File): File {
        val path = source.absolutePath
        val shared = Environment.getExternalStorageDirectory().absolutePath
        val local = File(context.filesDir.parentFile, "local").absolutePath
        val root = when {
            path.startsWith(shared) -> File(shared, "$SHARED_TRASH_NAME/trash")
            path.startsWith(local) -> File(local, ".nightshell-trash")
            else -> File(context.filesDir, ".nightshell-trash")
        }
        root.mkdirs()
        return root
    }

    private fun trashRoots(): List<File> = listOf(
        File(Environment.getExternalStorageDirectory(), "$SHARED_TRASH_NAME/trash"),
        File(File(context.filesDir.parentFile, "local"), ".nightshell-trash"),
        File(context.filesDir, ".nightshell-trash")
    )

    private fun readIndex(): List<Entry> {
        if (!indexFile.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(indexFile.readText())
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                Entry(
                    id = obj.optString("id"),
                    originalPath = obj.optString("originalPath"),
                    trashPath = obj.optString("trashPath"),
                    name = obj.optString("name"),
                    size = obj.optLong("size"),
                    isDirectory = obj.optBoolean("isDirectory"),
                    deletedAt = obj.optLong("deletedAt")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(entries: List<Entry>) {
        indexFile.parentFile?.mkdirs()
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("originalPath", entry.originalPath)
                    .put("trashPath", entry.trashPath)
                    .put("name", entry.name)
                    .put("size", entry.size)
                    .put("isDirectory", entry.isDirectory)
                    .put("deletedAt", entry.deletedAt)
            )
        }
        val temp = File(indexFile.parentFile, "${indexFile.name}.tmp")
        temp.writeText(array.toString())
        if (!temp.renameTo(indexFile)) {
            indexFile.writeText(array.toString())
            temp.delete()
        }
    }

    companion object {
        const val SHARED_TRASH_NAME = ".nightshell"
    }
}
