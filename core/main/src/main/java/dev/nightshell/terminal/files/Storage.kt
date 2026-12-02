package dev.nightshell.terminal.files

import android.content.Context
import android.os.Environment
import dev.nightshell.libcommons.ubuntuDir
import dev.nightshell.libcommons.ubuntuHomeDir
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException

/**
 * A browsable volume. Ubuntu paths are translated to the real rootfs directory that
 * proot exposes at "/" and "/home/<user>", so the file manager and the shell see the
 * same bytes without copying anything.
 */
enum class StorageRoot(val key: String) {
    UBUNTU_HOME("home"),
    UBUNTU_ROOT("ubuntu"),
    SHARED("shared"),
    APP("app");

    companion object {
        fun fromKey(key: String?): StorageRoot = entries.firstOrNull { it.key == key } ?: UBUNTU_HOME
    }
}

data class VPath(val root: StorageRoot, val segments: List<String> = emptyList()) {

    fun file(context: Context): File {
        val base = when (root) {
            StorageRoot.UBUNTU_HOME -> context.ubuntuHomeDir()
            StorageRoot.UBUNTU_ROOT -> context.ubuntuDir()
            StorageRoot.SHARED -> Environment.getExternalStorageDirectory()
            StorageRoot.APP -> context.filesDir
        }
        return segments.fold(base) { current, name -> File(current, name) }
    }

    fun child(name: String): VPath {
        require(name.isNotEmpty() && name != "." && name != "..") { "Invalid file name" }
        require(!name.contains('/') && !name.contains('\u0000')) { "Invalid file name" }
        return copy(segments = segments + name)
    }

    fun parent(): VPath? = if (segments.isEmpty()) null else copy(segments = segments.dropLast(1))

    val relativePath: String get() = segments.joinToString("/")

    val displayPath: String
        get() = when (root) {
            StorageRoot.UBUNTU_HOME ->
                if (segments.isEmpty()) "~" else "~/" + segments.joinToString("/")
            StorageRoot.UBUNTU_ROOT -> "/" + segments.joinToString("/")
            StorageRoot.SHARED -> join("/sdcard", segments)
            StorageRoot.APP -> join("App", segments)
        }

    /** Path as seen inside a NightShell session, or null when proot does not mount it. */
    fun terminalPath(context: Context): String? = when (root) {
        StorageRoot.UBUNTU_HOME -> {
            val home = context.ubuntuHomeDir().absolutePath
            val base = context.ubuntuDir().absolutePath
            val prefix = home.removePrefix(base).trimEnd('/')
            (prefix + "/" + segments.joinToString("/")).replace("//", "/")
        }
        StorageRoot.UBUNTU_ROOT -> "/" + segments.joinToString("/")
        StorageRoot.SHARED -> join("/sdcard", segments)
        StorageRoot.APP -> null
    }

    companion object {
        fun of(root: StorageRoot, relative: String?): VPath {
            val segments = relative.orEmpty()
                .split('/')
                .filter { it.isNotEmpty() && it != "." && it != ".." }
            return VPath(root, segments)
        }

        private fun join(prefix: String, segments: List<String>): String =
            segments.fold(prefix) { acc, name -> "$acc/$name" }
    }
}

data class FileItem(
    val path: VPath,
    val file: File,
    val name: String,
    val isDirectory: Boolean,
    val isSymlink: Boolean,
    val size: Long,
    val lastModified: Long,
    val readable: Boolean,
    val writable: Boolean
) {
    val extension: String
        get() {
            val dot = name.lastIndexOf('.')
            return if (dot <= 0) "" else name.substring(dot + 1).lowercase()
        }
}

enum class FileSort {
    NAME_ASC,
    NAME_DESC,
    SIZE_DESC,
    DATE_DESC,
    TYPE_ASC
}

data class RootInfo(
    val root: StorageRoot,
    val freeBytes: Long,
    val available: Boolean
)

class FileAccessException(message: String) : IOException(message)

class FileRepository(private val context: Context) {

