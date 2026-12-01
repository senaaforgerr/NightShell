package dev.nightshell.terminal.ui.routes

sealed class MainActivityRoutes(val route: String) {
    data object Settings : MainActivityRoutes("settings")
    data object Customization : MainActivityRoutes("customization")
    data object MainScreen : MainActivityRoutes("main")
    data object FileManager : MainActivityRoutes("files")
    data object ImageViewer : MainActivityRoutes("image")
    data object Editor : MainActivityRoutes("editor")
    data object HexViewer : MainActivityRoutes("hex")
}
