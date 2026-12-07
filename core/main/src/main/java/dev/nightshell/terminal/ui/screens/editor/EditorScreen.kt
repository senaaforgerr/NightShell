package dev.nightshell.terminal.ui.screens.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Redo
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import dev.nightshell.resources.strings
import dev.nightshell.terminal.files.EditorDraftStore
import dev.nightshell.terminal.files.FileItem
import dev.nightshell.terminal.files.FileRepository
import dev.nightshell.terminal.files.FileSort
import dev.nightshell.terminal.files.Format
import dev.nightshell.terminal.files.FileTypes
import dev.nightshell.terminal.files.Languages
import dev.nightshell.terminal.files.StorageRoot
import dev.nightshell.terminal.files.SyntaxColors
import dev.nightshell.terminal.files.SyntaxHighlighter
import dev.nightshell.terminal.files.TextFileIO
import dev.nightshell.terminal.files.VPath
import dev.nightshell.terminal.discord.DiscordPresenceController
import dev.nightshell.terminal.ui.routes.MainActivityRoutes
import dev.nightshell.terminal.ui.screens.files.FileOpenTargets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private const val MAX_LINE_NUMBERS = 2_000
private const val MAX_CONTENT_LINE_CHARS = 4_000
private const val MONOSPACE_CHAR_WIDTH = 0.62f
private const val SYNC_METRICS_CHARS = 50_000
private const val MAX_SUGGESTION_SCAN_CHARS = 50_000
private const val METRICS_DEBOUNCE_MS = 150L

private data class TextMetrics(val lineCount: Int, val longestLine: Int)

