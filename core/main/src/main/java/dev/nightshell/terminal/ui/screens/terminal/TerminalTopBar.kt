package dev.nightshell.terminal.ui.screens.terminal

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import dev.nightshell.resources.strings
import dev.nightshell.terminal.service.SessionService
import dev.nightshell.terminal.service.SessionStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalTopBar(
    sessionBinder: SessionService.SessionBinder?,
    onMenuClick: () -> Unit,
    onAddClick: () -> Unit,
    color: Color
) {
    val service = sessionBinder?.getService()

    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent
        ),
        title = {
            Column {
                Text(text = "NightShell", color = color)
                service?.currentSession?.value?.let { (id, mode) ->
                    val exited = service.sessionStatus[id] == SessionStatus.EXITED
                    val status = if (exited) {
                        " · ${stringResource(strings.session_exited)}"
                    } else {
                        ""
                    }
                    Text(
                        style = MaterialTheme.typography.bodySmall,
                        text = "$id (${TerminalUtils.getNameOfWorkingMode(mode)})$status",
                        color = color
                    )
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = onMenuClick) {
                Icon(Icons.Default.Menu, null, tint = color)
            }
        },
        actions = {
            IconButton(onClick = onAddClick) {
                Icon(Icons.Default.Add, null, tint = color)
            }
        }
    )
}
