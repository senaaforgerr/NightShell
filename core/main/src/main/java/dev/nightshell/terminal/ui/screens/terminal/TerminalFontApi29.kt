package dev.nightshell.terminal.ui.screens.terminal

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.File

/**
 * Kept in its own class so Android 8 and 9 never load the API 29 fallback builder.
 */
@RequiresApi(Build.VERSION_CODES.Q)
internal object TerminalFontApi29 {
    fun customWithFallback(context: Context, fontFile: File): Typeface {
        val customFamily = FontFamily.Builder(Font.Builder(fontFile).build()).build()
        val bundledFamily = FontFamily.Builder(
            Font.Builder(context.assets, TerminalUtils.BUNDLED_FONT).build()
        ).build()
        return Typeface.CustomFallbackBuilder(customFamily)
            .addCustomFallback(bundledFamily)
            .build()
    }
}
