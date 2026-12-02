package dev.nightshell.terminal.ui.screens.files

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import dev.nightshell.resources.strings
import dev.nightshell.terminal.files.ConflictPolicy
import dev.nightshell.terminal.files.FileItem
import dev.nightshell.terminal.files.FileKind
import dev.nightshell.terminal.files.FileSort
import dev.nightshell.terminal.files.FileTypes
import dev.nightshell.terminal.files.Format
import dev.nightshell.terminal.files.IconKind
import dev.nightshell.terminal.files.IntelligentFileIconResolver
import dev.nightshell.terminal.files.ProjectDetector
import dev.nightshell.terminal.files.ResolvedIcon
import dev.nightshell.terminal.files.StorageRoot
import dev.nightshell.terminal.files.TrashStore
import dev.nightshell.terminal.files.VPath
import dev.nightshell.terminal.ui.routes.MainActivityRoutes
import dev.nightshell.terminal.ui.screens.editor.EditorTabs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FileManagerScreen(
    navController: NavController,
    viewModel: FileManagerViewModel = viewModel()
) {
    val context = LocalContext.current
    val resolver = remember { IntelligentFileIconResolver(context.assets) }
    val snackbarHostState = remember { SnackbarHostState() }
    val progress by viewModel.engine.progress.collectAsState()
    val history by viewModel.engine.history.collectAsState()
    val undoLabel = stringResource(strings.undo)

    var searchOpen by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var showRoots by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var createDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileItem?>(null) }
    var deleteTarget by remember { mutableStateOf<List<FileItem>>(emptyList()) }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { viewModel.refreshAccess() }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { viewModel.refreshAccess() }

    val requestStorageAccess: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                settingsLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            }
        } else {
            permissionLauncher.launch(
                arrayOf(
                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { resolver.warmUp() }
    }

    LaunchedEffect(viewModel.message) {
        val message = viewModel.message ?: return@LaunchedEffect
        val hasUndo = viewModel.engine.undoStack.value.isNotEmpty()
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (hasUndo) undoLabel else null,
            withDismissAction = true
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.undo()
        viewModel.clearMessage()
    }

    BackHandler {
        when {
            searchOpen -> {
                searchOpen = false
                viewModel.clearQuery()
            }
            viewModel.isSelecting -> viewModel.clearSelection()
            !viewModel.goUp() -> navController.popBackStack()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (viewModel.isSelecting) {
                SelectionBar(
                    count = viewModel.selection.size,
                    onClose = viewModel::clearSelection,
                    onCopy = { viewModel.copySelection(move = false) },
                    onCut = { viewModel.copySelection(move = true) },
                    onDelete = { deleteTarget = viewModel.selectedItems },
                    onShare = {
                        viewModel.selectedItems.firstOrNull()?.let { shareFile(context, it.file) }
                    }
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = rootLabel(viewModel.path.root),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = viewModel.path.displayPath,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            if (!viewModel.goUp()) navController.popBackStack()
                        }) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(strings.back)
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { searchOpen = !searchOpen }) {
                            Icon(Icons.Outlined.Search, contentDescription = stringResource(strings.search))
                        }
                        Box {
                            IconButton(onClick = { sortMenu = true }) {
                                Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = stringResource(strings.sort))
                            }
                            SortMenu(
                                expanded = sortMenu,
                                current = viewModel.sort,
                                onDismiss = { sortMenu = false },
                                onSelect = {
                                    sortMenu = false
                                    viewModel.updateSort(it)
                                }
                            )
                        }
                        Box {
                            IconButton(onClick = { moreMenu = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(strings.properties))
                            }
                            DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(strings.storage_shared)) },
                                    leadingIcon = { Icon(Icons.Outlined.Storage, null) },
                                    onClick = {
                                        moreMenu = false
                                        showRoots = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(strings.select_all)) },
                                    onClick = {
                                        moreMenu = false
                                        viewModel.selectAll()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (viewModel.showHidden) {
                                                stringResource(strings.hide_hidden)
                                            } else {
                                                stringResource(strings.show_hidden)
                                            }
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            if (viewModel.showHidden) {
                                                Icons.Outlined.VisibilityOff
                                            } else {
                                                Icons.Outlined.Visibility
                                            },
                                            null
                                        )
                                    },
                                    onClick = {
                                        moreMenu = false
                                        viewModel.updateShowHidden(!viewModel.showHidden)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(strings.refresh)) },
                                    leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                                    onClick = {
                                        moreMenu = false
                                        viewModel.refresh()
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(stringResource(strings.trash)) },
                                    leadingIcon = { Icon(Icons.Outlined.DeleteSweep, null) },
                                    onClick = {
                                        moreMenu = false
                                        viewModel.refreshTrash()
                                        showTrash = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(strings.history)) },
                                    leadingIcon = { Icon(Icons.Outlined.History, null) },
                                    onClick = {
                                        moreMenu = false
                                        showHistory = true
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
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { createDialog = true },
                icon = { Icon(Icons.Outlined.Add, null) },
                text = { Text(stringResource(strings.new_file)) }
            )
        },
        bottomBar = {
            Column {
                progress?.let { transfer ->
                    TransferCard(
                        percent = transfer.percent,
                        title = transfer.label,
                        current = transfer.currentName,
                        bytes = "${Format.bytes(transfer.doneBytes)} / ${Format.bytes(transfer.totalBytes)}",
                        speed = Format.speed(transfer.bytesPerSecond),
                        eta = Format.duration(transfer.etaSeconds),
                        paused = transfer.paused,
                        onPause = { if (transfer.paused) viewModel.engine.resume() else viewModel.engine.pause() },
                        onCancel = { viewModel.engine.cancel() }
                    )
                }
                viewModel.clipboard?.let { clipboard ->
                    ClipboardBar(
                        count = clipboard.files.size,
                        move = clipboard.move,
                        onPaste = viewModel::paste
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (searchOpen) {
                OutlinedTextField(
                    value = viewModel.query,
                    onValueChange = viewModel::updateQuery,
                    placeholder = { Text(stringResource(strings.search)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = {
                        if (viewModel.query.isNotEmpty()) {
                            IconButton(onClick = viewModel::clearQuery) {
                                Icon(Icons.Outlined.Close, null)
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            if (viewModel.path.root == StorageRoot.SHARED && !viewModel.hasSharedAccess) {
                PermissionCard(onGrant = requestStorageAccess)
            }

            Breadcrumbs(path = viewModel.path, onOpen = viewModel::open)

            Box(modifier = Modifier.weight(1f)) {
                when {
                    viewModel.loading && viewModel.items.isEmpty() -> LoadingState()
                    viewModel.error != null -> ErrorState(
                        message = viewModel.error.orEmpty(),
                        onRetry = viewModel::refresh
                    )
                    viewModel.visibleItems.isEmpty() -> EmptyState(
                        message = if (viewModel.searching) {
                            stringResource(strings.searching)
                        } else {
                            stringResource(strings.no_files)
                        }
                    )
                    else -> Column(modifier = Modifier.fillMaxSize()) {
                        if (viewModel.listingTruncated && viewModel.searchResults == null) {
                            Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                                Text(
                                    text = "Showing first ${viewModel.items.size} of " +
                                        "${viewModel.listingTotal} entries. Open a subfolder " +
                                        "or use search to narrow the list.",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                        }
                        LazyColumn(modifier = Modifier.weight(1f)) {
                            items(
                                items = viewModel.visibleItems,
                                key = { it.file.absolutePath }
                            ) { item ->
                                FileRow(
                                    item = item,
                                    selected = item.file.absolutePath in viewModel.selection,
                                    resolver = resolver,
                                    onClick = {
                                        if (viewModel.isSelecting) {
                                            viewModel.toggleSelection(item)
                                        } else {
                                            openItem(context, navController, viewModel, item)
                                        }
                                    },
                                    onLongClick = { viewModel.toggleSelection(item) },
                                    onInfo = { viewModel.showProperties(item) },
                                    onRename = { renameTarget = item },
                                    onShare = { shareFile(context, item.file) },
                                    onOpenWith = { openExternally(context, item.file, chooser = true) },
                                    onCopyPath = { copyPath(context, item.file.absolutePath) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (createDialog) {
        CreateDialog(
            onDismiss = { createDialog = false },
            onConfirm = { name, folder ->
                createDialog = false
                if (folder) viewModel.createFolder(name) else viewModel.createFile(name)
            }
        )
    }

    renameTarget?.let { item ->
        RenameDialog(
            current = item.name,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                renameTarget = null
                viewModel.rename(item, name)
            }
        )
    }

    if (deleteTarget.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { deleteTarget = emptyList() },
            title = { Text(stringResource(strings.delete_confirm)) },
            text = {
                Text("Move ${deleteTarget.size} item(s) to trash? You can restore them later.")
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteSelection()
                    deleteTarget = emptyList()
                }) {
                    Text(stringResource(strings.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = emptyList() }) {
                    Text(stringResource(strings.cancel))
                }
            }
        )
    }

    viewModel.conflict?.let { conflict ->
        AlertDialog(
            onDismissRequest = viewModel::cancelConflict,
            title = { Text(stringResource(strings.conflict_title)) },
            text = { Text("${conflict.destination.name} already exists in this folder.") },
            confirmButton = {
                TextButton(onClick = { viewModel.resolveConflict(ConflictPolicy.REPLACE) }) {
                    Text(stringResource(strings.replace))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { viewModel.resolveConflict(ConflictPolicy.SKIP) }) {
                        Text(stringResource(strings.skip))
                    }
                    TextButton(onClick = { viewModel.resolveConflict(ConflictPolicy.KEEP_BOTH) }) {
                        Text(stringResource(strings.keep_both))
                    }
                }
            }
        )
    }

    viewModel.properties?.let { item ->
        PropertiesDialog(item = item, onDismiss = viewModel::dismissProperties)
    }

    if (showRoots) {
        RootsDialog(
            roots = viewModel.roots,
            current = viewModel.path.root,
            onDismiss = { showRoots = false },
            onSelect = { root ->
                showRoots = false
                viewModel.openRoot(root)
            }
        )
    }

    if (showTrash) {
        TrashSheet(
            entries = viewModel.trashEntries,
            onDismiss = { showTrash = false },
            onRestore = viewModel::restoreFromTrash,
            onDelete = viewModel::deleteFromTrash,
            onEmpty = viewModel::emptyTrash
        )
    }

    if (showHistory) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text(stringResource(strings.history)) },
            text = {
                if (history.isEmpty()) {
                    Text("No transfers yet.")
                } else {
                    LazyColumn(modifier = Modifier.fillMaxHeight(0.5f)) {
                        items(history) { record ->
                            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                                Text(record.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "${record.detail} · ${Format.date(record.finishedAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (record.success) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistory = false }) {
                    Text(stringResource(strings.close))
                }
            }
        )
    }
}

private fun openItem(
    context: Context,
    navController: NavController,
    viewModel: FileManagerViewModel,
    item: FileItem
) {
    if (item.isDirectory) {
        viewModel.open(item.path)
        return
    }
    when (FileTypes.kind(item.file)) {
        FileKind.IMAGE -> {
            FileOpenTargets.image = item.path
            navController.navigate(MainActivityRoutes.ImageViewer.route)
        }
        FileKind.TEXT -> {
            EditorTabs.request(item.path)
            navController.navigate(MainActivityRoutes.Editor.route)
        }
        FileKind.BINARY, FileKind.APK, FileKind.ARCHIVE -> {
            FileOpenTargets.hex = item.path
            navController.navigate(MainActivityRoutes.HexViewer.route)
        }
        else -> openExternally(context, item.file, chooser = true)
    }
}

private fun openExternally(context: Context, file: java.io.File, chooser: Boolean) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, FileTypes.mimeType(file.name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(if (chooser) Intent.createChooser(intent, null) else intent)
    } catch (_: ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No app can open this file", android.widget.Toast.LENGTH_SHORT)
            .show()
    } catch (_: IllegalArgumentException) {
        android.widget.Toast.makeText(context, "This file cannot be shared", android.widget.Toast.LENGTH_SHORT)
            .show()
    }
}

private fun shareFile(context: Context, file: java.io.File) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = FileTypes.mimeType(file.name)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null))
    } catch (_: Exception) {
        android.widget.Toast.makeText(context, "This file cannot be shared", android.widget.Toast.LENGTH_SHORT)
            .show()
    }
}

private fun copyPath(context: Context, path: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("path", path))
    android.widget.Toast.makeText(context, "Path copied", android.widget.Toast.LENGTH_SHORT).show()
}

@Composable
private fun rootLabel(root: StorageRoot): String = when (root) {
    StorageRoot.UBUNTU_HOME -> stringResource(strings.storage_ubuntu_home)
    StorageRoot.UBUNTU_ROOT -> stringResource(strings.storage_ubuntu_root)
    StorageRoot.SHARED -> stringResource(strings.storage_shared)
    StorageRoot.APP -> stringResource(strings.storage_app)
}

@Composable
private fun Breadcrumbs(path: VPath, onOpen: (VPath) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = { onOpen(VPath(path.root)) }) {
            Text(
                text = rootLabel(path.root),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
        }
        path.segments.forEachIndexed { index, name ->
            Text(
                text = "/",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline
            )
            TextButton(onClick = { onOpen(VPath(path.root, path.segments.take(index + 1))) }) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    item: FileItem,
    selected: Boolean,
    resolver: IntelligentFileIconResolver,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onInfo: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onOpenWith: () -> Unit,
    onCopyPath: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val icon by produceState<ResolvedIcon?>(
        initialValue = null,
        item.file.absolutePath,
        item.lastModified,
        item.isDirectory
    ) {
        value = withContext(Dispatchers.IO) {
            val project = if (item.isDirectory) ProjectDetector.detect(item.file) else null
            resolver.resolve(item, project)
        }
    }
    val subtitle = buildString {
        if (item.isDirectory) {
            append(if (item.isSymlink) "Symlink folder" else "Folder")
        } else {
            append(Format.bytes(item.size))
        }
        append(" · ")
        append(Format.date(item.lastModified))
        if (!item.readable) append(" · no read access")
        if (!item.writable && !item.isDirectory) append(" · read only")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(30.dp), contentAlignment = Alignment.Center) {
            val resolved = icon
            if (resolved?.asset != null) {
                AsyncImage(
                    model = "file:///android_asset/${resolved.asset}",
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                Icon(
                    imageVector = fallbackIcon(
                        resolved?.kind ?: if (item.isDirectory) IconKind.FOLDER else IconKind.FILE
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selected) {
            Icon(
                Icons.Outlined.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(
                    Icons.Outlined.MoreVert,
                    contentDescription = stringResource(strings.properties),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(strings.properties)) },
                    onClick = {
                        menuOpen = false
                        onInfo()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(strings.rename)) },
                    onClick = {
                        menuOpen = false
                        onRename()
                    }
                )
                if (!item.isDirectory) {
                    DropdownMenuItem(
                        text = { Text(stringResource(strings.open_with)) },
                        onClick = {
                            menuOpen = false
                            onOpenWith()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(strings.share)) },
                        onClick = {
                            menuOpen = false
                            onShare()
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(strings.copy_path)) },
                    onClick = {
                        menuOpen = false
                        onCopyPath()
                    }
                )
            }
        }
    }
}

private fun fallbackIcon(kind: IconKind): ImageVector = when (kind) {
    IconKind.FOLDER -> Icons.Outlined.Folder
    IconKind.IMAGE -> Icons.Outlined.Image
    IconKind.CODE, IconKind.TEXT -> Icons.Outlined.Code
    IconKind.ARCHIVE -> Icons.Outlined.Archive
    IconKind.AUDIO -> Icons.Outlined.Audiotrack
    IconKind.VIDEO -> Icons.Outlined.Movie
    IconKind.PDF -> Icons.Outlined.PictureAsPdf
    IconKind.APK -> Icons.Outlined.Android
    IconKind.FONT -> Icons.Outlined.TextFields
    else -> Icons.Outlined.InsertDriveFile
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit
) {
    TopAppBar(
        title = { Text(stringResource(strings.items_selected, count)) },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(strings.cancel))
            }
        },
        actions = {
            IconButton(onClick = onCopy) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(strings.copy))
            }
            IconButton(onClick = onCut) {
                Icon(Icons.Outlined.ContentCut, contentDescription = stringResource(strings.cut))
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = stringResource(strings.delete))
            }
            IconButton(onClick = onShare) {
                Icon(Icons.Outlined.Share, contentDescription = stringResource(strings.share))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    )
}

@Composable
private fun SortMenu(
    expanded: Boolean,
    current: FileSort,
    onDismiss: () -> Unit,
    onSelect: (FileSort) -> Unit
) {
    val options = listOf(
        FileSort.NAME_ASC to "Name (A–Z)",
        FileSort.NAME_DESC to "Name (Z–A)",
        FileSort.DATE_DESC to "Newest first",
        FileSort.SIZE_DESC to "Largest first",
        FileSort.TYPE_ASC to "File type"
    )
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        options.forEach { (sort, label) ->
            DropdownMenuItem(
                text = { Text(label) },
                trailingIcon = {
                    if (sort == current) Icon(Icons.Outlined.Check, null, modifier = Modifier.size(18.dp))
                },
                onClick = { onSelect(sort) }
            )
        }
    }
}

@Composable
private fun TransferCard(
    percent: Int,
    title: String,
    current: String,
    bytes: String,
    speed: String,
    eta: String,
    paused: Boolean,
    onPause: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "$title $percent%",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (paused) "Paused" else speed,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = current.ifEmpty { bytes },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            LinearProgressIndicator(
                progress = { percent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "$bytes · ETA $eta",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onPause, modifier = Modifier.size(32.dp)) {
                    Icon(
                        if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                        contentDescription = if (paused) stringResource(strings.resume) else stringResource(strings.pause),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Outlined.Stop,
                        contentDescription = stringResource(strings.cancel_transfer),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ClipboardBar(count: Int, move: Boolean, onPaste: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.ContentPaste, null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "$count item(s) ${if (move) "cut" else "copied"}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onPaste) {
                Text(stringResource(strings.paste))
            }
        }
    }
}

@Composable
private fun PermissionCard(onGrant: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(strings.permission_needed),
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = onGrant) {
                Text(stringResource(strings.grant_access))
            }
        }
    }
}

@Composable
private fun LoadingState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.5f))
    }
}

