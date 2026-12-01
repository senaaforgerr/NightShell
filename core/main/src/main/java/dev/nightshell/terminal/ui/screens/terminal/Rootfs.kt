package dev.nightshell.terminal.ui.screens.terminal

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import dev.nightshell.settings.Settings
import java.io.File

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
    const val MARKER_NAME = ".nightshell-rootfs"

    var isInstalled = mutableStateOf(false)
    var execMode = mutableStateOf(ExecMode.fromInt(Settings.exec_mode))

    fun setExecMode(mode: ExecMode) {
        execMode.value = mode
        Settings.exec_mode = mode.value
    }

    fun checkInstallation(context: Context) {
        isInstalled.value = isRootfsInstalled(context)
    }

    fun isRootfsInstalled(context: Context): Boolean {
        val rootfs = File(context.filesDir.parentFile, "local/$ROOTFS_DIR")
        return File(rootfs, MARKER_NAME).isFile &&
            File(rootfs, "etc/os-release").isFile &&
            File(rootfs, "bin/bash").exists()
    }
}
