package dev.nightshell.terminal.ui.screens.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import dev.nightshell.resources.strings
import dev.nightshell.terminal.service.SessionService
import dev.nightshell.terminal.service.SessionStatus
import dev.nightshell.terminal.ui.routes.MainActivityRoutes
import dev.nightshell.terminal.ui.screens.settings.WorkingMode

@Composable
fun TerminalDrawer(
    drawerWidth: Dp,
    sessionBinder: SessionService.SessionBinder?,
    navController: NavController,
    onAddSession: () -> Unit,
    onSessionSelected: (String) -> Unit,
    onNavigate: () -> Unit
) {
    var sessionToRename by remember { mutableStateOf<String?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }

    val service = sessionBinder?.getService()
    val sessions = service?.sessionOrder ?: emptyList()

    ModalDrawerSheet(
        modifier = Modifier.width(drawerWidth),
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(strings.sessions),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = stringResource(strings.session_count, sessions.size),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    val keyboardController = LocalSoftwareKeyboardController.current

                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Sort,
                                contentDescription = stringResource(strings.sort_sessions)
                            )
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.sort_az)) },
                                onClick = {
                                    showSortMenu = false
                                    sessionBinder?.sortSessions(ascending = true)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.sort_za)) },
                                onClick = {
                                    showSortMenu = false
                                    sessionBinder?.sortSessions(ascending = false)
                                }
                            )
                        }
                    }

                    IconButton(onClick = {
                        navController.navigate(MainActivityRoutes.Settings.route)
                        keyboardController?.hide()
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(strings.settings)
                        )
                    }

                    IconButton(onClick = onAddSession) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(strings.shortcut_new_session)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AssistChip(
                    onClick = {
                        onNavigate()
                        navController.navigate(MainActivityRoutes.FileManager.route)
                    },
                    label = { Text(stringResource(strings.files)) },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
                AssistChip(
                    onClick = {
                        onNavigate()
                        navController.navigate(MainActivityRoutes.Editor.route)
                    },
                    label = { Text(stringResource(strings.editor)) },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Code,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                itemsIndexed(
                    items = sessions,
                    key = { _, sessionId -> sessionId }
                ) { index, sessionId ->
                    val mode = service?.sessionList?.get(sessionId) ?: WorkingMode.UBUNTU
                    val modeLabel = stringResource(
                        if (mode == WorkingMode.UBUNTU) strings.ubuntu_title else strings.android_title
                    )
                    SessionRow(
                        sessionId = sessionId,
                        selected = sessionId == service?.currentSession?.value?.first,
                        exited = service?.sessionStatus?.get(sessionId) == SessionStatus.EXITED,
                        modeLabel = modeLabel,
                        canMoveUp = index > 0,
                        canMoveDown = index < sessions.size - 1,
                        onSelect = { onSessionSelected(sessionId) },
                        onLongClick = { sessionToRename = sessionId },
                        onRename = { sessionToRename = sessionId },
                        onMoveUp = { sessionBinder?.moveSession(index, index - 1) },
                        onMoveDown = { sessionBinder?.moveSession(index, index + 1) },
                        onClose = { sessionBinder?.terminateSession(sessionId) }
                    )
                }
            }
        }
    }

    sessionToRename?.let { currentName ->
        var newName by remember(currentName) { mutableStateOf(currentName) }
        var errorMessage by remember(currentName) { mutableStateOf<String?>(null) }
        val alreadyExistsText = stringResource(strings.name_already_exists)
        val cannotBeEmptyText = stringResource(strings.name_cannot_be_empty)

        AlertDialog(
            onDismissRequest = { sessionToRename = null },
            title = { Text(text = stringResource(strings.rename_session)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = {
                            newName = it
                            errorMessage = null
                        },
                        label = { Text(stringResource(strings.session_name)) },
                        singleLine = true,
                        isError = errorMessage != null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (errorMessage != null) {
                        Text(
                            text = errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = newName.trim()
                        if (trimmed.isEmpty()) {
                            errorMessage = cannotBeEmptyText
                        } else if (trimmed != currentName && sessionBinder?.getService()?.sessionList?.containsKey(trimmed) == true) {
                            errorMessage = alreadyExistsText
                        } else {
                            sessionBinder?.renameSession(currentName, trimmed)
                            sessionToRename = null
                        }
                    }
                ) {
                    Text(stringResource(strings.rename))
                }
            },
            dismissButton = {
                TextButton(onClick = { sessionToRename = null }) {
                    Text(stringResource(strings.cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(
    sessionId: String,
    selected: Boolean,
    exited: Boolean,
    modeLabel: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSelect: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onClose: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val statusLabel = stringResource(
        if (exited) strings.session_exited else strings.session_running
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                onClick = onSelect,
                onLongClick = onLongClick
            ),
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(
                alpha = if (selected) 0.8f else 0.4f
            )
        )
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sessionId,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = FontFamily.Monospace
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (exited) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary
                            )
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "$modeLabel · $statusLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = stringResource(strings.session_actions),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(strings.rename)) },
                        onClick = {
                            menuOpen = false
                            onRename()
                        }
                    )
                    if (canMoveUp) {
                        DropdownMenuItem(
                            text = { Text(stringResource(strings.move_up)) },
                            onClick = {
                                menuOpen = false
                                onMoveUp()
                            }
                        )
                    }
                    if (canMoveDown) {
                        DropdownMenuItem(
                            text = { Text(stringResource(strings.move_down)) },
                            onClick = {
                                menuOpen = false
                                onMoveDown()
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(strings.shortcut_close_session),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onClose()
                        }
                    )
                }
            }
        }
    }
}
