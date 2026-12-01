package dev.nightshell.terminal.ui.screens.hex

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import dev.nightshell.resources.strings
import dev.nightshell.terminal.files.BinarySummary
import dev.nightshell.terminal.files.Format
import dev.nightshell.terminal.files.HexDocument
import dev.nightshell.terminal.ui.routes.MainActivityRoutes
import dev.nightshell.terminal.ui.screens.files.FileOpenTargets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private const val BYTES_PER_ROW = 8

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HexViewerScreen(navController: NavController) {
    val context = LocalContext.current
    val target = remember { FileOpenTargets.hex }
    val file = remember(target) { target?.file(context) }
    var document by remember(file) { mutableStateOf(file?.let { HexDocument(it) }) }
    var version by remember { mutableStateOf(0) }
    var summaryVersion by remember { mutableStateOf(0) }
    var summary by remember { mutableStateOf<BinarySummary?>(null) }
    var readOnly by remember(file) { mutableStateOf(file?.let { !it.canWrite() } ?: true) }
    var selected by remember { mutableStateOf(0L) }
    var editOffset by remember { mutableStateOf<Long?>(null) }
    var editValue by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchAsHex by remember { mutableStateOf(false) }
    var searchMessage by remember { mutableStateOf<String?>(null) }
    var goToOpen by remember { mutableStateOf(false) }
    var insertOpen by remember { mutableStateOf(false) }
    var insertOffset by remember { mutableStateOf("") }
    var insertValue by remember { mutableStateOf("") }
    var infoOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val mutex = remember { Mutex() }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val length = remember(document, version) { document?.length ?: 0L }
    val rowCount = ((length + BYTES_PER_ROW - 1) / BYTES_PER_ROW)
        .coerceAtMost(Int.MAX_VALUE.toLong())
        .toInt()

    DisposableEffect(document) {
        val doc = document
        onDispose { doc?.close() }
    }

    LaunchedEffect(document, summaryVersion) {
        val doc = document ?: return@LaunchedEffect
        summary = withContext(Dispatchers.IO) {
            runCatching { mutex.withLock { doc.summary() } }.getOrElse {
                BinarySummary(
                    format = "Unreadable",
                    details = listOf("Error" to (it.message ?: "Cannot read this file"))
                )
            }
        }
    }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        message = null
    }

    BackHandler { navController.popBackStack() }

    val save: () -> Unit = save@{
        val doc = document ?: return@save
        if (readOnly) {
            message = "This file is read only"
            return@save
        }
        if (!doc.isModified) {
            message = "No changes to save"
            return@save
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { mutex.withLock { doc.save() } }
            }
            result.onSuccess {
                version++
                summaryVersion++
                message = "Saved. Backup kept as ${file?.name}.nightshell-bak"
            }.onFailure {
                message = it.message ?: "Cannot save this file"
            }
        }
    }

    val undo: () -> Unit = {
        val doc = document
        if (doc != null && doc.undoLastPatch()) {
            version++
            message = "Last byte edit undone"
        } else {
            message = "Nothing to undo"
        }
    }

    val redo: () -> Unit = {
        val doc = document
        if (doc != null && doc.redoLastPatch()) {
            version++
            message = "Byte edit restored"
        } else {
            message = "Nothing to redo"
        }
    }

    val reload: () -> Unit = {
        document?.close()
        document = file?.let { HexDocument(it) }
        version++
        summaryVersion++
        message = "Reloaded"
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = file?.name ?: stringResource(strings.hex_viewer),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (file != null) {
                            Text(
                                text = buildString {
                                    append(Format.bytes(length))
                                    append(" · ")
                                    append(if (readOnly) "read only" else "editable")
                                    if (document?.isModified == true) append(" · modified")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(strings.back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { searchOpen = true },
                        enabled = file != null
                    ) {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = stringResource(strings.search)
                        )
                    }
                    IconButton(
                        onClick = { infoOpen = true },
                        enabled = file != null
                    ) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = stringResource(strings.binary_info)
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.save_with_backup)) },
                                enabled = file != null && !readOnly,
                                onClick = {
                                    menuOpen = false
                                    save()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Undo last byte edit") },
                                enabled = document?.canUndo == true,
                                onClick = {
                                    menuOpen = false
                                    undo()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Redo byte edit") },
                                enabled = document?.canRedo == true,
                                onClick = {
                                    menuOpen = false
                                    redo()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Insert bytes") },
                                enabled = file != null && !readOnly,
                                onClick = {
                                    menuOpen = false
                                    insertOffset = "0x${selected.toString(16)}"
                                    insertValue = ""
                                    insertOpen = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Go to offset") },
                                enabled = file != null,
                                onClick = {
                                    menuOpen = false
                                    goToOpen = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Read-only: ${if (readOnly) "on" else "off"}") },
                                enabled = file?.canWrite() == true,
                                onClick = {
                                    menuOpen = false
                                    readOnly = !readOnly
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.reload)) },
                                enabled = file != null,
                                onClick = {
                                    menuOpen = false
                                    reload()
                                }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.copy_path)) },
                                enabled = file != null,
                                onClick = {
                                    menuOpen = false
                                    file?.let { copyPath(context, it.absolutePath) }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.properties)) },
                                enabled = file != null,
                                onClick = {
                                    menuOpen = false
                                    infoOpen = true
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            if (file != null) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Offset 0x${selected.toString(16).uppercase()}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${rowCount.coerceAtLeast(0)} rows · $BYTES_PER_ROW bytes/row",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    ) { padding ->
        if (file == null || !file.exists() || !file.canRead()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "No readable file is selected.",
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(onClick = {
                        navController.navigate(MainActivityRoutes.FileManager.route)
                    }) {
                        Text(stringResource(strings.open_file))
                    }
                }
            }
        } else if (rowCount == 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "This file is empty.",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Use Insert bytes to add data.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                items(
                    count = rowCount,
                    key = { it.toLong() }
                ) { row ->
                    val offset = row.toLong() * BYTES_PER_ROW
                    val bytes by produceState<ByteArray?>(
                        null,
                        offset,
                        version,
                        document
                    ) {
                        val doc = document
                        value = if (doc == null) {
                            null
                        } else {
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    mutex.withLock { doc.read(offset, BYTES_PER_ROW) }
                                }.getOrNull()
                            }
                        }
                    }
                    HexRow(
                        offset = offset,
                        bytes = bytes,
                        selected = selected,
                        readOnly = readOnly,
                        onByte = { position, value ->
                            selected = position
                            editOffset = position
                            editValue = "%02X".format(value.toInt() and 0xFF)
                        }
                    )
                }
            }
        }
    }

    editOffset?.let { offset ->
        AlertDialog(
            onDismissRequest = { editOffset = null },
            title = { Text(stringResource(strings.edit_byte)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Offset 0x${offset.toString(16).uppercase()}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                    OutlinedTextField(
                        value = editValue,
                        onValueChange = { editValue = it.filter(::isHex).take(64) },
                        label = { Text("Hex bytes") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "One or more bytes, for example FF or 00 01.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                val bytes = HexDocument.parseHex(editValue)
                TextButton(
                    enabled = bytes != null,
                    onClick = {
                        if (bytes != null) {
                            document?.patch(offset, bytes)
                            version++
                            editOffset = null
                        }
                    }
                ) {
                    Text(stringResource(strings.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editOffset = null }) {
                    Text(stringResource(strings.cancel))
                }
            }
        )
    }

    if (searchOpen) {
        AlertDialog(
            onDismissRequest = { searchOpen = false },
            title = { Text(stringResource(strings.search_bytes)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            searchMessage = null
                        },
                        label = { Text(stringResource(strings.search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = searchAsHex,
                            onClick = { searchAsHex = !searchAsHex },
                            label = { Text("Hex bytes") }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (searchAsHex) "Exact bytes" else "UTF-8 text",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    searchMessage?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (searchQuery.isNotEmpty()) {
                            scope.launch {
                                val found = withContext(Dispatchers.IO) {
                                    runCatching {
                                        mutex.withLock {
                                            if (searchAsHex) {
                                                val bytes = HexDocument.parseHex(searchQuery)
                                                if (bytes == null) -1L else {
                                                    document?.searchBytes(bytes, selected.coerceAtLeast(0)) ?: -1L
                                                }
                                            } else {
                                                document?.searchText(searchQuery, selected.coerceAtLeast(0)) ?: -1L
                                            }
                                        }
                                    }.getOrDefault(-1L)
                                }
                                if (found >= 0) {
                                    selected = found
                                    listState.animateScrollToItem((found / BYTES_PER_ROW).toInt())
                                    searchMessage = "Found at 0x${found.toString(16).uppercase()}"
                                    searchOpen = false
                                } else {
                                    searchMessage = "Not found"
                                }
                            }
                        }
                    }
                ) {
                    Text(stringResource(strings.search))
                }
            },
            dismissButton = {
                TextButton(onClick = { searchOpen = false }) {
                    Text(stringResource(strings.close))
                }
            }
        )
    }

    if (goToOpen) {
        GoToOffsetDialog(
            initial = selected.toString(16),
            onDismiss = { goToOpen = false },
            onConfirm = { offset ->
                val clamped = offset.coerceIn(0L, (length - 1L).coerceAtLeast(0L))
                selected = clamped
                goToOpen = false
                scope.launch {
                    listState.animateScrollToItem((clamped / BYTES_PER_ROW).toInt())
                }
            }
        )
    }

    if (insertOpen) {
        AlertDialog(
            onDismissRequest = { insertOpen = false },
            title = { Text("Insert bytes") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = insertOffset,
                        onValueChange = { insertOffset = it },
                        label = { Text(stringResource(strings.offset)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = insertValue,
                        onValueChange = { insertValue = it.filter(::isHex).take(1024) },
                        label = { Text("Hex bytes") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Insert rewrites the file immediately and keeps a .nightshell-bak backup. Unsaved byte edits are not included.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                val offset = HexDocument.parseOffset(insertOffset)
                val bytes = HexDocument.parseHex(insertValue)
                TextButton(
                    enabled = offset != null && offset in 0L..length && bytes != null,
                    onClick = {
                        val doc = document
                        if (doc != null && offset != null && bytes != null) {
                            insertOpen = false
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching {
                                        mutex.withLock { doc.insert(offset, bytes) }
                                    }
                                }
                                result.onSuccess {
                                    version++
                                    summaryVersion++
                                    message = "Inserted ${bytes.size} byte(s). Backup kept."
                                }.onFailure {
                                    message = it.message ?: "Cannot insert bytes"
                                }
                            }
                        }
                    }
                ) {
                    Text("Insert")
                }
            },
            dismissButton = {
                TextButton(onClick = { insertOpen = false }) {
                    Text(stringResource(strings.cancel))
                }
            }
        )
    }

    if (infoOpen) {
        val current = summary
        AlertDialog(
            onDismissRequest = { infoOpen = false },
            title = { Text(stringResource(strings.binary_info)) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (current == null) {
                        Text(
                            text = "Reading file…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = current.format,
                            style = MaterialTheme.typography.titleSmall
                        )
                        current.details.forEach { (label, value) ->
                            InfoRow(label, value)
                        }
                        if (current.sections.isNotEmpty()) {
                            Text(
                                text = "Sections",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                            current.sections.take(80).forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                                )
                            }
                        }
                        if (current.entries.isNotEmpty()) {
                            Text(
                                text = "Entries",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                            current.entries.take(120).forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { infoOpen = false }) {
                    Text(stringResource(strings.close))
                }
            }
        )
    }
}

@Composable
private fun HexRow(
    offset: Long,
    bytes: ByteArray?,
    selected: Long,
    readOnly: Boolean,
    onByte: (Long, Byte) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = offset.toString(16).uppercase().padStart(8, '0'),
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(8.dp))
        for (index in 0 until BYTES_PER_ROW) {
            val position = offset + index
            val value = bytes?.getOrNull(index)
            val isSelected = position == selected
            Text(
                text = if (value != null) "%02X".format(value.toInt() and 0xFF) else "  ",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = when {
                    isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                    value == null -> Color.Transparent
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                    )
                    .clickable(enabled = value != null && !readOnly) {
                        if (value != null) onByte(position, value)
                    }
                    .padding(horizontal = 1.dp)
            )
            Spacer(modifier = Modifier.width(2.dp))
        }
        Spacer(modifier = Modifier.width(6.dp))
        for (index in 0 until BYTES_PER_ROW) {
            val value = bytes?.getOrNull(index)
            Text(
                text = if (value != null) asciiOf(value) else " ",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = if (offset + index == selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        )
    }
}

@Composable
private fun GoToOffsetDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    var value by remember { mutableStateOf(initial) }
    val parsed = HexDocument.parseOffset(value)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(strings.go_to_offset)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(strings.offset)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = parsed != null && parsed >= 0,
                onClick = { parsed?.let(onConfirm) }
            ) {
                Text(stringResource(strings.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(strings.cancel))
            }
        }
    )
}

private fun isHex(char: Char): Boolean =
    char.isDigit() || char in 'a'..'f' || char in 'A'..'F'

private fun asciiOf(value: Byte): String {
    val code = value.toInt() and 0xFF
    return if (code in 32..126) code.toChar().toString() else "."
}

private fun copyPath(context: Context, path: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("path", path))
    Toast.makeText(context, "Path copied", Toast.LENGTH_SHORT).show()
}
