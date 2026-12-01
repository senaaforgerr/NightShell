package dev.nightshell.terminal.ui.screens.downloader

import android.content.Context
import android.os.Build
import android.system.Os
import dev.nightshell.terminal.BuildConfig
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
    private const val DOWNLOAD_ATTEMPTS = 2

    private val installMutex = Mutex()

    suspend fun install(context: Context, onPhase: (InstallPhase) -> Unit) = installMutex.withLock {
        withContext(Dispatchers.IO) {
            if (Rootfs.isRootfsInstalled(context)) return@withContext

            InstallLog.reset()
            logEnvironment(context)

            val rootfs = File(context.filesDir.parentFile, "local/${Rootfs.ROOTFS_DIR}")
            val archive = File(context.filesDir, Rootfs.ARCHIVE_NAME)
            val partial = File(context.filesDir, "${Rootfs.ARCHIVE_NAME}.part")

            rootfs.deleteRecursively()
            archive.delete()
            partial.delete()

            val free = context.filesDir.usableSpace
            InstallLog.info("rootfs=$rootfs free=${formatBytes(free)}")
            if (free in 1L until MIN_FREE_BYTES) {
                InstallLog.error("not enough space, need ${formatBytes(MIN_FREE_BYTES)}")
                throw InstallException(InstallError.STORAGE)
            }

            val arch = resolveArch()
            InstallLog.info("arch=$arch")
            onPhase(InstallPhase.Preparing)

            var verified = false
            for (attempt in 1..DOWNLOAD_ATTEMPTS) {
                val url = downloadWithFallback(arch, partial, archive, onPhase)
                verified = verifyChecksum(url, archive, onPhase)
                if (verified) break
                InstallLog.warn("checksum mismatch, attempt $attempt of $DOWNLOAD_ATTEMPTS")
                if (attempt < DOWNLOAD_ATTEMPTS) onPhase(InstallPhase.Preparing)
            }
            if (!verified) {
                throw InstallException(InstallError.CORRUPT, detail = "sha256 mismatch")
            }

            extract(archive, rootfs, onPhase)
            configure(rootfs, arch)

            archive.delete()
            InstallLog.info("install finished")
        }
    }

    private fun logEnvironment(context: Context) {
        InstallLog.info(
            "setup start build=${BuildConfig.GIT_SHORT_COMMIT_HASH} device=${Build.MODEL} " +
                "android=${Build.VERSION.RELEASE}(${Build.VERSION.SDK_INT}) " +
                "abi=${Build.SUPPORTED_ABIS.joinToString(",")} mode=${Rootfs.execMode.value}"
        )
        InstallLog.info("files=${context.filesDir.absolutePath}")
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 ->
            String.format(Locale.ROOT, "%.1f GiB", bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024L * 1024 -> String.format(Locale.ROOT, "%.1f MiB", bytes / (1024.0 * 1024))
        else -> "$bytes B"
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
                InstallLog.warn("download failed url=$url error=${e.error} http=${e.httpCode}")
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
        val started = System.currentTimeMillis()
        try {
            InstallLog.info("download start url=$url")
            connection = open(url)
            val code = connection.responseCode
            if (code !in 200..299) {
                InstallLog.error("download http $code")
                throw InstallException(InstallError.HTTP, httpCode = code)
            }

            val total = connection.contentLengthLong
            InstallLog.info("download http=$code length=$total")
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
                        InstallLog.error("download truncated, got $downloaded of $total")
                        throw IOException("Truncated download")
                    }
                    InstallLog.info(
                        "download done bytes=$downloaded in ${System.currentTimeMillis() - started} ms"
                    )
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
            InstallLog.error("download io error", e)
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

    private fun verifyChecksum(url: String, archive: File, onPhase: (InstallPhase) -> Unit): Boolean {
        val fileName = url.substringAfterLast('/')
        val sumsUrl = url.substringBeforeLast('/') + "/SHA256SUMS"
        val expected = try {
            fetchChecksum(sumsUrl, fileName)
        } catch (e: IOException) {
            InstallLog.warn("SHA256SUMS unavailable: ${e.message}")
            null
        }
        if (expected == null) {
            InstallLog.warn("no SHA256SUMS entry for $fileName, verification skipped")
            return true
        }

        onPhase(InstallPhase.Verifying)
        val actual = sha256(archive)
        val match = actual.equals(expected, ignoreCase = true)
        InstallLog.info("sha256 expected=$expected actual=$actual match=$match")
        if (!match) {
            archive.delete()
            return false
        }
        return true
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
        val tar = tarBinary()
        InstallLog.info("extract start tar=$tar archive=${archive.length()} B")
        val process = try {
            ProcessBuilder(tar, "-x", "-C", rootfs.absolutePath, "-f", "-")
                .redirectErrorStream(true)
                .start()
        } catch (e: IOException) {
            InstallLog.error("cannot start $tar", e)
            throw InstallException(InstallError.UNKNOWN, detail = e.message, cause = e)
        }
        val started = System.currentTimeMillis()

        val tail = ArrayDeque<String>()
        val drainer = Thread {
            try {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(tail) {
                            tail.addLast(line)
                            if (tail.size > 80) tail.removeFirst()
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
        InstallLog.info("extract exit=$exit in ${System.currentTimeMillis() - started} ms")

        val tarOutput = synchronized(tail) { tail.joinToString("\n") }
        if (tarOutput.isNotBlank()) {
            tarOutput.lineSequence().forEach { InstallLog.info("tar: $it") }
        }
        writeFailure?.let { InstallLog.error("writing to tar failed", it) }

        val text = (tarOutput + "\n" + (writeFailure?.message ?: "")).lowercase(Locale.ROOT)
        val outOfSpace = text.contains("no space left") || text.contains("enospc")
        if (!outOfSpace) ensureCoreutils(rootfs)

        if (exit != 0 || writeFailure != null) {
            // Toybox keeps extracting after a single bad entry and still exits non-zero,
            // so a usable tree wins over the exit code, unless the disk filled up.
            if (!outOfSpace && hasRootfs(rootfs)) {
                InstallLog.warn("tar reported errors but the rootfs is usable, continuing")
                return
            }
            rootfs.deleteRecursively()
            throw classifyExtractionFailure(tarOutput, writeFailure)
        }

        if (!hasRootfs(rootfs)) {
            InstallLog.error("rootfs incomplete after extraction: ${coreutilsState(rootfs)}")
            rootfs.deleteRecursively()
            throw InstallException(InstallError.CORRUPT, detail = "incomplete rootfs")
        }
    }

    /**
     * Ubuntu 26.04 ships coreutils as one multicall binary with 114 applets hardlinked
     * into usr/lib/cargo/bin/coreutils. Some devices refuse those hardlinks, which
     * leaves every applet (ls, readlink, uname, mkdir, ...) dangling while the rest of
     * the tree is fine. Rebuild whatever is missing from usr/bin/coreutils.
     */
    private fun ensureCoreutils(rootfs: File): Int {
        val coreutils = File(rootfs, "usr/bin/coreutils")
        if (!coreutils.isFile) return 0
        val farm = File(rootfs, "usr/lib/cargo/bin/coreutils")
        val before = farm.list()?.size ?: 0
        var repaired = 0

        for (dir in listOf("usr/bin", "usr/sbin")) {
            val parent = File(rootfs, dir)
            val names = parent.list() ?: continue
            for (name in names) {
                val entry = File(parent, name)
                if (entry.exists()) continue
                val link = try {
                    Os.readlink(entry.absolutePath)
                } catch (_: Exception) {
                    null
                } ?: continue
                if (!link.contains("/lib/cargo/bin/coreutils/")) continue
                val dest = File(farm, link.substringAfterLast('/'))
                if (dest.exists()) continue
                if (createApplet(coreutils, dest)) repaired++
            }
        }

        val bin = File(rootfs, "usr/bin")
        for (name in farm.list() ?: emptyArray()) {
            val applet = File(bin, name)
            if (applet.exists()) continue
            try {
                Os.symlink("../lib/cargo/bin/coreutils/$name", applet.absolutePath)
                repaired++
            } catch (_: Exception) {
            }
        }

        val after = farm.list()?.size ?: 0
        InstallLog.info("coreutils farm=$before->$after repaired=$repaired")
        return repaired
    }

    private fun createApplet(coreutils: File, dest: File): Boolean {
        dest.parentFile?.mkdirs()
        return try {
            Os.link(coreutils.absolutePath, dest.absolutePath)
            true
        } catch (_: Exception) {
            try {
                // Relative so it resolves both on the host and inside proot.
                Os.symlink("../../../../bin/coreutils", dest.absolutePath)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun coreutilsState(rootfs: File): String {
        val farm = File(rootfs, "usr/lib/cargo/bin/coreutils")
        return "coreutils=${File(rootfs, "usr/bin/coreutils").isFile} " +
            "farm=${farm.list()?.size ?: 0} " +
            "readlink=${File(rootfs, "usr/bin/readlink").exists()} " +
            "uname=${File(rootfs, "usr/bin/uname").exists()}"
    }

    private fun hasRootfs(rootfs: File): Boolean = try {
        File(rootfs, "etc/os-release").isFile &&
            File(rootfs, "bin/bash").exists() &&
            File(rootfs, "usr/bin/coreutils").isFile &&
            File(rootfs, "usr/bin/readlink").exists() &&
            File(rootfs, "usr/bin/uname").exists()
    } catch (_: Exception) {
        false
    }

    /** Repairs a rootfs installed by an older build that skipped the coreutils applets. */
    suspend fun repair(context: Context) = withContext(Dispatchers.IO) {
        val rootfs = File(context.filesDir.parentFile, "local/${Rootfs.ROOTFS_DIR}")
        if (!File(rootfs, Rootfs.MARKER_NAME).isFile) return@withContext
        if (File(rootfs, "usr/bin/readlink").exists() &&
            File(rootfs, "usr/bin/uname").exists()
        ) {
            return@withContext
        }

        InstallLog.reset()
        logEnvironment(context)
        InstallLog.warn("coreutils applets missing, repairing: ${coreutilsState(rootfs)}")
        ensureCoreutils(rootfs)
        InstallLog.info("repair finished: ${coreutilsState(rootfs)}")
    }

    private fun classifyExtractionFailure(output: String, cause: IOException?): InstallException {
        val text = (output + "\n" + (cause?.message ?: "")).lowercase(Locale.ROOT)
        val error = if (text.contains("no space left") || text.contains("enospc")) {
            InstallError.STORAGE
        } else {
            InstallError.CORRUPT
        }
        val detail = output.lineSequence().lastOrNull { it.isNotBlank() }?.take(160)
        InstallLog.error("extract failed: ${detail ?: cause?.message ?: "no output"}")
        return InstallException(error, detail = detail, cause = cause)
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
        val osReleaseOk = osRelease.isFile
        val bashOk = bash.exists()
        val ubuntuOk = osReleaseOk && try {
            osRelease.readText().contains("Ubuntu")
        } catch (_: IOException) {
            false
        }
        InstallLog.info("configure os-release=$osReleaseOk bash=$bashOk ubuntu=$ubuntuOk")
        if (!(osReleaseOk && bashOk && ubuntuOk)) {
            rootfs.deleteRecursively()
            throw InstallException(
                InstallError.CORRUPT,
                detail = "os-release=$osReleaseOk bash=$bashOk ubuntu=$ubuntuOk",
            )
        }

        File(rootfs, Rootfs.MARKER_NAME).writeText("ubuntu-base 26.04 $arch\n")
        InstallLog.info("configure done")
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