@Composable
private fun EmptyState(message: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Outlined.Folder,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.outline
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            TextButton(onClick = onRetry) {
                Text(stringResource(strings.refresh))
            }
        }
    }
}

@Composable
private fun CreateDialog(onDismiss: () -> Unit, onConfirm: (String, Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (folder) stringResource(strings.new_folder) else stringResource(strings.new_file)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !folder,
                        onClick = { folder = false },
                        label = { Text(stringResource(strings.new_file)) }
                    )
                    FilterChip(
                        selected = folder,
                        onClick = { folder = true },
                        label = { Text(stringResource(strings.new_folder)) }
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(strings.name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name.trim(), folder) }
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
private fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(strings.rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(strings.name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && name != current,
                onClick = { onConfirm(name.trim()) }
            ) {
                Text(stringResource(strings.rename))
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
private fun PropertiesDialog(item: FileItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(strings.properties)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PropertyRow(stringResource(strings.name), item.name)
                PropertyRow(stringResource(strings.path), item.file.absolutePath)
                PropertyRow(stringResource(strings.size), Format.bytes(item.size))
                PropertyRow(stringResource(strings.modified), Format.date(item.lastModified))
                PropertyRow(
                    stringResource(strings.permissions),
                    buildString {
                        append(if (item.readable) "read " else "no-read ")
                        append(if (item.writable) "write" else "no-write")
                        if (item.isSymlink) append(" · symlink")
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                copyPath(context, item.file.absolutePath)
                onDismiss()
            }) {
                Text(stringResource(strings.copy_path))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(strings.close))
            }
        }
    )
}