    fun list(path: VPath, showHidden: Boolean, sort: FileSort): List<FileItem> {
        val dir = path.file(context)
        if (!dir.exists()) throw FileAccessException("Folder does not exist: ${path.displayPath}")
        if (!dir.isDirectory) throw FileAccessException("Not a folder: ${path.displayPath}")
        val children = dir.listFiles() ?: throw FileAccessException(
            if (path.root == StorageRoot.SHARED) {
                "Android denied access to ${path.displayPath}. Grant all file access first."
            } else {
                "Cannot read ${path.displayPath}"
            }
        )
        return children.asSequence()
            .filter { showHidden || !it.name.startsWith(".") }
            .filter { it.name != FileOperationEngine.PART_SUFFIX }
            .map { item(path.child(it.name), it) }
            .sortedWith(comparator(sort))
            .toList()
    }

    fun stat(path: VPath): FileItem? {
        val file = path.file(context)
        if (!file.exists() && !isSymlink(file)) return null
        return item(path, file)
    }

    suspend fun search(path: VPath, query: String, showHidden: Boolean, limit: Int = 300): List<FileItem> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        val start = path.file(context)
        val result = ArrayList<FileItem>()
        val queue = ArrayDeque<Pair<File, Int>>()
        val coroutineContext = currentCoroutineContext()
        queue.add(start to 0)
        while (queue.isNotEmpty() && result.size < limit) {
            coroutineContext.ensureActive()
            val (dir, depth) = queue.removeFirst()
            if (depth > 6) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                coroutineContext.ensureActive()
                if (!showHidden && child.name.startsWith(".")) continue
                if (child.name == FileOperationEngine.PART_SUFFIX) continue
                if (child.name == TrashStore.SHARED_TRASH_NAME) continue
                val relative = child.absolutePath.removePrefix(start.absolutePath).trimStart('/')
                val vpath = VPath.of(path.root, path.relativePath + "/" + relative)
                if (child.name.contains(needle, ignoreCase = true)) {
                    result.add(item(vpath, child))
                    if (result.size >= limit) break
                }
                if (child.isDirectory && !isSymlink(child)) {
                    queue.add(child to depth + 1)
                }
            }
        }
        return result
    }

    fun roots(): List<RootInfo> = StorageRoot.entries.map { root ->
        val dir = VPath(root).file(context)
        RootInfo(
            root = root,
            freeBytes = runCatching { dir.usableSpace }.getOrDefault(0L),
            available = dir.exists() && dir.canRead() &&
                (root != StorageRoot.SHARED || StorageAccess.hasSharedAccess(context))
        )
    }

    fun trash(context: Context): TrashStore = TrashStore(context)

    private fun item(path: VPath, file: File): FileItem = FileItem(
        path = path,
        file = file,
        name = file.name,
        isDirectory = file.isDirectory,
        isSymlink = isSymlink(file),
        size = if (file.isDirectory) 0L else file.length(),
        lastModified = file.lastModified(),
        readable = file.canRead(),
        writable = file.canWrite()
    )

    private fun comparator(sort: FileSort): Comparator<FileItem> = Comparator { a, b ->
        if (a.isDirectory != b.isDirectory) return@Comparator if (a.isDirectory) -1 else 1
        val primary = when (sort) {
            FileSort.NAME_ASC -> a.name.compareTo(b.name, ignoreCase = true)
            FileSort.NAME_DESC -> b.name.compareTo(a.name, ignoreCase = true)
            FileSort.SIZE_DESC -> b.size.compareTo(a.size)
            FileSort.DATE_DESC -> b.lastModified.compareTo(a.lastModified)
            FileSort.TYPE_ASC -> {
                val byExtension = a.extension.compareTo(b.extension)
                if (byExtension != 0) byExtension else a.name.compareTo(b.name, ignoreCase = true)
            }
        }
        if (primary != 0) primary else a.name.compareTo(b.name)
    }

    private fun isSymlink(file: File): Boolean = runCatching {
        val mode = android.system.Os.lstat(file.absolutePath).st_mode
        android.system.OsConstants.S_ISLNK(mode)
    }.getOrDefault(false)
}

object StorageAccess {
    fun hasSharedAccess(context: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R &&
            Environment.isExternalStorageManager()
        ) {
            return true
        }
        return context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun isRestrictedSharedPath(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        return normalized.startsWith("/sdcard/Android/data") ||
            normalized.startsWith("/sdcard/Android/obb") ||
            normalized.startsWith("/storage/emulated/0/Android/data") ||
            normalized.startsWith("/storage/emulated/0/Android/obb")
    }
}
