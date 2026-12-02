package dev.nightshell.terminal.files

import android.webkit.MimeTypeMap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class FileKind {
    DIRECTORY, IMAGE, TEXT, BINARY, ARCHIVE, AUDIO, VIDEO, PDF, APK, FONT, UNKNOWN
}

object FileTypes {

    val imageExtensions = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "svg", "ico", "tif", "tiff"
    )
    val textExtensions = setOf(
        "txt", "md", "markdown", "rst", "log", "csv", "tsv", "ini", "cfg", "conf", "properties",
        "json", "jsonc", "json5", "yaml", "yml", "toml", "xml", "plist", "html", "htm", "xhtml",
        "css", "scss", "sass", "less", "js", "mjs", "cjs", "jsx", "ts", "tsx", "vue", "svelte",
        "py", "pyi", "rb", "php", "pl", "pm", "lua", "sh", "bash", "zsh", "fish", "ksh", "bat",
        "cmd", "ps1", "c", "h", "cc", "cpp", "cxx", "hpp", "hh", "hxx", "m", "mm", "java", "kt",
        "kts", "scala", "sc", "groovy", "gradle", "rs", "go", "swift", "dart", "cs", "fs", "fsx",
        "vb", "hs", "lhs", "ex", "exs", "erl", "hrl", "clj", "cljs", "cljc", "edn", "jl", "r",
        "rmd", "nim", "nims", "cr", "ml", "mli", "d", "di", "f", "f90", "f95", "pas", "asm", "s",
        "v", "vhdl", "vhd", "sql", "graphql", "gql", "proto", "dockerfile", "makefile", "cmake",
        "mk", "diff", "patch", "tex", "bib", "org", "adoc", "asciidoc", "env", "gitignore",
        "editorconfig", "lock", "gitconfig", "service", "desktop", "reg", "manifest", "ipynb"
    )
    val archiveExtensions = setOf(
        "zip", "jar", "apk", "aab", "tar", "gz", "tgz", "bz2", "xz", "zst", "7z", "rar", "iso",
        "deb", "rpm", "aar", "war", "lz4", "cab"
    )
    val audioExtensions = setOf("mp3", "wav", "flac", "ogg", "oga", "opus", "m4a", "aac", "wma", "mid", "midi")
    val videoExtensions = setOf("mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "flv", "wmv", "ts", "m3u8")
    val fontExtensions = setOf("ttf", "otf", "woff", "woff2", "eot")
    val binaryExtensions = setOf(
        "so", "dex", "elf", "bin", "o", "a", "class", "wasm", "pyc", "pyo", "obj", "lib", "dll",
        "exe", "dat", "db", "sqlite", "sqlite3", "img", "raw", "keystore", "jks", "p12", "der"
    )

    private val mimeOverrides = mapOf(
        "md" to "text/markdown",
        "markdown" to "text/markdown",
        "kt" to "text/x-kotlin",
        "kts" to "text/x-kotlin",
        "py" to "text/x-python",
        "rs" to "text/x-rust",
        "go" to "text/x-go",
        "lua" to "text/x-lua",
        "ts" to "text/typescript",
        "tsx" to "text/typescript",
        "jsx" to "text/jsx",
        "sh" to "text/x-sh",
        "yaml" to "text/yaml",
        "yml" to "text/yaml",
        "toml" to "text/x-toml",
        "ini" to "text/plain",
        "conf" to "text/plain",
        "log" to "text/plain",
        "apk" to "application/vnd.android.package-archive",
        "aab" to "application/octet-stream",
        "so" to "application/x-sharedlib",
        "dex" to "application/x-dex",
        "zip" to "application/zip",
        "7z" to "application/x-7z-compressed",
        "rar" to "application/vnd.rar",
        "svg" to "image/svg+xml",
        "heic" to "image/heic",
        "avif" to "image/avif"
    )

    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.length - 1) "" else name.substring(dot + 1).lowercase()
    }

    fun kind(file: File): FileKind {
        if (file.isDirectory) return FileKind.DIRECTORY
        val extension = extensionOf(file.name)
        when {
            extension in imageExtensions -> return FileKind.IMAGE
            extension == "apk" || extension == "aab" -> return FileKind.APK
            extension in archiveExtensions -> return FileKind.ARCHIVE
            extension in audioExtensions -> return FileKind.AUDIO
            extension in videoExtensions -> return FileKind.VIDEO
            extension == "pdf" -> return FileKind.PDF
            extension in fontExtensions -> return FileKind.FONT
            extension in binaryExtensions -> return FileKind.BINARY
            extension in textExtensions -> return FileKind.TEXT
            file.name in setOf("Dockerfile", "Makefile", "CMakeLists.txt", "Gemfile", "Rakefile",
                "Procfile", "Vagrantfile", "LICENSE", "NOTICE", "README", "CHANGELOG") -> return FileKind.TEXT
            extension.isEmpty() -> return sniff(file)
        }
        return sniff(file)
    }

    fun isTextName(name: String): Boolean {
        val extension = extensionOf(name)
        return extension in textExtensions || extension in setOf("", "txt") ||
            name in setOf("Dockerfile", "Makefile", "CMakeLists.txt", "Gemfile", "LICENSE", "README")
    }

    private fun sniff(file: File): FileKind {
        return try {
            val length = file.length()
            if (length == 0L) return FileKind.TEXT
            val buffer = ByteArray(minOf(length, 4096L).toInt())
            file.inputStream().use { it.read(buffer) }
            var control = 0
            for (byte in buffer) {
                val value = byte.toInt() and 0xFF
                if (value == 0) return FileKind.BINARY
                if (value < 9 || (value in 14..31)) control++
            }
            if (control > buffer.size / 4) FileKind.BINARY else FileKind.TEXT
        } catch (_: Exception) {
            FileKind.UNKNOWN
        }
    }

    fun mimeType(name: String): String {
        val extension = extensionOf(name)
        mimeOverrides[extension]?.let { return it }
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "application/octet-stream"
    }
}

object Format {
    fun bytes(value: Long): String {
        if (value < 0) return "-"
        if (value < 1024) return "$value B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var size = value / 1024.0
        var index = 0
        while (size >= 1024 && index < units.lastIndex) {
            size /= 1024
            index++
        }
        return if (size >= 100) {
            String.format(Locale.US, "%.0f %s", size, units[index])
        } else {
            String.format(Locale.US, "%.1f %s", size, units[index])
        }
    }

    private val dateFormats = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault())
    }

    fun date(millis: Long): String {
        if (millis <= 0L) return "-"
        return dateFormats.get()!!.format(Date(millis))
    }

    fun duration(seconds: Long): String {
        if (seconds <= 0) return "0s"
        if (seconds < 60) return "${seconds}s"
        if (seconds < 3600) return "${seconds / 60}m ${seconds % 60}s"
        return "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    }

    fun speed(bytesPerSecond: Long): String = "${bytes(bytesPerSecond)}/s"
}
