package dev.nightshell.terminal.ui.screens.downloader

import android.content.Context
import android.os.Build
import android.system.Os
import dev.nightshell.terminal.ui.screens.terminal.Rootfs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream

sealed class InstallPhase {
    object Preparing : InstallPhase()
    object Verifying : InstallPhase()
    data class Downloading(val percent: Int) : InstallPhase()
    data class Extracting(val percent: Int?) : InstallPhase()
}

enum class InstallError {
    NETWORK,
    STORAGE,
    CORRUPT,
    HTTP,
    UNSUPPORTED,
    UNKNOWN,
}

class InstallException(
    val error: InstallError,
    val httpCode: Int? = null,
    val detail: String? = null,
    cause: Throwable? = null,
) : Exception(detail ?: error.name, cause)

object UbuntuInstaller {
    private const val RELEASE_DIR = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.04/release"
    private val RELEASE_FILES = listOf(
        "ubuntu-base-26.04.1-base-%s.tar.gz",
        "ubuntu-base-26.04-base-%s.tar.gz",
    )
    private val ABI_TO_ARCH = mapOf(
        "arm64-v8a" to "arm64",
        "armeabi-v7a" to "armhf",
        "x86_64" to "amd64",
    )

    private const val MIN_FREE_BYTES = 350L * 1024 * 1024
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val BUFFER_SIZE = 64 * 1024

    private val installMutex = Mutex()

    suspend fun install(context: Context, onPhase: (InstallPhase) -> Unit) = installMutex.withLock {
        withContext(Dispatchers.IO) {
            if (Rootfs.isRootfsInstalled(context)) return@withContext

            val rootfs = File(context.filesDir.parentFile, "local/${Rootfs.ROOTFS_DIR}")
            val archive = File(context.filesDir, Rootfs.ARCHIVE_NAME)
            val partial = File(context.filesDir, "${Rootfs.ARCHIVE_NAME}.part")

            rootfs.deleteRecursively()
            archive.delete()
            partial.delete()

            val free = context.filesDir.usableSpace
            if (free in 1L until MIN_FREE_BYTES) {
                throw InstallException(InstallError.STORAGE)
            }

            val arch = resolveArch()
            onPhase(InstallPhase.Preparing)

            val url = downloadWithFallback(arch, partial, archive, onPhase)
            verifyChecksum(url, archive, onPhase)
            extract(archive, rootfs, onPhase)
            configure(rootfs, arch)

            archive.delete()
        }
    }

