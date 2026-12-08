package dev.nightshell.terminal.ui.screens.terminal

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import dev.nightshell.settings.Settings
import java.io.File
import java.io.IOException

enum class ExecMode(val value: Int) {
    CHROOT(0),
    PROOT(1);

    companion object {
        fun fromInt(v: Int): ExecMode? = entries.firstOrNull { it.value == v }
    }
}

object Rootfs {
    const val ROOTFS_DIR = "ubuntu"
    const val ARCHIVE_NAME = "ubuntu-base.tar.gz"
    const val MARKER_NAME = RootfsFiles.MARKER_NAME
    const val UBUNTU_VERSION = RootfsFiles.UBUNTU_VERSION

    var isInstalled = mutableStateOf(false)
    var execMode = mutableStateOf(ExecMode.fromInt(Settings.exec_mode))

    fun setExecMode(mode: ExecMode) {
        execMode.value = mode
        Settings.exec_mode = mode.value
    }

    fun checkInstallation(context: Context) {
        isInstalled.value = isRootfsInstalled(context)
    }

    fun isRootfsInstalled(context: Context): Boolean =
        RootfsFiles.isInstalled(File(context.filesDir.parentFile, "local/$ROOTFS_DIR"))
}

/**
 * Filesystem-only installation check, kept Android-free so the real marker/version rules are
 * covered by JVM tests. [Rootfs.isInstalled] starts false in every process; App checks this before
 * the first composition so an installed rootfs never renders the setup screen first.
 */
internal object RootfsFiles {
    const val MARKER_NAME = ".nightshell-rootfs"
    const val UBUNTU_VERSION = "24.04"

    fun isInstalled(rootfs: File): Boolean = File(rootfs, MARKER_NAME).isFile &&
        File(rootfs, "etc/os-release").isFile &&
        File(rootfs, "bin/bash").exists() &&
        versionId(rootfs) == UBUNTU_VERSION

    /** Reads VERSION_ID so a rootfs from another release is reinstalled instead of reused. */
    private fun versionId(rootfs: File): String? = try {
        File(rootfs, "etc/os-release").readLines()
            .firstOrNull { it.startsWith("VERSION_ID=") }
            ?.substringAfter('=')
            ?.trim()
            ?.trim('"')
    } catch (_: IOException) {
        null
    }
}
