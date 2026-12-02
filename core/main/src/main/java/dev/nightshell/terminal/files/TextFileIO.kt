package dev.nightshell.terminal.files

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class TextDocument(
    val text: String,
    val charsetName: String,
    val bom: Boolean,
    val lineEnding: String,
    val lastModified: Long,
    val size: Long
)

object TextFileIO {

    /**
     * The Compose text field lays out the whole document on the UI thread. Above this
     * size the editor switches to a read-only, line-virtualized preview instead of
     * risking an ANR or an out-of-memory kill.
     */
    const val MAX_EDITABLE_BYTES = 512 * 1024L
    const val MAX_EDITABLE_CHARS = 300_000
    const val MAX_EDITABLE_LINES = 5_000
    const val MAX_EDITABLE_LINE_CHARS = 4_000
    const val MAX_PREVIEW_BYTES = 2 * 1024 * 1024L
    const val LF = "\n"
    const val CRLF = "\r\n"

    sealed interface OpenResult {
        data class Editable(val document: TextDocument) : OpenResult
        data class Preview(
            val text: String,
            val charsetName: String,
            val lineEnding: String,
            val totalBytes: Long,
            val previewBytes: Long,
            val truncated: Boolean
        ) : OpenResult
    }

    fun open(file: File): OpenResult {
        val length = file.length()
        if (length <= MAX_EDITABLE_BYTES) {
            val document = readDocument(file, length)
            if (isEditable(document.text)) return OpenResult.Editable(document)
            return OpenResult.Preview(
                text = document.text,
                charsetName = document.charsetName,
                lineEnding = document.lineEnding,
                totalBytes = length,
                previewBytes = length,
                truncated = false
            )
        }
        if (length <= MAX_PREVIEW_BYTES) {
            val document = readDocument(file, length)
            return OpenResult.Preview(
                text = document.text,
                charsetName = document.charsetName,
                lineEnding = document.lineEnding,
                totalBytes = length,
                previewBytes = length,
                truncated = false
            )
        }
        val bytes = readPrefix(file, MAX_PREVIEW_BYTES.toInt())
        val decoded = decodePrefix(bytes)
        val normalized = decoded.text.replace("\r\n", "\n").replace('\r', '\n')
        return OpenResult.Preview(
            text = normalized,
            charsetName = decoded.charsetName,
            lineEnding = if (decoded.text.contains("\r\n")) CRLF else LF,
            totalBytes = length,
            previewBytes = bytes.size.toLong(),
            truncated = true
        )
    }

    fun read(file: File, charsetName: String? = null): TextDocument {
        if (file.length() > MAX_EDITABLE_BYTES) {
            throw IOException(
                "File is too large for the text editor (${Format.bytes(file.length())}). Open it in the hex viewer."
            )
        }
        return readDocument(file, file.length(), charsetName)
    }

    private fun readDocument(
        file: File,
        length: Long,
        charsetName: String? = null
    ): TextDocument {
        val bytes = file.readBytes()
        val decoded = decode(bytes, charsetName)
        val normalized = decoded.text.replace("\r\n", "\n").replace('\r', '\n')
        return TextDocument(
            text = normalized,
            charsetName = decoded.charsetName,
            bom = decoded.bom,
            lineEnding = if (decoded.text.contains("\r\n")) CRLF else LF,
            lastModified = file.lastModified(),
            size = length
        )
    }

    private fun isEditable(text: String): Boolean {
        if (text.length > MAX_EDITABLE_CHARS) return false
        var lines = 1
        var lineStart = 0
        var index = 0
        while (index < text.length) {
            if (text[index] == '\n') {
                if (index - lineStart > MAX_EDITABLE_LINE_CHARS) return false
                lines++
                if (lines > MAX_EDITABLE_LINES) return false
                lineStart = index + 1
            }
            index++
        }
        return text.length - lineStart <= MAX_EDITABLE_LINE_CHARS
    }

    private fun readPrefix(file: File, limit: Int): ByteArray {
        val size = file.length().coerceAtMost(limit.toLong()).toInt()
        if (size <= 0) return ByteArray(0)
        val bytes = ByteArray(size)
        file.inputStream().use { input ->
            var offset = 0
            while (offset < size) {
                val read = input.read(bytes, offset, size - offset)
                if (read <= 0) break
                offset += read
            }
            return if (offset == size) bytes else bytes.copyOf(offset)
        }
    }

