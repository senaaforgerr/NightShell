package dev.nightshell.terminal.ui.screens.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RootfsFilesTest {
    private fun rootfs(): File = Files.createTempDirectory("nightshell-rootfs").toFile()

    private fun File.write(path: String, content: String = ""): File =
        File(this, path).apply {
            parentFile?.mkdirs()
            writeText(content)
        }

    private fun complete(root: File, version: String = RootfsFiles.UBUNTU_VERSION) {
        root.write(RootfsFiles.MARKER_NAME)
        root.write("etc/os-release", "VERSION_ID=\"$version\"\n")
        root.write("bin/bash")
    }

    @Test
    fun `complete rootfs with the expected version is installed`() {
        val root = rootfs()
        try {
            complete(root)
            assertTrue(RootfsFiles.isInstalled(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `missing marker is not installed`() {
        val root = rootfs()
        try {
            complete(root)
            File(root, RootfsFiles.MARKER_NAME).delete()
            assertFalse(RootfsFiles.isInstalled(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `missing bash is not installed`() {
        val root = rootfs()
        try {
            complete(root)
            File(root, "bin/bash").delete()
            assertFalse(RootfsFiles.isInstalled(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `version mismatch forces a reinstall`() {
        val root = rootfs()
        try {
            complete(root, version = "22.04")
            assertFalse(RootfsFiles.isInstalled(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `unreadable os-release is not installed`() {
        val root = rootfs()
        try {
            complete(root)
            File(root, "etc/os-release").writeText("NAME=Ubuntu\n")
            assertFalse(RootfsFiles.isInstalled(root))
        } finally {
            root.deleteRecursively()
        }
    }
}
