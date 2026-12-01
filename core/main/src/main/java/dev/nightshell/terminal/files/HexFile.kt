package dev.nightshell.terminal.files

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.TreeMap
import java.util.zip.ZipFile

data class BinarySummary(
    val format: String,
    val details: List<Pair<String, String>>,
    val sections: List<String> = emptyList(),
    val entries: List<String> = emptyList()
)

class HexDocument(val file: File) {

    private data class Change(val offset: Long, val previous: Byte?, val next: Byte)
    private data class ByteEdit(val changes: List<Change>)

    private val patches = TreeMap<Long, Byte>()
    private val undoStack = ArrayDeque<ByteEdit>()
    private val redoStack = ArrayDeque<ByteEdit>()
    private var raf: RandomAccessFile? = null

    val length: Long get() = file.length()

    private fun access(): RandomAccessFile {
        val current = raf
        if (current != null) return current
        val opened = RandomAccessFile(file, "r")
        raf = opened
        return opened
    }

    fun close() {
        runCatching { raf?.close() }
        raf = null
    }

    fun read(offset: Long, count: Int): ByteArray {
        if (count <= 0 || offset >= length) return ByteArray(0)
        val size = minOf(count.toLong(), length - offset).toInt()
        val buffer = ByteArray(size)
        access().seek(offset)
        access().readFully(buffer)
        patches.subMap(offset, offset + size).forEach { (position, value) ->
            buffer[(position - offset).toInt()] = value
        }
        return buffer
    }

    fun patch(offset: Long, value: Byte) {
        patch(offset, byteArrayOf(value))
    }

    fun patch(offset: Long, values: ByteArray) {
        if (values.isEmpty()) return
        val changes = mutableListOf<Change>()
        values.forEachIndexed { index, value ->
            val position = offset + index
            if (position < 0 || position >= length) return@forEachIndexed
            val previous = patches[position]
            if (previous == value) return@forEachIndexed
            patches[position] = value
            changes.add(Change(position, previous, value))
        }
        if (changes.isEmpty()) return
        undoStack.addLast(ByteEdit(changes))
        while (undoStack.size > MAX_EDITS) undoStack.removeFirst()
        redoStack.clear()
    }

    val isModified: Boolean get() = patches.isNotEmpty()
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun undoLastPatch(): Boolean {
        val edit = undoStack.removeLastOrNull() ?: return false
        edit.changes.asReversed().forEach { change ->
            if (change.previous == null) {
                patches.remove(change.offset)
            } else {
                patches[change.offset] = change.previous
            }
        }
        redoStack.addLast(edit)
        return true
    }

    fun redoLastPatch(): Boolean {
        val edit = redoStack.removeLastOrNull() ?: return false
        edit.changes.forEach { change -> patches[change.offset] = change.next }
        undoStack.addLast(edit)
        return true
    }

    fun revert() {
        clearEdits()
    }

    private fun clearEdits() {
        patches.clear()
        undoStack.clear()
        redoStack.clear()
    }

