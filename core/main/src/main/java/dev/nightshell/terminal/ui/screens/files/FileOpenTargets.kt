package dev.nightshell.terminal.ui.screens.files

import dev.nightshell.terminal.files.VPath

/**
 * Viewer routes carry no path argument. The file manager stores the target here and
 * navigates to the viewer, which keeps deep links simple and avoids encoding paths into
 * navigation routes. The viewers fall back to an empty state when the process is
 * recreated and the target is gone.
 */
object FileOpenTargets {
    var image: VPath? = null
    var hex: VPath? = null
}
