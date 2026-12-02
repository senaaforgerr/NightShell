package dev.nightshell.terminal.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class TextFileIOTest {

    @Test
    fun readPreservesEncodingAndNormalizesLineEndings() {
        val file = File.createTempFile("nightshell-text", ".txt")
        try {
            file.writeBytes(
                byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                    "first\r\nsecond\r\n".toByteArray(Charsets.UTF_8)
            )

            val document = TextFileIO.read(file)

            assertEquals("first\nsecond\n", document.text)
            assertEquals("UTF-8", document.charsetName)
            assertTrue(document.bom)
            assertEquals(TextFileIO.CRLF, document.lineEnding)
        } finally {
            file.delete()
        }
    }

    @Test
    fun writeRestoresBomAndCrlf() {
        val file = File.createTempFile("nightshell-text", ".txt")
        try {
            TextFileIO.write(
                file = file,
                text = "first\nsecond\n",
                charsetName = "UTF-8",
                bom = true,
                lineEnding = TextFileIO.CRLF
            )

            val bytes = file.readBytes()
            assertTrue(bytes.size >= 3)
            assertEquals(0xEF.toByte(), bytes[0])
            assertEquals(0xBB.toByte(), bytes[1])
            assertEquals(0xBF.toByte(), bytes[2])
            assertEquals(
                "first\r\nsecond\r\n",
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun refusesFilesAboveEditableLimit() {
        val file = File.createTempFile("nightshell-text", ".txt")
        try {
            file.writeBytes(ByteArray((TextFileIO.MAX_EDITABLE_BYTES + 1).toInt()) { 'a'.code.toByte() })

            try {
                TextFileIO.read(file)
                throw AssertionError("Expected an IOException")
            } catch (_: IOException) {
                // Expected: the editor must not silently truncate the document.
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun openUsesEditableModeForSmallFiles() {
        val file = File.createTempFile("nightshell-text", ".txt")
        try {
            file.writeText("hello\nworld\n")

            val opened = TextFileIO.open(file)

            assertTrue(opened is TextFileIO.OpenResult.Editable)
            assertEquals("hello\nworld\n", (opened as TextFileIO.OpenResult.Editable).document.text)
        } finally {
            file.delete()
        }
    }

    @Test
    fun openUsesPreviewForFilesAboveEditableLimit() {
        val file = File.createTempFile("nightshell-text", ".txt")
        try {
            file.writeBytes(ByteArray((TextFileIO.MAX_EDITABLE_BYTES + 1).toInt()) { 'a'.code.toByte() })

            val opened = TextFileIO.open(file)

            assertTrue(opened is TextFileIO.OpenResult.Preview)
            opened as TextFileIO.OpenResult.Preview
            assertFalse(opened.truncated)
            assertEquals(file.length(), opened.totalBytes)
            assertEquals(file.length(), opened.previewBytes)
            assertTrue(opened.text.length > TextFileIO.MAX_EDITABLE_CHARS)
        } finally {
            file.delete()
        }
    }

    @Test
    fun openTruncatesPreviewAbovePreviewLimit() {
        val file = File.createTempFile("nightshell-text", ".txt")
        try {
            file.writeBytes(ByteArray((TextFileIO.MAX_PREVIEW_BYTES + 1).toInt()) { 'a'.code.toByte() })

            val opened = TextFileIO.open(file)

            assertTrue(opened is TextFileIO.OpenResult.Preview)
            opened as TextFileIO.OpenResult.Preview
            assertTrue(opened.truncated)
            assertEquals(file.length(), opened.totalBytes)
            assertEquals(TextFileIO.MAX_PREVIEW_BYTES, opened.previewBytes)
            assertTrue(opened.text.length <= TextFileIO.MAX_PREVIEW_BYTES)
        } finally {
            file.delete()
        }
    }

    @Test
    fun openUsesPreviewForVeryLongLines() {
        val file = File.createTempFile("nightshell-text", ".txt")
        try {
            file.writeText("a".repeat(TextFileIO.MAX_EDITABLE_LINE_CHARS + 1))

            val opened = TextFileIO.open(file)

            assertTrue(opened is TextFileIO.OpenResult.Preview)
            assertFalse((opened as TextFileIO.OpenResult.Preview).truncated)
        } finally {
            file.delete()
        }
    }
}