private fun measureText(text: String): TextMetrics {
    var lineCount = 1
    var longestLine = 0
    var lineStart = 0
    var index = 0
    while (index < text.length) {
        if (text[index] == '\n') {
            lineCount++
            if (index - lineStart > longestLine) longestLine = index - lineStart
            lineStart = index + 1
        }
        index++
    }
    return TextMetrics(lineCount, maxOf(longestLine, text.length - lineStart))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val draftStore = remember { EditorDraftStore(File(context.filesDir, "editor-drafts")) }
    val snackbarHostState = remember { SnackbarHostState() }

    var message by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var saveAsOpen by remember { mutableStateOf(false) }
    var saveAsName by remember { mutableStateOf("") }
    var goToLineOpen by remember { mutableStateOf(false) }
    var encodingOpen by remember { mutableStateOf(false) }
    var fontSizeOpen by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var scrollToLine by remember { mutableStateOf<Int?>(null) }
    var closeRequest by remember { mutableStateOf<EditorTab?>(null) }
    var draftPrompt by remember { mutableStateOf<Pair<EditorTab, String>?>(null) }

    val tab = EditorTabs.active

    LaunchedEffect(tab?.file?.absolutePath) {
        DiscordPresenceController.onEditorActive(
            fileName = tab?.file?.name,
            language = tab?.file?.name?.let { Languages.forFile(it).displayName },
            projectName = tab?.path?.segments?.dropLast(1)?.firstOrNull(),
        )
    }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        message = null
    }

    val openPath: (VPath) -> Unit = { path ->
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = path.file(context)
                    when (val opened = TextFileIO.open(file)) {
                        is TextFileIO.OpenResult.Editable -> EditorTab(
                            file = file,
                            path = path,
                            initialText = opened.document.text,
                            charset = opened.document.charsetName,
                            bom = opened.document.bom,
                            lineEnding = opened.document.lineEnding,
                            lastModified = opened.document.lastModified,
                            readOnly = !file.canWrite()
                        )
                        is TextFileIO.OpenResult.Preview -> EditorTab(
                            file = file,
                            path = path,
                            initialText = opened.text,
                            charset = opened.charsetName,
                            bom = false,
                            lineEnding = opened.lineEnding,
                            lastModified = file.lastModified(),
                            readOnly = true,
                            previewMode = true,
                            previewTruncated = opened.truncated,
                            previewBytes = opened.previewBytes,
                            totalBytes = opened.totalBytes
                        )
                    }
                }
            }
            result.onSuccess { loaded ->
                val existing = EditorTabs.find(loaded.file)
                if (existing >= 0) {
                    val current = EditorTabs.tabs[existing]
                    if (current.preview) {
                        // A preview has no unsaved state, so a reload can replace it.
                        EditorTabs.add(loaded)
                    } else {
                        EditorTabs.activate(existing)
                    }
                } else {
                    EditorTabs.add(loaded)
                    if (!loaded.preview) {
                        val draft = withContext(Dispatchers.IO) {
                            draftStore.load(loaded.file.absolutePath)
                        }
                        if (draft != null && draft.first > loaded.lastKnownModified) {
                            draftPrompt = loaded to draft.second
                        }
                    }
                }
            }.onFailure {
                message = it.message ?: "Cannot open this file"
            }
        }
    }

    LaunchedEffect(Unit) {
        EditorTabs.takePending()?.let(openPath)
    }

    BackHandler { navController.popBackStack() }

    val save: (String?) -> Unit = save@{ name ->
        val active = EditorTabs.active ?: return@save
        if (active.preview) {
            message = "This is a read-only preview"
            return@save
        }
        if (active.readOnly) {
            message = "This file is read only"
            return@save
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val target = if (name != null) File(active.file.parentFile, name) else active.file
                    TextFileIO.write(
                        target,
                        active.text,
                        active.charset,
                        active.bom,
                        active.lineEnding
                    )
                    target
                }
            }
            result.onSuccess { target ->
                if (target.absolutePath != active.file.absolutePath) {
                    draftStore.clear(active.file.absolutePath)
                    active.file = target
                }
                active.lastKnownModified = target.lastModified()
                active.dirty = false
                active.externalChange = false
                draftStore.clear(target.absolutePath)
                message = "Saved ${target.name}"
            }.onFailure {
                message = it.message ?: "Cannot save this file"
            }
        }
    }

    val reload: () -> Unit = {
        val active = EditorTabs.active
        if (active != null && active.preview) {
            openPath(active.path)
            message = "Reloaded ${active.name}"
        } else if (active != null) {
            scope.launch {
                val document = withContext(Dispatchers.IO) {
                    runCatching { TextFileIO.read(active.file) }.getOrNull()
                }
                if (document != null) {
                    active.text = document.text
                    active.selection = TextRange.Zero
                    active.dirty = false
                    active.externalChange = false
                    active.lastKnownModified = document.lastModified
                    draftStore.clear(active.file.absolutePath)
                    message = "Reloaded ${active.name}"
                } else {
                    message = "Cannot reload this file"
                }
            }
        }
    }

    val openHex: (EditorTab) -> Unit = { target ->
        FileOpenTargets.hex = target.path
        navController.navigate(MainActivityRoutes.HexViewer.route)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = tab?.let {
                                (if (it.dirty) "• " else "") +
                                    (if (it.preview) "Preview · " else "") + it.name
                            } ?: stringResource(strings.editor),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tab != null) {
                            Text(
                                text = tab.file.absolutePath,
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
                    if (tab != null) {
                        IconButton(
                            onClick = { tab.undo() },
                            enabled = !tab.preview && tab.undoStack.isNotEmpty()
                        ) {
                            Icon(Icons.Outlined.Undo, contentDescription = "Undo")
                        }
                        IconButton(
                            onClick = { tab.redo() },
                            enabled = !tab.preview && tab.redoStack.isNotEmpty()
                        ) {
                            Icon(Icons.Outlined.Redo, contentDescription = "Redo")
                        }
                        IconButton(
                            onClick = { save(null) },
                            enabled = tab.dirty && !tab.readOnly
                        ) {
                            Icon(Icons.Outlined.Save, contentDescription = stringResource(strings.save))
                        }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.save_as)) },
                                enabled = tab != null && !tab.preview,
                                onClick = {
                                    menuOpen = false
                                    saveAsName = tab?.name.orEmpty()
                                    saveAsOpen = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Find and replace") },
                                enabled = tab != null && !tab.preview,
                                onClick = {
                                    menuOpen = false
                                    showFind = !showFind
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.go_to_line)) },
                                enabled = tab != null && !tab.preview,
                                onClick = {
                                    menuOpen = false
                                    goToLineOpen = true
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "${stringResource(strings.word_wrap)}: " +
                                            if (tab?.wordWrap == true) "On" else "Off"
                                    )
                                },
                                enabled = tab != null && !tab.preview,
                                onClick = {
                                    menuOpen = false
                                    tab?.let { it.wordWrap = !it.wordWrap }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.encoding)) },
                                enabled = tab != null && !tab.preview,
                                onClick = {
                                    menuOpen = false
                                    encodingOpen = true
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "${stringResource(strings.line_ending)}: " +
                                            if (tab?.lineEnding == TextFileIO.CRLF) "CRLF" else "LF"
                                    )
                                },
                                enabled = tab != null && !tab.preview,
                                onClick = {
                                    menuOpen = false
                                    tab?.let {
                                        it.lineEnding = if (it.lineEnding == TextFileIO.CRLF) {
                                            TextFileIO.LF
                                        } else {
                                            TextFileIO.CRLF
                                        }
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.font_size)) },
                                enabled = tab != null,
                                onClick = {
                                    menuOpen = false
                                    fontSizeOpen = true
                                }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.reload)) },
                                enabled = tab != null,
                                onClick = {
                                    menuOpen = false
                                    reload()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(strings.close),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                enabled = tab != null,
                                onClick = {
                                    menuOpen = false
                                    tab?.let { request ->
                                        if (request.dirty) closeRequest = request
                                        else EditorTabs.close(EditorTabs.activeIndex)
                                    }
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (EditorTabs.tabs.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(EditorTabs.tabs) { index, item ->
                        FilterChip(
                            selected = index == EditorTabs.activeIndex,
                            onClick = { EditorTabs.activate(index) },
                            label = {
                                Text(
                                    text = (if (item.dirty) "• " else "") + item.name,
                                    maxLines = 1
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        if (item.dirty) closeRequest = item
                                        else EditorTabs.close(index)
                                    },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = stringResource(strings.close),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        )
                    }
                    item {
                        IconButton(onClick = { showPicker = true }) {
                            Icon(Icons.Outlined.Add, contentDescription = stringResource(strings.new_tab))
                        }
                    }
                }
            }

            if (tab == null) {
                EmptyEditor(
                    onOpen = { navController.navigate(MainActivityRoutes.FileManager.route) },
                    modifier = Modifier.weight(1f)
                )
            } else {
                key(tab) {
                    EditorContent(
                        tab = tab,
                        draftStore = draftStore,
                        showFind = showFind,
                        onCloseFind = { showFind = false },
                        scrollToLine = scrollToLine,
                        onConsumedScrollLine = { scrollToLine = null },
                        onMessage = { message = it },
                        onOpenHex = { openHex(tab) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (saveAsOpen) {
        AlertDialog(
            onDismissRequest = { saveAsOpen = false },
            title = { Text(stringResource(strings.save_as)) },
            text = {
                OutlinedTextField(
                    value = saveAsName,
                    onValueChange = { saveAsName = it },
                    label = { Text(stringResource(strings.name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = saveAsName.isNotBlank(),
                    onClick = {
                        saveAsOpen = false
                        save(saveAsName.trim())
                    }
                ) {
                    Text(stringResource(strings.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { saveAsOpen = false }) {
                    Text(stringResource(strings.cancel))
                }
            }
        )
    }

    if (goToLineOpen) {
        GoToLineDialog(
            onDismiss = { goToLineOpen = false },
            onConfirm = { line ->
                goToLineOpen = false
                scrollToLine = line
            }
        )
    }

    if (encodingOpen && tab != null) {
        AlertDialog(
            onDismissRequest = { encodingOpen = false },
            title = { Text(stringResource(strings.encoding)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextFileIO.supportedCharsets.forEach { charset ->
                        FilterChip(
                            selected = tab.charset == charset,
                            onClick = {
                                tab.charset = charset
                                encodingOpen = false
                            },
                            label = { Text(charset) }
                        )
                    }
                    Text(
                        text = "The new encoding is applied the next time the file is saved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { encodingOpen = false }) {
                    Text(stringResource(strings.close))
                }
            }
        )
    }

    if (fontSizeOpen && tab != null) {
        AlertDialog(
            onDismissRequest = { fontSizeOpen = false },
            title = { Text(stringResource(strings.font_size)) },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    TextButton(onClick = {
                        tab.fontSize = (tab.fontSize - 1f).coerceAtLeast(9f)
                    }) { Text("A-") }
                    Text("${tab.fontSize.toInt()} sp", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = {
                        tab.fontSize = (tab.fontSize + 1f).coerceAtMost(28f)
                    }) { Text("A+") }
                }
            },
            confirmButton = {
                TextButton(onClick = { fontSizeOpen = false }) {
                    Text(stringResource(strings.close))
                }
            }
        )
    }

    closeRequest?.let { request ->
        AlertDialog(
            onDismissRequest = { closeRequest = null },
            title = { Text(stringResource(strings.unsaved_changes)) },
            text = { Text("Close ${request.name} and discard the changes?") },
            confirmButton = {
                TextButton(onClick = {
                    val index = EditorTabs.tabs.indexOf(request)
                    if (index >= 0) EditorTabs.close(index)
                    closeRequest = null
                }) {
                    Text(stringResource(strings.discard), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { closeRequest = null }) {
                    Text(stringResource(strings.cancel))
                }
            }
        )
    }

    draftPrompt?.let { (draftTab, draftText) ->
        AlertDialog(
            onDismissRequest = { draftPrompt = null },
            title = { Text(stringResource(strings.restore_draft)) },
            text = { Text("An unsaved draft for ${draftTab.name} is newer than the file.") },
            confirmButton = {
                TextButton(onClick = {
                    draftTab.text = draftText
                    draftTab.selection = TextRange.Zero
                    draftTab.dirty = true
                    draftPrompt = null
                }) {
                    Text(stringResource(strings.restore_draft))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    draftStore.clear(draftTab.file.absolutePath)
                    draftPrompt = null
                }) {
                    Text(stringResource(strings.discard))
                }
            }
        )
    }

    if (showPicker) {
        FilePickerDialog(
            onDismiss = { showPicker = false },
            onPick = { path ->
                showPicker = false
                openPath(path)
            }
        )
    }
}

@Composable
private fun EditorContent(
    tab: EditorTab,
    draftStore: EditorDraftStore,
    showFind: Boolean,
    onCloseFind: () -> Unit,
    scrollToLine: Int?,
    onConsumedScrollLine: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenHex: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (tab.preview) {
        LargeTextPreview(tab = tab, onOpenHex = onOpenHex, modifier = modifier)
        return
    }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val vertical = rememberScrollState()
    val horizontal = rememberScrollState()
    val lineHeight = (tab.fontSize * 1.35f).sp
    val lineHeightPx = with(density) { lineHeight.toPx() }
    val textStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = tab.fontSize.sp,
        lineHeight = lineHeight,
        color = MaterialTheme.colorScheme.onSurface
    )
    val lineNumberStyle = textStyle.copy(color = MaterialTheme.colorScheme.outline)
    val syncMetrics = remember(tab.text) {
        if (tab.text.length <= SYNC_METRICS_CHARS) measureText(tab.text) else null
    }
    val asyncMetrics by produceState<TextMetrics?>(initialValue = null, tab.text) {
        if (tab.text.length > SYNC_METRICS_CHARS) {
            delay(METRICS_DEBOUNCE_MS)
            value = withContext(Dispatchers.Default) { measureText(tab.text) }
        }
    }
    val metrics = syncMetrics ?: asyncMetrics ?: TextMetrics(1, 0)
    val lineCount = metrics.lineCount
    val lineNumbers = remember(lineCount) {
        if (lineCount <= MAX_LINE_NUMBERS) (1..lineCount).joinToString("\n") else ""
    }
    val language = remember(tab.name) { Languages.forFile(tab.name) }
    val colors = SyntaxColors(
        keyword = MaterialTheme.colorScheme.primary,
        string = MaterialTheme.colorScheme.tertiary,
        comment = MaterialTheme.colorScheme.onSurfaceVariant,
        number = MaterialTheme.colorScheme.secondary,
        type = MaterialTheme.colorScheme.primary,
        function = MaterialTheme.colorScheme.primary,
        annotation = MaterialTheme.colorScheme.secondary,
        key = MaterialTheme.colorScheme.tertiary,
        match = MaterialTheme.colorScheme.primary
    )
    val cursor = if (tab.text.length <= 60_000) tab.selection.start else -1
    val highlightEnabled = tab.text.length <= SyntaxHighlighter.MAX_HIGHLIGHT_CHARS
    val transformation = remember(tab.text, cursor, language.id, colors, highlightEnabled) {
        if (!highlightEnabled) {
            VisualTransformation.None
        } else {
            VisualTransformation { annotated ->
                TransformedText(
                    SyntaxHighlighter.highlight(annotated.text, language, colors, cursor),
                    OffsetMapping.Identity
                )
            }
        }
    }
    val charWidthPx = with(density) { tab.fontSize.sp.toPx() * MONOSPACE_CHAR_WIDTH }
    val contentWidth = with(density) {
        (metrics.longestLine.coerceAtMost(MAX_CONTENT_LINE_CHARS) * charWidthPx + 32.dp.toPx()).toDp()
    }

    var findQuery by remember(tab) { mutableStateOf("") }
    var replaceQuery by remember(tab) { mutableStateOf("") }
    var lastMatch by remember(tab) { mutableStateOf(-1) }

    val prefix = remember(tab.text, tab.selection.start, highlightEnabled) {
        if (highlightEnabled) currentWord(tab.text, tab.selection.start) else ""
    }
    val suggestions = remember(tab, prefix, language.id, highlightEnabled) {
        if (!highlightEnabled || prefix.length < 2 ||
            tab.text.length > MAX_SUGGESTION_SCAN_CHARS
        ) {
            emptyList()
        } else {
            (tab.suggestionPool(language.keywords + language.types))
                .asSequence()
                .filter { it.startsWith(prefix) && it != prefix }
                .take(8)
                .toList()
        }
    }

    LaunchedEffect(tab) {
        if (tab.preview) return@LaunchedEffect
        snapshotFlow { tab.text to tab.dirty }.collectLatest { (text, dirty) ->
            if (dirty) {
                delay(1500)
                withContext(Dispatchers.IO) {
                    draftStore.save(tab.file.absolutePath, text)
                }
            }
        }
    }

    LaunchedEffect(tab) {
        if (tab.preview) return@LaunchedEffect
        while (true) {
            delay(4000)
            val modified = withContext(Dispatchers.IO) { tab.file.lastModified() }
            if (modified != tab.lastKnownModified) {
                if (tab.dirty) {
                    tab.externalChange = true
                } else {
                    val document = withContext(Dispatchers.IO) {
                        runCatching { TextFileIO.read(tab.file) }.getOrNull()
                    }
                    if (document != null) {
                        tab.text = document.text
                        tab.selection = TextRange.Zero
                        tab.lastKnownModified = document.lastModified
                    }
                }
            }
        }
    }

    LaunchedEffect(scrollToLine) {
        val line = scrollToLine ?: return@LaunchedEffect
        val offset = offsetOfLine(tab.text, line)
        tab.selection = TextRange(offset)
        vertical.animateScrollTo(((line - 1) * lineHeightPx).toInt())
        onConsumedScrollLine()
    }

    LaunchedEffect(
        tab.selection.start,
        tab.text,
        tab.wordWrap,
        charWidthPx,
        horizontal.viewportSize,
        horizontal.maxValue
    ) {
        if (tab.wordWrap) return@LaunchedEffect
        val cursor = tab.selection.start.coerceIn(0, tab.text.length)
        val lineStart = if (cursor == 0) 0 else tab.text.lastIndexOf('\n', cursor - 1) + 1
        val x = ((cursor - lineStart) * charWidthPx).toInt()
        val viewport = horizontal.viewportSize
        if (viewport <= 0) return@LaunchedEffect
        val margin = (charWidthPx * 2).toInt()
        val target = when {
            x < horizontal.value -> x
            x > horizontal.value + viewport - margin -> x - viewport + margin
            else -> -1
        }
        if (target >= 0) horizontal.animateScrollTo(target)
    }

    val change: (TextFieldValue) -> Unit = { newValue ->
        if (newValue.text != tab.text) {
            tab.recordUndo()
            var applied = newValue
            if (newValue.text.length == tab.text.length + 1) {
                val caret = newValue.selection.start
                if (caret > 0 && newValue.text[caret - 1] == '\n') {
                    val lineStart = newValue.text.lastIndexOf('\n', caret - 2) + 1
                    val previousLine = newValue.text.substring(lineStart, caret - 1)
                    val indent = previousLine.takeWhile { it == ' ' || it == '\t' }
                    val trimmed = previousLine.trimEnd()
                    val extra = if (
                        trimmed.endsWith("{") || trimmed.endsWith(":") ||
                        trimmed.endsWith("(") || trimmed.endsWith("[")
                    ) {
                        "    "
                    } else {
                        ""
                    }
                    val insertion = indent + extra
                    if (insertion.isNotEmpty()) {
                        val text = newValue.text.substring(0, caret) +
                            insertion + newValue.text.substring(caret)
                        applied = TextFieldValue(text, TextRange(caret + insertion.length))
                    }
                }
            }
            tab.text = applied.text
            tab.selection = applied.selection
            tab.dirty = true
        } else {
            tab.selection = newValue.selection
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (tab.externalChange) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(strings.file_changed),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        tab.externalChange = false
                        tab.lastKnownModified = tab.file.lastModified()
                    }) {
                        Text("Keep")
                    }
                }
            }
        }

        if (showFind) {
            FindPanel(
                query = findQuery,
                replacement = replaceQuery,
                onQueryChange = { findQuery = it; lastMatch = -1 },
                onReplacementChange = { replaceQuery = it },
                onFindNext = {
                    val found = findNext(tab.text, findQuery, lastMatch + 1)
                    if (found >= 0) {
                        lastMatch = found
                        tab.selection = TextRange(found, found + findQuery.length)
                        val line = lineOf(tab.text, found)
                        scope.launch { vertical.animateScrollTo((line * lineHeightPx).toInt()) }
                    } else {
                        onMessage("No match for \"$findQuery\"")
                    }
                },
                onReplace = {
                    val start = tab.selection.start
                    val end = tab.selection.end
                    if (end > start && tab.text.substring(start, end).equals(findQuery, ignoreCase = true)) {
                        tab.recordUndo()
                        tab.text = tab.text.substring(0, start) + replaceQuery + tab.text.substring(end)
                        tab.selection = TextRange(start + replaceQuery.length)
                        tab.dirty = true
                    }
                },
                onReplaceAll = {
                    if (findQuery.isNotEmpty()) {
                        val pattern = Regex(Regex.escape(findQuery), RegexOption.IGNORE_CASE)
                        val count = pattern.findAll(tab.text).count()
                        if (count > 0) {
                            tab.recordUndo()
                            tab.text = pattern.replace(tab.text, Regex.escapeReplacement(replaceQuery))
                            tab.selection = TextRange.Zero
                            tab.dirty = true
                            onMessage("Replaced $count occurrence(s)")
                        }
                    }
                },
                onClose = onCloseFind
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(vertical)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                if (lineNumbers.isNotEmpty()) {
                    Text(
                        text = lineNumbers,
                        style = lineNumberStyle,
                        textAlign = TextAlign.End,
                        softWrap = false,
                        modifier = Modifier.padding(start = 8.dp, end = 10.dp, top = 8.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (tab.wordWrap) Modifier else Modifier.horizontalScroll(horizontal)
                        )
                ) {
                    BasicTextField(
                        value = TextFieldValue(tab.text, tab.selection),
                        onValueChange = change,
                        readOnly = tab.readOnly,
                        textStyle = textStyle,
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        visualTransformation = transformation,
                        modifier = Modifier
                            .then(
                                if (tab.wordWrap) Modifier.fillMaxWidth()
                                else Modifier.widthIn(min = contentWidth)
                            )
                            .padding(8.dp)
                    )
                }
            }
        }

        if (!tab.wordWrap) {
            EditorHorizontalScrollbar(
                state = horizontal,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        if (suggestions.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(suggestions) { word ->
                    AssistChip(
                        onClick = {
                            val caret = tab.selection.start
                            val start = (caret - prefix.length).coerceAtLeast(0)
                            tab.recordUndo()
                            tab.text = tab.text.substring(0, start) + word + tab.text.substring(caret)
                            tab.selection = TextRange(start + word.length)
                            tab.dirty = true
                        },
                        label = { Text(word, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }
        }

        EditorStatusBar(tab = tab, lineCount = lineCount)
    }
}

@Composable
private fun LargeTextPreview(
    tab: EditorTab,
    onOpenHex: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val horizontal = rememberScrollState()
    val index by produceState<PreviewTextIndex?>(initialValue = null, tab.text) {
        value = withContext(Dispatchers.Default) { PreviewTextIndex(tab.text) }
    }
    val current = index
    if (current == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.4f))
        }
        return
    }
    val textStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = tab.fontSize.sp,
        lineHeight = (tab.fontSize * 1.35f).sp,
        color = MaterialTheme.colorScheme.onSurface
    )
    val charWidthPx = with(density) { tab.fontSize.sp.toPx() * MONOSPACE_CHAR_WIDTH }
    val contentWidth = with(density) {
        (current.longestSegment * charWidthPx + 32.dp.toPx()).toDp()
    }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (tab.previewTruncated) {
                            "Large file preview"
                        } else {
                            "Read-only preview"
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = if (tab.previewTruncated) {
                            "Showing ${Format.bytes(tab.previewBytes)} of " +
                                "${Format.bytes(tab.totalBytes)}. Editing is disabled to " +
                                "keep the app responsive."
                        } else {
                            "This file is too large or has very long lines for the editor. " +
                                "Editing is disabled to keep the app responsive."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(onClick = onOpenHex) { Text("Hex") }
            }
        }
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val viewportWidth = maxWidth
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(horizontal)
            ) {
                LazyColumn(
                    modifier = Modifier
                        .width(maxOf(contentWidth, viewportWidth))
                        .fillMaxHeight()
                ) {
                    items(current.segmentCount) { segment ->
                        Text(
                            text = current.segment(segment).ifEmpty { " " },
                            style = textStyle,
                            softWrap = false,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }
        EditorHorizontalScrollbar(state = horizontal)
        EditorStatusBar(tab = tab, lineCount = current.lineCount)
    }
}

@Composable
private fun FindPanel(
    query: String,
    replacement: String,
    onQueryChange: (String) -> Unit,
    onReplacementChange: (String) -> Unit,
    onFindNext: () -> Unit,
    onReplace: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    label = { Text(stringResource(strings.find)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(strings.close))
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp)
            ) {
                OutlinedTextField(
                    value = replacement,
                    onValueChange = onReplacementChange,
                    label = { Text(stringResource(strings.replace)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onFindNext) { Text(stringResource(strings.next)) }
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onReplace) { Text(stringResource(strings.replace)) }
                TextButton(onClick = onReplaceAll) { Text(stringResource(strings.replace_all)) }
            }
        }
    }
}

@Composable
private fun EditorStatusBar(tab: EditorTab, lineCount: Int) {
    val cursor = tab.selection.start.coerceIn(0, tab.text.length)
    val lineAndColumn = remember(tab.text, cursor) {
        if (tab.text.length > SYNC_METRICS_CHARS) {
            null
        } else {
            var line = 1
            var lastNewline = -1
            var index = 0
            while (index < cursor) {
                if (tab.text[index] == '\n') {
                    line++
                    lastNewline = index
                }
                index++
            }
            line to (cursor - lastNewline)
        }
    }
    val readOnly = stringResource(strings.read_only)
    val details = buildString {
        append(tab.charset)
        append(" · ")
        append(if (tab.lineEnding == TextFileIO.CRLF) "CRLF" else "LF")
        append(" · ")
        append(lineCount)
        append(" lines")
        if (tab.preview) append(" · preview")
        if (tab.text.length > SyntaxHighlighter.MAX_HIGHLIGHT_CHARS) append(" · plain text")
        if (tab.readOnly) {
            append(" · ")
            append(readOnly)
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = when {
                    tab.preview -> "Preview"
                    lineAndColumn != null -> "Ln ${lineAndColumn.first}, Col ${lineAndColumn.second}"
                    else -> "Offset $cursor"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = details,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EditorHorizontalScrollbar(
    state: androidx.compose.foundation.ScrollState,
    modifier: Modifier = Modifier
) {
    val viewport = state.viewportSize
    val max = state.maxValue
    if (viewport <= 0 || max <= 0) return
    val density = LocalDensity.current
    val thumbColor = MaterialTheme.colorScheme.outlineVariant
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(12.dp)
            .padding(horizontal = 8.dp)
    ) {
        val trackWidth = constraints.maxWidth.toFloat()
        if (trackWidth <= 0f) return@BoxWithConstraints
        val content = max + viewport
        val thumbFraction = (viewport.toFloat() / content).coerceIn(0.05f, 1f)
        val minThumb = with(density) { 24.dp.toPx() }.coerceAtMost(trackWidth)
        val thumbWidthPx = (trackWidth * thumbFraction).coerceIn(minThumb, trackWidth)
        val travel = (trackWidth - thumbWidthPx).coerceAtLeast(1f)
        val offsetPx = travel * state.value / max
        Box(
            modifier = Modifier
                .offset { IntOffset(offsetPx.roundToInt(), 0) }
                .width(with(density) { thumbWidthPx.toDp() })
                .fillMaxHeight()
                .clip(CircleShape)
                .background(thumbColor)
                .pointerInput(max, travel) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        state.dispatchRawDelta(dragAmount / travel * max)
                    }
                }
        )
    }
}

@Composable
private fun EmptyEditor(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Outlined.InsertDriveFile,
                contentDescription = null,
                modifier = Modifier.size(42.dp),
                tint = MaterialTheme.colorScheme.outline
            )
            Text(
                text = stringResource(strings.editor_empty),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 12.dp)
            )
            TextButton(onClick = onOpen) {
                Text(stringResource(strings.open_file))
            }
        }
    }
}

@Composable
private fun GoToLineDialog(onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var value by remember { mutableStateOf("") }
    val line = value.toIntOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(strings.go_to_line)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it.filter(Char::isDigit) },
                label = { Text(stringResource(strings.line)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = line != null && line > 0,
                onClick = { onConfirm(line ?: 1) }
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

@Composable
private fun FilePickerDialog(onDismiss: () -> Unit, onPick: (VPath) -> Unit) {
    val context = LocalContext.current
    val repository = remember { FileRepository(context) }
    var directory by remember { mutableStateOf(VPath(StorageRoot.UBUNTU_HOME)) }
    var entries by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var totalEntries by remember { mutableStateOf(0) }
    var truncated by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(directory) {
        loading = true
        val result = withContext(Dispatchers.IO) {
            runCatching {
                repository.scan(
                    directory,
                    false,
                    FileSort.NAME_ASC,
                    keep = { name, isDirectory -> isDirectory || FileTypes.isTextName(name) }
                )
            }
        }
        result.onSuccess { listing ->
            entries = listing.items
            totalEntries = listing.totalCount
            truncated = listing.truncated
            error = null
        }.onFailure {
            entries = emptyList()
            totalEntries = 0
            truncated = false
            error = it.message
        }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(directory.displayPath, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StorageRoot.entries.forEach { root ->
                        FilterChip(
                            selected = directory.root == root,
                            onClick = { directory = VPath(root) },
                            label = {
                                Text(
                                    when (root) {
                                        StorageRoot.UBUNTU_HOME -> "Home"
                                        StorageRoot.UBUNTU_ROOT -> "Root"
                                        StorageRoot.SHARED -> "SD"
                                        StorageRoot.APP -> "App"
                                    }
                                )
                            }
                        )
                    }
                }
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                if (truncated) {
                    Text(
                        text = "Showing first ${entries.size} of $totalEntries entries.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                LazyColumn {
                    directory.parent()?.let { parent ->
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surface)
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Folder, null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                TextButton(onClick = { directory = parent }) { Text("..") }
                            }
                        }
                    }
                    items(
                        entries,
                        key = { it.file.absolutePath }
                    ) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (item.isDirectory) Icons.Outlined.Folder else Icons.Outlined.InsertDriveFile,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            TextButton(onClick = {
                                if (item.isDirectory) directory = item.path else onPick(item.path)
                            }) {
                                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(strings.cancel))
            }
        }
    )
}

private fun currentWord(text: String, cursor: Int): String {
    var start = cursor.coerceIn(0, text.length)
    while (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] == '_')) {
        start--
    }
    return text.substring(start, cursor.coerceIn(0, text.length))
}

