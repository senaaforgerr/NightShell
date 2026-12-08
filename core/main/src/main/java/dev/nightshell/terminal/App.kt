package dev.nightshell.terminal

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.StrictMode
import android.os.SystemClock
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import com.github.anrwatchdog.ANRWatchDog
import dev.nightshell.libcommons.application
import dev.nightshell.resources.Res
import dev.nightshell.terminal.ui.screens.terminal.Rootfs
import dev.nightshell.terminal.ui.screens.terminal.TerminalUtils
import dev.nightshell.update.UpdateManager
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

class App : Application(), ImageLoaderFactory {

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(SvgDecoder.Factory())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                add(ImageDecoderDecoder.Factory())
            } else {
                add(GifDecoder.Factory())
            }
        }
        .crossfade(true)
        .build()

    companion object {
        fun getTempDir(context: Context): File {
            val tmp = File(context.cacheDir, "tmp")
            if (!tmp.exists()) {
                tmp.mkdir()
            }
            return tmp
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    override fun onCreate() {
        StartupTrace.markNow("app_create_start")
        super.onCreate()
        application = this
        Res.application = this
        TerminalUtils.init(this)

        // Resolve the rootfs before the first composition. Rootfs.isInstalled is process-local and
        // starts false, so without this the setup screen (and its disk check) ran on every cold
        // start before the terminal screen could appear.
        val rootfsStarted = SystemClock.uptimeMillis()
        Rootfs.checkInstallation(this)
        StartupTrace.markDuration("rootfs_check", rootfsStarted)

        GlobalScope.launch(Dispatchers.IO) {
            getTempDir(this@App).apply {
                if (exists() && listFiles().isNullOrEmpty().not()) {
                    deleteRecursively()
                }
            }
            UpdateManager(this@App).onUpdate()
        }

        // Font parsing touches a 2.47 MB asset. It is not needed for the first frame: the terminal
        // starts on the monospace fallback and is restyled on the main thread when parsing finishes.
        GlobalScope.launch(Dispatchers.IO) {
            val fontStarted = SystemClock.uptimeMillis()
            val typeface = TerminalUtils.loadTypeface(this@App)
            withContext(Dispatchers.Main) { TerminalUtils.applyTypeface(typeface) }
            StartupTrace.markDuration("font_load", fontStarted)
        }

        // A watchdog that throws on a five second UI stall turns a slow frame into a
        // hard crash. Keep it for development builds only; release builds rely on the
        // platform ANR reporting instead of killing the process themselves.
        if (BuildConfig.DEBUG) {
            ANRWatchDog().start()
        }

        if (BuildConfig.DEBUG) {
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder().apply {
                    detectAll()
                    penaltyLog()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        penaltyListener(Executors.newSingleThreadExecutor()) { violation ->
                            violation.printStackTrace()
                        }
                    }
                }.build()
            )
        }
        StartupTrace.markNow("app_create_end")
    }
}
