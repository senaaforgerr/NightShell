package dev.nightshell.terminal.ui.screens.downloader

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.nightshell.resources.strings
import dev.nightshell.terminal.ui.screens.terminal.ExecMode
import dev.nightshell.terminal.ui.screens.terminal.Rootfs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private fun hasRootAccess(): Boolean {
    val paths = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su")
    if (paths.none { File(it).exists() }) return false
    return try {
        val process = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        val exited = process.waitFor()
        exited == 0 && output.contains("uid=0")
    } catch (e: Exception) {
        false
    }
}

private sealed interface SetupState {
    object CheckingRoot : SetupState
    data class Installing(val phase: InstallPhase) : SetupState
    data class Failed(val error: InstallException) : SetupState
    object Ready : SetupState
}

@Composable
fun SetupScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var state by remember { mutableStateOf<SetupState>(SetupState.CheckingRoot) }
    var rootChecked by remember { mutableStateOf(false) }
    var showExecModeDialog by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var runId by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        if (Rootfs.execMode.value != null) {
            rootChecked = true
            return@LaunchedEffect
        }

        val hasRoot = withContext(Dispatchers.IO) { hasRootAccess() }
        rootChecked = true
        if (hasRoot) {
            showExecModeDialog = true
        } else {
            Rootfs.setExecMode(ExecMode.PROOT)
        }
    }

    LaunchedEffect(rootChecked, showExecModeDialog, attempt) {
        if (!rootChecked || showExecModeDialog) return@LaunchedEffect
        if (Rootfs.execMode.value == null) return@LaunchedEffect

        if (Rootfs.isRootfsInstalled(context)) {
            Rootfs.isInstalled.value = true
            state = SetupState.Ready
            return@LaunchedEffect
        }

        val id = ++runId
        state = SetupState.Installing(InstallPhase.Preparing)

        try {
            UbuntuInstaller.install(context) { phase ->
                mainHandler.post {
                    if (runId == id && state is SetupState.Installing) {
                        state = SetupState.Installing(phase)
                    }
                }
            }
            Rootfs.isInstalled.value = true
            state = SetupState.Ready
        } catch (e: InstallException) {
            state = SetupState.Failed(e)
        } catch (e: Exception) {
            state = SetupState.Failed(InstallException(InstallError.UNKNOWN, cause = e))
        }
    }

    if (showExecModeDialog) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text(stringResource(strings.setup_root_title)) },
            text = {
                Text(stringResource(strings.setup_root_message))
            },
            confirmButton = {
                TextButton(onClick = {
                    Rootfs.setExecMode(ExecMode.CHROOT)
                    showExecModeDialog = false
                }) { Text(stringResource(strings.setup_chroot)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    Rootfs.setExecMode(ExecMode.PROOT)
                    showExecModeDialog = false
                }) { Text(stringResource(strings.setup_proot)) }
            }
        )
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "NightShell",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = stringResource(strings.ubuntu_title),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(modifier = Modifier.height(32.dp))

            when (val current = state) {
                SetupState.CheckingRoot -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(strings.setup_checking_root),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    CircularProgressIndicator()
                }

                is SetupState.Installing -> InstallProgress(current.phase)

                is SetupState.Failed -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(strings.setup_error_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = installErrorMessage(current.error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = { attempt++ }) {
                        Text(stringResource(strings.retry))
                    }
                }

                SetupState.Ready -> CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun InstallProgress(phase: InstallPhase) {
    val label: String
    val progress: Float?
    when (phase) {
        InstallPhase.Preparing -> {
            label = stringResource(strings.setup_preparing)
            progress = null
        }
        InstallPhase.Verifying -> {
            label = stringResource(strings.setup_verifying)
            progress = null
        }
        is InstallPhase.Downloading -> {
            label = stringResource(strings.downloading, phase.percent)
            progress = phase.percent / 100f
        }
        is InstallPhase.Extracting -> {
            if (phase.percent != null) {
                label = stringResource(strings.setup_extracting_percent, phase.percent)
                progress = phase.percent / 100f
            } else {
                label = stringResource(strings.setup_extracting)
                progress = null
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth(0.8f)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun installErrorMessage(error: InstallException): String = when (error.error) {
    InstallError.NETWORK -> stringResource(strings.setup_network_error)
    InstallError.STORAGE -> stringResource(strings.setup_storage_error)
    InstallError.CORRUPT -> stringResource(strings.setup_corrupt_error)
    InstallError.UNSUPPORTED -> stringResource(strings.setup_unsupported_error, error.detail.orEmpty())
    InstallError.HTTP -> if (error.httpCode != null) {
        stringResource(strings.setup_http_error, error.httpCode)
    } else {
        stringResource(strings.setup_failed, error.message.orEmpty())
    }
    InstallError.UNKNOWN -> stringResource(strings.setup_failed, error.message ?: error.error.name)
}