    /** Writes patches through a temp file, keeps one backup, then swaps atomically. */
    fun save() {
        if (patches.isEmpty()) return
        val parent = file.parentFile ?: throw IOException("Invalid path")
        val temp = File(parent, "${file.name}.nightshell-hex")
        val backup = File(parent, "${file.name}.nightshell-bak")
        val buffer = ByteArray(64 * 1024)
        var copied = 0L
        try {
            RandomAccessFile(file, "r").use { input ->
                temp.outputStream().use { output ->
                    while (copied < length) {
                        input.seek(copied)
                        val read = input.read(buffer)
                        if (read <= 0) break
                        patches.subMap(copied, copied + read).forEach { (position, value) ->
                            buffer[(position - copied).toInt()] = value
                        }
                        output.write(buffer, 0, read)
                        copied += read
                    }
                }
            }
            file.copyTo(backup, overwrite = true)
            close()
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            clearEdits()
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    fun insert(offset: Long, values: ByteArray) {
        if (values.isEmpty()) return
        val parent = file.parentFile ?: throw IOException("Invalid path")
        val temp = File(parent, "${file.name}.nightshell-insert")
        val buffer = ByteArray(64 * 1024)
        try {
            RandomAccessFile(file, "r").use { input ->
                temp.outputStream().use { output ->
                    var position = 0L
                    while (position < minOf(offset, length)) {
                        input.seek(position)
                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), minOf(offset, length) - position).toInt())
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        position += read
                    }
                    output.write(values)
                    position = offset
                    while (position < length) {
                        input.seek(position)
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        position += read
                    }
                }
            }
            file.copyTo(File(parent, "${file.name}.nightshell-bak"), overwrite = true)
            close()
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            clearEdits()
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    fun searchBytes(needle: ByteArray, from: Long = 0): Long {
        if (needle.isEmpty()) return -1
        val buffer = ByteArray(256 * 1024 + needle.size)
        var position = from.coerceAtLeast(0)
        var carry = 0
        while (position < length) {
            access().seek(position)
            val read = access().read(buffer, carry, minOf(256 * 1024L, length - position).toInt())
            if (read <= 0) return -1
            val total = carry + read
            var index = 0
            while (index <= total - needle.size) {
                var matched = true
                for (offset in needle.indices) {
                    if (buffer[index + offset] != needle[offset]) {
                        matched = false
                        break
                    }
                }
                if (matched) return position - carry + index
                index++
            }
            carry = minOf(needle.size - 1, total)
            for (index in 0 until carry) {
                buffer[index] = buffer[total - carry + index]
            }
            position += read
        }
        return -1
    }

    fun searchText(text: String, from: Long = 0): Long = searchBytes(text.toByteArray(), from)

    fun summary(): BinarySummary {
        val head = read(0, 4096)
        if (head.isEmpty()) return BinarySummary("Empty file", emptyList())
        return when {
            head.size >= 4 && head[0] == 0x7F.toByte() && head[1] == 'E'.code.toByte() &&
                head[2] == 'L'.code.toByte() && head[3] == 'F'.code.toByte() -> elfSummary()
            head.size >= 8 && String(head, 0, 4) == "dex\n" -> dexSummary()
            head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() ->
                zipSummary()
            else -> signatureSummary(head)
        }
    }

    private fun signatureSummary(head: ByteArray): BinarySummary {
        val signature = when {
            head.size >= 8 && head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() ->
                "PNG image"
            head.size >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() -> "JPEG image"
            head.size >= 4 && String(head, 0, 3) == "GIF" -> "GIF image"
            head.size >= 4 && String(head, 0, 4) == "%PDF" -> "PDF document"
            head.size >= 2 && head[0] == 0x1F.toByte() && head[1] == 0x8B.toByte() -> "Gzip archive"
            head.size >= 6 && head[0] == 0x37.toByte() && head[1] == 0x7A.toByte() &&
                head[2] == 0xBC.toByte() && head[3] == 0xAF.toByte() -> "7-Zip archive"
            head.size >= 4 && head[0] == 'R'.code.toByte() && head[1] == 'a'.code.toByte() &&
                head[2] == 'r'.code.toByte() && head[3] == '!'.code.toByte() -> "RAR archive"
            head.size >= 16 && String(head, 0, 15) == "SQLite format 3" -> "SQLite database"
            head.size >= 4 && head[0] == 0x00.toByte() && head[1] == 'a'.code.toByte() &&
                head[2] == 's'.code.toByte() && head[3] == 'm'.code.toByte() -> "WebAssembly module"
            head.size >= 4 && head[0] == 0xCA.toByte() && head[1] == 0xFE.toByte() &&
                head[2] == 0xBA.toByte() && head[3] == 0xBE.toByte() -> "Java class"
            head.size >= 4 && head[0] == 'O'.code.toByte() && head[1] == 'T'.code.toByte() &&
                head[2] == 'T'.code.toByte() && head[3] == 'O'.code.toByte() -> "OpenType font"
            head.size >= 4 && head[0] == 0x00.toByte() && head[1] == 0x01.toByte() &&
                head[2] == 0x00.toByte() && head[3] == 0x00.toByte() -> "TrueType font"
            else -> "Unknown binary"
        }
        return BinarySummary(
            signature,
            listOf(
                "Size" to Format.bytes(length),
                "First bytes" to head.take(16).joinToString(" ") { String.format("%02X", it.toInt() and 0xFF) }
            )
        )
    }

    private fun elfSummary(): BinarySummary {
        val head = read(0, 64)
        val is64 = head[4].toInt() == 2
        val littleEndian = head[5].toInt() == 1
        fun u16(offset: Int): Int = if (littleEndian) {
            (head[offset].toInt() and 0xFF) or ((head[offset + 1].toInt() and 0xFF) shl 8)
        } else {
            ((head[offset].toInt() and 0xFF) shl 8) or (head[offset + 1].toInt() and 0xFF)
        }
        fun u32(offset: Int): Long = if (littleEndian) {
            (head[offset].toLong() and 0xFF) or ((head[offset + 1].toLong() and 0xFF) shl 8) or
                ((head[offset + 2].toLong() and 0xFF) shl 16) or ((head[offset + 3].toLong() and 0xFF) shl 24)
        } else {
            (head[offset + 3].toLong() and 0xFF) or ((head[offset + 2].toLong() and 0xFF) shl 8) or
                ((head[offset + 1].toLong() and 0xFF) shl 16) or ((head[offset].toLong() and 0xFF) shl 24)
        }
        val machine = u16(18)
        val type = u16(16)
        val entry = if (is64) u64(head, 24, littleEndian) else u32(24)
        val shoff = if (is64) u64(head, 40, littleEndian) else u32(32)
        val shentsize = u16(if (is64) 58 else 46)
        val shnum = u16(if (is64) 60 else 48)
        val shstrndx = u16(if (is64) 62 else 50)
        val machineName = when (machine) {
            3 -> "x86"
            40 -> "ARM"
            62 -> "x86-64"
            183 -> "AArch64"
            243 -> "RISC-V"
            else -> "machine $machine"
        }
        val typeName = when (type) {
            1 -> "relocatable"
            2 -> "executable"
            3 -> "shared object"
            4 -> "core"
            else -> "type $type"
        }
        val sections = mutableListOf<String>()
        var symbolLines = emptyList<String>()
        runCatching {
            if (shoff > 0 && shnum in 1..4096 && shentsize > 0 && shoff + shnum.toLong() * shentsize <= length) {
                val table = read(shoff, shnum * shentsize)
                val headers = (0 until shnum).map { index ->
                    val base = index * shentsize
                    SectionHeader(
                        nameOffset = readInt(table, base, littleEndian),
                        type = readInt(table, base + 4, littleEndian),
                        offset = if (is64) readLong(table, base + 24, littleEndian) else readInt(table, base + 16, littleEndian).toLong(),
                        size = if (is64) readLong(table, base + 32, littleEndian) else readInt(table, base + 20, littleEndian).toLong(),
                        link = readInt(table, base + (if (is64) 40 else 24), littleEndian),
                        entrySize = if (is64) readLong(table, base + 56, littleEndian) else readInt(table, base + 36, littleEndian).toLong()
                    )
                }
                val stringSection = headers.getOrNull(shstrndx)
                val names = if (stringSection != null && stringSection.size in 1..(4L * 1024 * 1024)) {
                    read(stringSection.offset, stringSection.size.toInt())
                } else {
                    ByteArray(0)
                }
                headers.take(200).forEach { section ->
                    val name = cString(names, section.nameOffset)
                    if (name.isNotEmpty()) {
                        sections.add("$name  ${Format.bytes(section.size)}")
                    }
                }
                val symbolSection = headers.firstOrNull { it.type == 2 || it.type == 11 }
                val symbolStrings = symbolSection?.let { headers.getOrNull(it.link) }
                if (symbolSection != null && symbolStrings != null && symbolSection.entrySize > 0 &&
                    symbolSection.size in 1..(8L * 1024 * 1024)
                ) {
                    val symbolTable = read(symbolSection.offset, symbolSection.size.toInt())
                    val names2 = if (symbolStrings.size in 1..(4L * 1024 * 1024)) {
                        read(symbolStrings.offset, symbolStrings.size.toInt())
                    } else {
                        ByteArray(0)
                    }
                    val count = minOf((symbolSection.size / symbolSection.entrySize).toInt(), 4000)
                    symbolLines = (0 until count).mapNotNull { index ->
                        val base = index * symbolSection.entrySize.toInt()
                        if (base + 8 > symbolTable.size) return@mapNotNull null
                        val nameOffset = readInt(symbolTable, base, littleEndian)
                        val name = cString(names2, nameOffset)
                        if (name.isEmpty()) null else name
                    }.take(80)
                }
            }
        }
        return BinarySummary(
            format = "ELF ${if (is64) "64-bit" else "32-bit"} $typeName · $machineName",
            details = listOf(
                "Architecture" to machineName,
                "Type" to typeName,
                "Entry point" to "0x${entry.toString(16)}",
                "Sections" to shnum.toString(),
                "Size" to Format.bytes(length)
            ),
            sections = sections,
            entries = symbolLines
        )
    }

    private data class SectionHeader(
        val nameOffset: Int,
        val type: Int,
        val offset: Long,
        val size: Long,
        val link: Int,
        val entrySize: Long
    )

    private fun dexSummary(): BinarySummary {
        val head = read(0, 112)
        val version = String(head, 4, 3)
        val fileSize = readInt(head, 32, true).toLong() and 0xFFFFFFFFL
        val stringIdsSize = readInt(head, 56, true)
        val stringIdsOffset = readInt(head, 60, true).toLong() and 0xFFFFFFFFL
        val typeIdsSize = readInt(head, 64, true)
        val typeIdsOffset = readInt(head, 68, true).toLong() and 0xFFFFFFFFL
        val classDefsSize = readInt(head, 96, true)
        val classDefsOffset = readInt(head, 100, true).toLong() and 0xFFFFFFFFL
        val classes = mutableListOf<String>()
        runCatching {
            if (classDefsSize in 1..100_000 && typeIdsSize in 1..100_000) {
                val classDefs = read(classDefsOffset, minOf(classDefsSize, 200) * 32)
                val typeIds = read(typeIdsOffset, minOf(typeIdsSize, 20_000) * 4)
                val stringIds = read(stringIdsOffset, minOf(stringIdsSize, 50_000) * 4)
                for (index in 0 until minOf(classDefsSize, 200)) {
                    val classIndex = readInt(classDefs, index * 32, true)
                    if (classIndex < 0 || classIndex >= typeIdsSize) continue
                    val descriptorIndex = readInt(typeIds, classIndex * 4, true)
                    if (descriptorIndex < 0 || descriptorIndex >= stringIdsSize) continue
                    val dataOffset = readInt(stringIds, descriptorIndex * 4, true).toLong() and 0xFFFFFFFFL
                    val name = readDexString(dataOffset)
                    if (name.isNotEmpty()) classes.add(name)
                }
            }
        }
        return BinarySummary(
            format = "DEX $version",
            details = listOf(
                "Version" to version,
                "File size" to Format.bytes(fileSize),
                "Strings" to stringIdsSize.toString(),
                "Types" to typeIdsSize.toString(),
                "Classes" to classDefsSize.toString()
            ),
            entries = classes
        )
    }

    private fun readDexString(offset: Long): String {
        if (offset <= 0 || offset >= length) return ""
        val prefix = read(offset, 256)
        var index = 0
        var length = 0
        var shift = 0
        while (index < prefix.size) {
            val value = prefix[index].toInt() and 0xFF
            length = length or ((value and 0x7F) shl shift)
            index++
            shift += 7
            if (value and 0x80 == 0) break
        }
        val available = (prefix.size - index).coerceAtLeast(0)
        return String(prefix, index, minOf(length, available))
    }

    private fun zipSummary(): BinarySummary {
        val details = mutableListOf<Pair<String, String>>()
        val entries = mutableListOf<String>()
        runCatching {
            ZipFile(file).use { zip ->
                val list = zip.entries().toList()
                details.add("Entries" to list.size.toString())
                details.add("Size" to Format.bytes(length))
                val dexCount = list.count { it.name.endsWith(".dex") }
                if (dexCount > 0) details.add("DEX files" to dexCount.toString())
                val hasManifest = list.any { it.name == "AndroidManifest.xml" }
                if (hasManifest) details.add("Android" to "AndroidManifest.xml present")
                list.take(300).forEach { entry ->
                    entries.add("${entry.name}  ${if (entry.isDirectory) "" else Format.bytes(entry.size)}")
                }
            }
        }
        val format = when {
            file.name.endsWith(".apk") -> "APK archive"
            file.name.endsWith(".jar") -> "JAR archive"
            else -> "ZIP archive"
        }
        return BinarySummary(format, details, entries = entries)
    }

    private fun cString(bytes: ByteArray, offset: Int): String {
        if (offset < 0 || offset >= bytes.size) return ""
        var end = offset
        while (end < bytes.size && bytes[end] != 0.toByte()) end++
        return String(bytes, offset, end - offset)
    }

    private fun readInt(bytes: ByteArray, offset: Int, littleEndian: Boolean): Int {
        if (offset < 0 || offset + 4 > bytes.size) return 0
        return if (littleEndian) {
            (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or ((bytes[offset + 3].toInt() and 0xFF) shl 24)
        } else {
            ((bytes[offset].toInt() and 0xFF) shl 24) or ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or (bytes[offset + 3].toInt() and 0xFF)
        }
    }

    private fun readLong(bytes: ByteArray, offset: Int, littleEndian: Boolean): Long {
        if (offset < 0 || offset + 8 > bytes.size) return 0
        var value = 0L
        if (littleEndian) {
            for (index in 7 downTo 0) {
                value = (value shl 8) or (bytes[offset + index].toLong() and 0xFF)
            }
        } else {
            for (index in 0 until 8) {
                value = (value shl 8) or (bytes[offset + index].toLong() and 0xFF)
            }
        }
        return value
    }

    private fun u64(bytes: ByteArray, offset: Int, littleEndian: Boolean): Long =
        readLong(bytes, offset, littleEndian)

    companion object {
        private const val MAX_EDITS = 10_000

        fun parseHex(text: String): ByteArray? {
            val cleaned = text.replace(Regex("[^0-9a-fA-F]"), "")
            if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
            return ByteArray(cleaned.length / 2) { index ->
                cleaned.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
        }

        fun parseOffset(text: String): Long? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            return runCatching {
                if (trimmed.startsWith("0x", ignoreCase = true)) {
                    trimmed.substring(2).toLong(16)
                } else {
                    trimmed.toLong()
                }
            }.getOrNull()
        }
    }
}
