package dev.nightshell.terminal.ui.screens.terminal

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import dev.nightshell.resources.strings
import dev.nightshell.terminal.service.SessionService
import dev.nightshell.terminal.service.SessionStatus
import dev.nightshell.terminal.ui.screens.settings.WorkingMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalTopBar(
    sessionBinder: SessionService.SessionBinder?,
    onMenuClick: () -> Unit,
    color: Color
) {
    val service = sessionBinder?.getService()
    val current = service?.currentSession?.value
    val sessionId = current?.first.orEmpty()
    val exited = service?.sessionStatus?.get(sessionId) == SessionStatus.EXITED

    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent
        ),
        title = {
            Column {
                Text(
                    text = sessionId.ifBlank { "NightShell" },
                    color = color,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (sessionId.isNotBlank()) {
                    val modeLabel = stringResource(
                        if (current?.second == WorkingMode.UBUNTU) strings.ubuntu_title else strings.android_title
                    )
                    val statusLabel = stringResource(
                        if (exited) strings.session_exited else strings.session_running
                    )
                    Text(
                        text = "$modeLabel · $statusLabel",
                        color = color.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = onMenuClick) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = stringResource(strings.menu),
                    tint = color
                )
            }
        }
    )
}