    private fun resolveArch(): String {
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it in ABI_TO_ARCH }
            ?: throw InstallException(
                InstallError.UNSUPPORTED,
                detail = Build.SUPPORTED_ABIS.joinToString(", "),
            )
        return ABI_TO_ARCH.getValue(abi)
    }

    private fun downloadWithFallback(
        arch: String,
        partial: File,
        archive: File,
        onPhase: (InstallPhase) -> Unit,
    ): String {
        var lastCode: Int? = null
        for (template in RELEASE_FILES) {
            val url = "$RELEASE_DIR/${String.format(Locale.ROOT, template, arch)}"
            try {
                download(url, partial, archive, onPhase)
                return url
            } catch (e: InstallException) {
                val retryable = e.error == InstallError.HTTP &&
                    (e.httpCode == 403 || e.httpCode == 404 || e.httpCode == 410)
                if (!retryable) throw e
                lastCode = e.httpCode
            }
        }
        throw InstallException(InstallError.HTTP, httpCode = lastCode)
    }

    private fun download(
        url: String,
        partial: File,
        archive: File,
        onPhase: (InstallPhase) -> Unit,
    ) {
        var connection: HttpURLConnection? = null
        try {
            connection = open(url)
            val code = connection.responseCode
            if (code !in 200..299) {
                throw InstallException(InstallError.HTTP, httpCode = code)
            }

            val total = connection.contentLengthLong
            var lastPercent = -1
            connection.inputStream.use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            val percent = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onPhase(InstallPhase.Downloading(percent))
                            }
                        }
                    }
                    if (total > 0 && downloaded != total) {
                        throw IOException("Truncated download")
                    }
                }
            }

            if (!partial.renameTo(archive)) {
                partial.copyTo(archive, overwrite = true)
                partial.delete()
            }
        } catch (e: InstallException) {
            partial.delete()
            throw e
        } catch (e: IOException) {
            partial.delete()
            throw mapIoError(e)
        } finally {
            connection?.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NightShell/0.1.0")
            setRequestProperty("Accept-Encoding", "identity")
        }

    private fun mapIoError(e: IOException): InstallException {
        val message = e.message.orEmpty().lowercase(Locale.ROOT)
        val error = when {
            e is UnknownHostException || e is ConnectException || e is SocketTimeoutException ->
                InstallError.NETWORK
            message.contains("enospc") || message.contains("no space left") ->
                InstallError.STORAGE
            else -> InstallError.NETWORK
        }
        return InstallException(error, cause = e)
    }

    private fun verifyChecksum(url: String, archive: File, onPhase: (InstallPhase) -> Unit) {
        val fileName = url.substringAfterLast('/')
        val sumsUrl = url.substringBeforeLast('/') + "/SHA256SUMS"
        val expected = try {
            fetchChecksum(sumsUrl, fileName)
        } catch (_: IOException) {
            null
        }
        if (expected == null) return

        onPhase(InstallPhase.Verifying)
        if (!sha256(archive).equals(expected, ignoreCase = true)) {
            archive.delete()
            throw InstallException(InstallError.CORRUPT)
        }
    }

    private fun fetchChecksum(url: String, fileName: String): String? {
        val connection = open(url)
        try {
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.bufferedReader().use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    val parts = line.trim().split(Regex("\\s+"))
                    if (parts.size >= 2 && parts.last().removePrefix("*") == fileName) {
                        return parts.first()
                    }
                    line = reader.readLine()
                }
            }
        } finally {
            connection.disconnect()
        }
        return null
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(BUFFER_SIZE).use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(Locale.ROOT, byte.toInt() and 0xff) }
    }

    private fun extract(archive: File, rootfs: File, onPhase: (InstallPhase) -> Unit) {
        rootfs.mkdirs()
        val process = try {
            ProcessBuilder(tarBinary(), "-x", "-C", rootfs.absolutePath, "-f", "-")
                .redirectErrorStream(true)
                .start()
        } catch (e: IOException) {
            throw InstallException(InstallError.UNKNOWN, detail = e.message, cause = e)
        }

        val tail = ArrayDeque<String>()
        val drainer = Thread {
            try {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(tail) {
                            tail.addLast(line)
                            if (tail.size > 40) tail.removeFirst()
                        }
                    }
                }
            } catch (_: IOException) {
            }
        }.apply {
            isDaemon = true
            start()
        }

        var writeFailure: IOException? = null
        val output = process.outputStream
        try {
            val counting = CountingInputStream(FileInputStream(archive))
            val totalBytes = archive.length().coerceAtLeast(1)
            GZIPInputStream(counting, BUFFER_SIZE).use { gzip ->
                output.use { sink ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var lastPercent = -1
                    while (true) {
                        val read = gzip.read(buffer)
                        if (read == -1) break
                        sink.write(buffer, 0, read)
                        val percent = ((counting.bytesRead * 100) / totalBytes).toInt().coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onPhase(InstallPhase.Extracting(percent))
                        }
                    }
                }
            }
        } catch (e: IOException) {
            writeFailure = e
        } finally {
            // A corrupt gzip header fails before tar's stdin is used; close it so tar can exit.
            try {
                output.close()
            } catch (_: IOException) {
            }
        }

        val exit = process.waitFor()
        drainer.join(2_000)

        if (exit != 0 || writeFailure != null) {
            val output = synchronized(tail) { tail.joinToString("\n") }
            rootfs.deleteRecursively()
            throw classifyExtractionFailure(output, writeFailure)
        }
    }

    private fun classifyExtractionFailure(output: String, cause: IOException?): InstallException {
        val text = (output + "\n" + (cause?.message ?: "")).lowercase(Locale.ROOT)
        val error = if (text.contains("no space left") || text.contains("enospc")) {
            InstallError.STORAGE
        } else {
            InstallError.CORRUPT
        }
        return InstallException(error, cause = cause)
    }

    private fun configure(rootfs: File, arch: String) {
        // The archive ships an empty dev/; drop it and recreate a clean device dir.
        File(rootfs, "dev").deleteRecursively()
        for (name in listOf("dev", "proc", "sys", "tmp", "root")) {
            File(rootfs, name).mkdirs()
        }
        try {
            // 01777: sticky bit plus full read/write/execute, required for /tmp and /dev/shm.
            Os.chmod(File(rootfs, "tmp").absolutePath, 0x3FF)
        } catch (_: Exception) {
        }

        val resolv = File(rootfs, "etc/resolv.conf")
        resolv.parentFile?.mkdirs()
        resolv.writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")

        val osRelease = File(rootfs, "etc/os-release")
        val bash = File(rootfs, "bin/bash")
        val valid = try {
            osRelease.isFile && bash.exists() && osRelease.readText().contains("Ubuntu")
        } catch (_: IOException) {
            false
        }
        if (!valid) {
            rootfs.deleteRecursively()
            throw InstallException(InstallError.CORRUPT)
        }

        File(rootfs, Rootfs.MARKER_NAME).writeText("ubuntu-base 26.04 $arch\n")
    }

    private fun tarBinary(): String =
        listOf("/system/bin/tar", "/system/xbin/tar")
            .firstOrNull { File(it).canExecute() }
            ?: "tar"
}

private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
    var bytesRead: Long = 0
        private set

    override fun read(): Int {
        val value = super.read()
        if (value != -1) bytesRead++
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val value = super.read(buffer, offset, length)
        if (value > 0) bytesRead += value
        return value
    }
}