    private fun decodePrefix(bytes: ByteArray): Decoded {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return Decoded(decodeUtf8(bytes, 3), "UTF-8", true)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Decoded(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE), "UTF-16LE", false)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Decoded(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE), "UTF-16BE", false)
        }
        return Decoded(decodeUtf8(bytes, 0), "UTF-8", false)
    }

    /**
     * A preview can end in the middle of a multi-byte UTF-8 sequence. Trim up to three
     * trailing bytes before falling back to replacement characters.
     */
    private fun decodeUtf8(bytes: ByteArray, offset: Int): String {
        val length = bytes.size - offset
        for (trim in 0..3) {
            val candidate = length - trim
            if (candidate < 0) break
            try {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                return decoder.decode(ByteBuffer.wrap(bytes, offset, candidate)).toString()
            } catch (_: CharacterCodingException) {
                // Try a shorter prefix before accepting replacement characters.
            }
        }
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        return decoder.decode(ByteBuffer.wrap(bytes, offset, length)).toString()
    }

    fun write(
        file: File,
        text: String,
        charsetName: String,
        bom: Boolean,
        lineEnding: String
    ) {
        val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
        val body = if (lineEnding == CRLF) text.replace("\n", CRLF) else text
        val encoded = body.toByteArray(charset)
        val bytes = if (bom && charset == Charsets.UTF_8) {
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + encoded
        } else {
            encoded
        }
        writeAtomic(file, bytes)
    }

    fun writeAtomic(file: File, bytes: ByteArray) {
        val parent = file.parentFile ?: throw IOException("Invalid path")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Cannot create ${parent.name}")
        val temp = File(parent, "${file.name}.nightshell-save")
        try {
            temp.outputStream().use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    fun detectLineEnding(file: File): String = runCatching {
        val buffer = ByteArray(64 * 1024)
        val read = file.inputStream().use { it.read(buffer) }
        var index = 0
        while (index < read - 1) {
            if (buffer[index] == '\r'.code.toByte() && buffer[index + 1] == '\n'.code.toByte()) {
                return@runCatching CRLF
            }
            index++
        }
        LF
    }.getOrDefault(LF)

    private data class Decoded(val text: String, val charsetName: String, val bom: Boolean)

    private fun decode(bytes: ByteArray, charsetName: String?): Decoded {
        if (charsetName != null && charsetName != "auto") {
            val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
            val bom = charset == Charsets.UTF_8 && bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
            val offset = if (bom) 3 else 0
            return Decoded(String(bytes, offset, bytes.size - offset, charset), charset.name(), bom)
        }
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return Decoded(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), "UTF-8", true)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Decoded(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE), "UTF-16LE", false)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Decoded(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE), "UTF-16BE", false)
        }
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            Decoded(decoder.decode(ByteBuffer.wrap(bytes)).toString(), "UTF-8", false)
        } catch (_: CharacterCodingException) {
            Decoded(String(bytes, Charsets.ISO_8859_1), "ISO-8859-1", false)
        }
    }

    val supportedCharsets = listOf("UTF-8", "UTF-16LE", "UTF-16BE", "ISO-8859-1", "windows-1252")
}

class EditorDraftStore(private val root: File) {

    private data class Draft(val path: String, val savedAt: Long, val text: String)

    fun save(path: String, text: String) {
        val file = draftFile(path)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.bufferedWriter().use { writer ->
            writer.write(path)
            writer.write("\n")
            writer.write(System.currentTimeMillis().toString())
            writer.write("\n")
            writer.write(text)
        }
        if (!temp.renameTo(file)) {
            file.writeText(temp.readText())
            temp.delete()
        }
    }

    fun load(path: String): Pair<Long, String>? {
        val file = draftFile(path)
        if (!file.isFile) return null
        val raw = runCatching { file.readText() }.getOrNull() ?: return null
        val first = raw.indexOf('\n')
        if (first < 0) return null
        val second = raw.indexOf('\n', first + 1)
        if (second < 0) return null
        val savedPath = raw.substring(0, first)
        if (savedPath != path) return null
        val savedAt = raw.substring(first + 1, second).toLongOrNull() ?: return null
        return savedAt to raw.substring(second + 1)
    }

    fun clear(path: String) {
        draftFile(path).delete()
    }

    private fun draftFile(path: String): File {
        val name = java.util.UUID.nameUUIDFromBytes(path.toByteArray()).toString()
        return File(root, "$name.draft")
    }
}
