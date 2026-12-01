package dev.nightshell.terminal.ui.screens.terminal

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.nightshell.components.compose.preferences.base.PreferenceGroup
import dev.nightshell.libcommons.child
import dev.nightshell.resources.strings
import dev.nightshell.terminal.service.SessionStatus
import dev.nightshell.terminal.ui.activities.terminal.MainActivity
import dev.nightshell.terminal.ui.activities.terminal.MainViewModel
import dev.nightshell.terminal.ui.components.SetStatusBarTextColor
import dev.nightshell.terminal.ui.screens.settings.SettingsCard
import dev.nightshell.terminal.ui.screens.settings.WorkingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    mainActivity: MainActivity,
    navController: NavController,
    mainViewModel: MainViewModel = viewModel(mainActivity),
    terminalViewModel: TerminalViewModel = viewModel(mainActivity)
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val isDarkActive = if (mainViewModel.followSystemTheme) systemDark else mainViewModel.isDarkMode
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val configuration = LocalConfiguration.current
    val drawerWidth = (configuration.screenWidthDp * 0.84).dp
    var showAddDialog by remember { mutableStateOf(false) }

    val sessionBinder = mainViewModel.sessionBinder

    LaunchedEffect(sessionBinder) {
        sessionBinder?.getService()?.refreshSessionStatus()
    }

    LaunchedEffect(isDarkActive) {
        withContext(Dispatchers.IO) {
            if (context.filesDir.child("background").exists().not()) {
                TerminalUtils.darkText.value = !isDarkActive
                TerminalUtils.hasCustomBackground.value = false
            } else {
                TerminalUtils.hasCustomBackground.value = true
                if (terminalViewModel.bitmap == null) {
                    BitmapFactory.decodeFile(context.filesDir.child("background").absolutePath)?.asImageBitmap()?.let {
                        terminalViewModel.bitmap = it
                    }
                }
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    val isDarkIcons = if (drawerState.isClosed) TerminalUtils.darkText.value else !isDarkActive
    SetStatusBarTextColor(isDarkIcons = isDarkIcons)

    if (showAddDialog && sessionBinder != null) {
        val binder = sessionBinder
        AddSessionDialog(
            onDismiss = { showAddDialog = false },
            onCreateSession = { mode ->
                val sessionId = binder.nextSessionId()
                binder.createSession(sessionId, TerminalBackEnd(mainActivity, binder), mode)
                terminalViewModel.changeSession(context, binder, sessionId)
                showAddDialog = false
            },
            onCreateCustomSession = { custom ->
                val sessionId = binder.uniqueSessionId(custom.name)
                val pendingCommand = MkSession.buildCustomPendingCommand(context, custom)
                binder.createSession(
                    sessionId,
                    TerminalBackEnd(mainActivity, binder),
                    WorkingMode.UBUNTU,
                    pendingCommand
                )
                terminalViewModel.changeSession(context, binder, sessionId)
                showAddDialog = false
            }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen || !terminalViewModel.showToolbar,
        drawerContent = {
            TerminalDrawer(
                drawerWidth = drawerWidth,
                sessionBinder = sessionBinder,
                navController = navController,
                onAddSession = { showAddDialog = true },
                onSessionSelected = { id ->
                    sessionBinder?.let { terminalViewModel.changeSession(context, it, id) }
                    scope.launch { drawerState.close() }
                }
            )
        }
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            BackgroundImage(terminalViewModel)

            Column(modifier = Modifier.fillMaxSize()) {
                if (terminalViewModel.showToolbar) {
                    TerminalTopBar(
                        sessionBinder = sessionBinder,
                        onMenuClick = { scope.launch { drawerState.open() } },
                        onAddClick = { showAddDialog = true },
                        color = TerminalUtils.getComposeColor()
                    )
                }

                val density = LocalDensity.current
                val topPadding = if (terminalViewModel.showToolbar) 0.dp else {
                    with(density) { TopAppBarDefaults.windowInsets.getTop(this).toDp() }
                }

                if (sessionBinder != null) {
                    val binder = sessionBinder
                    val service = binder.getService()
                    val currentId = service.currentSession.value.first
                    val currentStatus = service.sessionStatus[currentId]

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(top = topPadding)
                    ) {
                        SessionTabBar(
                            sessionBinder = binder,
                            onSelect = { id -> terminalViewModel.changeSession(context, binder, id) },
                            onClose = { id -> binder.terminateSession(id) },
                            onAdd = { showAddDialog = true }
                        )

                        if (currentId.isNotBlank() && currentStatus == SessionStatus.EXITED) {
                            ExitedSessionBar(
                                onRestart = { terminalViewModel.restartSession(context, binder, currentId) }
                            )
                        }

                        if (currentId.isNotBlank()) {
                            TerminalViewLayout(
                                viewModel = terminalViewModel,
                                mainActivity = mainActivity,
                                sessionBinder = binder,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .imePadding()
                                    .navigationBarsPadding()
                            )
                        } else {
                            EmptySessions(
                                onAdd = { showAddDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(top = topPadding)
                    )
                }
            }
        }
    }
}

@Composable
private fun ExitedSessionBar(onRestart: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(strings.session_exited),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onRestart) {
                Text(
                    text = stringResource(strings.restart_session),
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}

@Composable
private fun EmptySessions(onAdd: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(strings.no_sessions),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = stringResource(strings.no_sessions_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
        )
        Button(onClick = onAdd) {
            Text(stringResource(strings.shortcut_new_session))
        }
    }
}

@Composable
private fun BackgroundImage(viewModel: TerminalViewModel) {
    viewModel.bitmap?.let { bitmap ->
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(viewModel.wallAlpha)
                .let {
                    if (viewModel.backgroundBlur > 0f) {
                        it.blur(viewModel.backgroundBlur.dp)
                    } else {
                        it
                    }
                }
                .zIndex(-1f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSessionDialog(
    onDismiss: () -> Unit,
    onCreateSession: (Int) -> Unit,
    onCreateCustomSession: (CustomSession) -> Unit
) {
    val customSessions = remember { CustomSessions.getAll() }
    BasicAlertDialog(onDismissRequest = onDismiss) {
        PreferenceGroup {
            SettingsCard(
                title = { Text(stringResource(strings.ubuntu_title)) },
                description = { Text(stringResource(strings.ubuntu_desc)) },
                onClick = { onCreateSession(WorkingMode.UBUNTU) }
            )
            SettingsCard(
                title = { Text("Android") },
                description = { Text(stringResource(strings.android_desc)) },
                onClick = { onCreateSession(WorkingMode.ANDROID) }
            )
            customSessions.forEach { session ->
                SettingsCard(
                    title = { Text(session.name) },
                    description = { Text(session.shellPath) },
                    onClick = { onCreateCustomSession(session) }
                )
            }
        }
    }
}