private fun EditorTab.suggestionPool(extra: Set<String>): Set<String> {
    val cached = suggestionCache
    if (cached != null) return cached + extra
    val found = Regex("[A-Za-z_][A-Za-z0-9_]{2,}")
        .findAll(text)
        .map { it.value }
        .toSet() + extra
    suggestionCache = found
    return found
}

private var EditorTab.suggestionCache: Set<String>?
    get() = suggestionCacheMap[this]
    set(value) {
        if (value == null) suggestionCacheMap.remove(this) else suggestionCacheMap[this] = value
    }

private val suggestionCacheMap = java.util.WeakHashMap<EditorTab, Set<String>>()

private fun findNext(text: String, query: String, from: Int): Int {
    if (query.isEmpty()) return -1
    if (from >= text.length) return text.indexOf(query, 0, ignoreCase = true)
    val direct = text.indexOf(query, from.coerceAtLeast(0), ignoreCase = true)
    return if (direct >= 0) direct else text.indexOf(query, 0, ignoreCase = true)
}

private fun lineOf(text: String, offset: Int): Int {
    var line = 1
    var index = 0
    val end = offset.coerceAtMost(text.length)
    while (index < end) {
        if (text[index] == '\n') line++
        index++
    }
    return line
}

private fun offsetOfLine(text: String, line: Int): Int {
    if (line <= 1) return 0
    var offset = 0
    var current = 1
    while (current < line) {
        val next = text.indexOf('\n', offset)
        if (next < 0) return text.length
        offset = next + 1
        current++
    }
    return offset
}