@Composable
private fun PropertyRow(label: String, value: String) {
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
private fun RootsDialog(
    roots: List<dev.nightshell.terminal.files.RootInfo>,
    current: StorageRoot,
    onDismiss: () -> Unit,
    onSelect: (StorageRoot) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(strings.storage_shared)) },
        text = {
            Column {
                roots.forEach { info ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (info.root == current) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(info.root) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Storage, null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rootLabel(info.root), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = if (info.available) {
                                        "${Format.bytes(info.freeBytes)} free"
                                    } else {
                                        "Not available"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(strings.close))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrashSheet(
    entries: List<TrashStore.Entry>,
    onDismiss: () -> Unit,
    onRestore: (TrashStore.Entry) -> Unit,
    onDelete: (TrashStore.Entry) -> Unit,
    onEmpty: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.7f)
                .padding(horizontal = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(strings.trash),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                if (entries.isNotEmpty()) {
                    TextButton(onClick = onEmpty) {
                        Text(stringResource(strings.empty_trash), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (entries.isEmpty()) {
                Text(
                    text = stringResource(strings.trash_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(entries, key = { it.id }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${Format.bytes(entry.size)} · ${Format.date(entry.deletedAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { onRestore(entry) }) {
                                Text(stringResource(strings.restore))
                            }
                            IconButton(onClick = { onDelete(entry) }) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = stringResource(strings.delete),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
