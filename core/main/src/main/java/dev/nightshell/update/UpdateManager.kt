package dev.nightshell.update

import android.content.Context
import dev.nightshell.libcommons.child
import dev.nightshell.libcommons.localBinDir

class UpdateManager(private val context: Context) {
    fun onUpdate() {
        // Legacy wrapper from the previous distro; it shadowed the real rm and is not used.
        context.localBinDir().child("rm").delete()
    }
}
