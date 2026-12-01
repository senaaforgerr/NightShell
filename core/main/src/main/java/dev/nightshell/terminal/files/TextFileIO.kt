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

    const val MAX_EDITABLE_BYTES = 2 * 1024 * 1024L
    const val LF = "\n"
    const val CRLF = "\r\n"

    fun read(file: File, charsetName: String? = null): TextDocument {
        if (file.length() > MAX_EDITABLE_BYTES) {
            throw IOException(
                "File is too large for the text editor (${Format.bytes(file.length())}). Open it in the hex viewer."
            )
        }
        val bytes = file.readBytes()
        val decoded = decode(bytes, charsetName)
        val normalized = decoded.text.replace("\r\n", "\n").replace('\r', '\n')
        return TextDocument(
            text = normalized,
            charsetName = decoded.charsetName,
            bom = decoded.bom,
            lineEnding = if (decoded.text.contains("\r\n")) CRLF else LF,
            lastModified = file.lastModified(),
            size = file.length()
        )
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
        temp.writeText("$path\n${System.currentTimeMillis()}\n$text")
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
