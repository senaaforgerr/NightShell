package dev.nightshell.terminal.files

import android.content.Context
import android.os.Environment
import android.system.Os
import android.system.OsConstants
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

data class DirectoryListing(
    val items: List<FileItem>,
    val totalCount: Int,
    val truncated: Boolean
)

class FileRepository(private val context: Context) {

    /**
     * Reads one lstat per entry instead of asking [File] for type, size, date and access
     * separately. A directory with tens of thousands of children otherwise performs
     * hundreds of thousands of syscalls before the first row can be shown.
     */
    suspend fun scan(
        path: VPath,
        showHidden: Boolean,
        sort: FileSort,
        limit: Int = MAX_LIST_ENTRIES,
        keep: ((name: String, isDirectory: Boolean) -> Boolean)? = null
    ): DirectoryListing {
        require(limit > 0) { "limit must be positive" }
        val dir = path.file(context)
        if (!dir.exists()) throw FileAccessException("Folder does not exist: ${path.displayPath}")
        if (!dir.isDirectory) throw FileAccessException("Not a folder: ${path.displayPath}")
        val names = dir.list() ?: throw FileAccessException(
            if (path.root == StorageRoot.SHARED) {
                "Android denied access to ${path.displayPath}. Grant all file access first."
            } else {
                "Cannot read ${path.displayPath}"
            }
        )
        val entries = ArrayList<RawEntry>(names.size.coerceAtMost(4_096))
        val coroutineContext = currentCoroutineContext()
        var processed = 0
        for (name in names) {
            if (processed++ % 256 == 0) coroutineContext.ensureActive()
            if (!showHidden && name.startsWith(".")) continue
            if (name == FileOperationEngine.PART_SUFFIX) continue
            val entry = readEntry(File(dir, name), name)
            if (keep != null && !keep(entry.name, entry.isDirectory)) continue
            entries.add(entry)
        }
        entries.sortWith(rawComparator(sort))
        val total = entries.size
        val visible = if (total > limit) entries.subList(0, limit) else entries
        val items = ArrayList<FileItem>(visible.size)
        for (entry in visible) {
            items.add(
                FileItem(
                    path = path.child(entry.name),
                    file = File(dir, entry.name),
                    name = entry.name,
                    isDirectory = entry.isDirectory,
                    isSymlink = entry.isSymlink,
                    size = entry.size,
                    lastModified = entry.lastModified,
                    readable = entry.readable,
                    writable = entry.writable
                )
            )
        }
        return DirectoryListing(items, total, total > limit)
    }

    suspend fun list(path: VPath, showHidden: Boolean, sort: FileSort): List<FileItem> =
        scan(path, showHidden, sort).items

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
                if (child.name.contains(needle, ignoreCase = true)) {
                    val relative = child.absolutePath.removePrefix(start.absolutePath).trimStart('/')
                    val vpath = VPath.of(path.root, path.relativePath + "/" + relative)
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

    private data class RawEntry(
        val name: String,
        val isDirectory: Boolean,
        val isSymlink: Boolean,
        val size: Long,
        val lastModified: Long,
        val readable: Boolean,
        val writable: Boolean,
        val extension: String
    )

    private fun readEntry(file: File, name: String): RawEntry {
        val linkStat = runCatching { Os.lstat(file.absolutePath) }.getOrNull()
        if (linkStat == null) {
            val isDirectory = file.isDirectory
            return RawEntry(
                name = name,
                isDirectory = isDirectory,
                isSymlink = false,
                size = if (isDirectory) 0L else file.length(),
                lastModified = file.lastModified(),
                readable = file.canRead(),
                writable = file.canWrite(),
                extension = FileTypes.extensionOf(name)
            )
        }
        val symlink = OsConstants.S_ISLNK(linkStat.st_mode)
        val effective = if (symlink) {
            runCatching { Os.stat(file.absolutePath) }.getOrNull() ?: linkStat
        } else {
            linkStat
        }
        val mode = effective.st_mode
        val isDirectory = OsConstants.S_ISDIR(mode)
        return RawEntry(
            name = name,
            isDirectory = isDirectory,
            isSymlink = symlink,
            size = if (isDirectory) 0L else effective.st_size,
            lastModified = effective.st_mtime * 1000L,
            readable = (mode and READ_MASK) != 0,
            writable = (mode and WRITE_MASK) != 0,
            extension = FileTypes.extensionOf(name)
        )
    }

    private fun rawComparator(sort: FileSort): Comparator<RawEntry> = Comparator { a, b ->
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

    private fun isSymlink(file: File): Boolean = runCatching {
        val mode = Os.lstat(file.absolutePath).st_mode
        OsConstants.S_ISLNK(mode)
    }.getOrDefault(false)

    companion object {
        const val MAX_LIST_ENTRIES = 20_000
        private const val READ_MASK = 0b100100100
        private const val WRITE_MASK = 0b010010010
    }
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
