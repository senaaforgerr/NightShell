package dev.nightshell.terminal.ui.screens.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.navigation.NavController
import coil.compose.AsyncImage
import dev.nightshell.resources.strings
import dev.nightshell.terminal.files.FileRepository
import dev.nightshell.terminal.files.FileSort
import dev.nightshell.terminal.files.FileTypes
import dev.nightshell.terminal.files.Format
import dev.nightshell.terminal.files.VPath
import dev.nightshell.terminal.ui.routes.MainActivityRoutes
import dev.nightshell.terminal.ui.screens.files.FileOpenTargets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageViewerScreen(navController: NavController) {
    val context = LocalContext.current
    val repository = remember { FileRepository(context) }
    val initial = remember { FileOpenTargets.image }

    var current by remember { mutableStateOf(initial) }
    var siblings by remember { mutableStateOf<List<VPath>>(emptyList()) }
    var index by remember { mutableStateOf(-1) }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var rotation by remember { mutableStateOf(0f) }
    var originalSize by remember { mutableStateOf(false) }
    var checkerboard by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<ImageInfo?>(null) }
    var showInfo by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var container by remember { mutableStateOf(IntSize.Zero) }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(1f, 8f)
        scale = newScale
        val imageWidth = info?.width?.takeIf { it > 0 }?.toFloat() ?: 0f
        val imageHeight = info?.height?.takeIf { it > 0 }?.toFloat() ?: 0f
        val maxX = if (originalSize) {
            max(0f, imageWidth * newScale - container.width) / 2f
        } else {
            max(0f, container.width * (newScale - 1f)) / 2f
        }
        val maxY = if (originalSize) {
            max(0f, imageHeight * newScale - container.height) / 2f
        } else {
            max(0f, container.height * (newScale - 1f)) / 2f
        }
        offset = Offset(
            (offset.x + panChange.x).coerceIn(-maxX, maxX),
            (offset.y + panChange.y).coerceIn(-maxY, maxY)
        )
    }

    LaunchedEffect(initial) {
        val target = initial ?: return@LaunchedEffect
        val parent = target.parent()
        val list = withContext(Dispatchers.IO) {
            if (parent == null) {
                listOf(target)
            } else {
                runCatching {
                    val listing = repository.scan(
                        parent,
                        false,
                        FileSort.NAME_ASC,
                        keep = { name, isDirectory ->
                            !isDirectory && FileTypes.extensionOf(name) in FileTypes.imageExtensions
                        }
                    )
                    val paths = listing.items.map { it.path }.toMutableList()
                    if (target !in paths) paths.add(0, target)
                    paths
                }.getOrDefault(listOf(target))
            }
        }
        siblings = if (list.isEmpty()) listOf(target) else list
        index = siblings.indexOfFirst { it == target }.let { if (it < 0) 0 else it }
    }

    LaunchedEffect(current) {
        scale = 1f
        offset = Offset.Zero
        rotation = 0f
        originalSize = false
        failed = false
        info = null
        val target = current ?: return@LaunchedEffect
        loading = true
        info = withContext(Dispatchers.IO) {
            runCatching { readImageInfo(target.file(context)) }.getOrNull()
        }
    }

    BackHandler { navController.popBackStack() }

    val move: (Int) -> Unit = move@{ delta ->
        val next = index + delta
        if (next !in siblings.indices) return@move
        index = next
        current = siblings[next]
        FileOpenTargets.image = current
    }

    val fit: () -> Unit = {
        scale = 1f
        offset = Offset.Zero
        originalSize = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = current?.let { it.file(context).name }
                                ?: stringResource(strings.image_viewer),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (current != null) {
                            Text(
                                text = buildString {
                                    val image = info
                                    if (image != null && image.width > 0 && image.height > 0) {
                                        append("${image.width} × ${image.height}")
                                        append(" · ")
                                    }
                                    append(Format.bytes(current?.file(context)?.length() ?: 0L))
                                    append(" · ")
                                    append("${index + 1}/${siblings.size.coerceAtLeast(1)}")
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
                        onClick = { showInfo = true },
                        enabled = current != null && info != null
                    ) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = stringResource(strings.image_info)
                        )
                    }
                    IconButton(
                        onClick = { current?.let { shareImage(context, it.file(context)) } },
                        enabled = current != null
                    ) {
                        Icon(
                            Icons.Outlined.Share,
                            contentDescription = stringResource(strings.share)
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.copy_path)) },
                                enabled = current != null,
                                onClick = {
                                    menuOpen = false
                                    current?.let { copyPath(context, it.file(context).absolutePath) }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (checkerboard) "Dark background" else "Checkerboard") },
                                onClick = {
                                    menuOpen = false
                                    checkerboard = !checkerboard
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Open in hex viewer") },
                                enabled = current != null,
                                onClick = {
                                    menuOpen = false
                                    current?.let {
                                        FileOpenTargets.hex = it
                                        navController.navigate(MainActivityRoutes.HexViewer.route)
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(strings.properties)) },
                                enabled = current != null,
                                onClick = {
                                    menuOpen = false
                                    showInfo = true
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
            if (current != null) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { move(-1) },
                            enabled = index > 0
                        ) {
                            Text(stringResource(strings.previous))
                        }
                        TextButton(onClick = fit) {
                            Text(stringResource(strings.zoom_fit))
                        }
                        TextButton(onClick = {
                            originalSize = true
                            scale = 1f
                            offset = Offset.Zero
                        }) {
                            Text(stringResource(strings.zoom_original))
                        }
                        TextButton(onClick = { rotation = (rotation + 90f) % 360f }) {
                            Text(stringResource(strings.rotate))
                        }
                        TextButton(
                            onClick = { move(1) },
                            enabled = index >= 0 && index < siblings.lastIndex
                        ) {
                            Text(stringResource(strings.next))
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF0E0E0E))
                .clipToBounds()
                .onSizeChanged { container = it }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1f || originalSize) {
                                fit()
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
                .transformable(transformState),
            contentAlignment = Alignment.Center
        ) {
            if (checkerboard) {
                Checkerboard(modifier = Modifier.fillMaxSize())
            }
            when {
                current == null -> EmptyViewer(
                    onOpenFiles = { navController.navigate(MainActivityRoutes.FileManager.route) }
                )
                failed -> UnsupportedViewer(
                    onOpenHex = {
                        current?.let {
                            FileOpenTargets.hex = it
                            navController.navigate(MainActivityRoutes.HexViewer.route)
                        }
                    },
                    onShare = { current?.let { shareImage(context, it.file(context)) } }
                )
                else -> {
                    val file = current?.file(context)
                    if (file != null) {
                        AsyncImage(
                            model = file,
                            contentDescription = current?.displayPath,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y,
                                    rotationZ = rotation
                                ),
                            contentScale = if (originalSize) ContentScale.None else ContentScale.Fit,
                            onLoading = { loading = true },
                            onSuccess = {
                                loading = false
                                failed = false
                            },
                            onError = {
                                loading = false
                                failed = true
                            }
                        )
                    }
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(36.dp))
                    }
                }
            }
        }
    }

    if (showInfo) {
        val image = info
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(stringResource(strings.image_info)) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    InfoRow(stringResource(strings.name), current?.file(context)?.name ?: "-")
                    InfoRow(stringResource(strings.path), current?.file(context)?.absolutePath ?: "-")
                    InfoRow(
                        stringResource(strings.size),
                        Format.bytes(current?.file(context)?.length() ?: 0L)
                    )
                    InfoRow(stringResource(strings.modified), Format.date(current?.file(context)?.lastModified() ?: 0L))
                    InfoRow(
                        "Dimensions",
                        if (image != null && image.width > 0 && image.height > 0) {
                            "${image.width} × ${image.height}"
                        } else {
                            "Unknown"
                        }
                    )
                    InfoRow("MIME", image?.mime ?: FileTypes.mimeType(current?.file(context)?.name ?: ""))
                    image?.exif?.forEach { (label, value) ->
                        InfoRow(label, value)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfo = false }) {
                    Text(stringResource(strings.close))
                }
            }
        )
    }
}

@Composable
private fun Checkerboard(modifier: Modifier = Modifier) {
    val light = Color(0xFF2B2B2B)
    val dark = Color(0xFF1C1C1C)
    Canvas(modifier = modifier) {
        val cell = 24.dp.toPx()
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = 0f
            var column = 0
            while (x < size.width) {
                drawRect(
                    color = if ((row + column) % 2 == 0) light else dark,
                    topLeft = Offset(x, y),
                    size = Size(cell, cell)
                )
                x += cell
                column++
            }
            y += cell
            row++
        }
    }
}

@Composable
private fun EmptyViewer(onOpenFiles: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(strings.no_image_selected),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        TextButton(onClick = onOpenFiles) {
            Text(stringResource(strings.open_file))
        }
    }
}

@Composable
private fun UnsupportedViewer(onOpenHex: () -> Unit, onShare: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(24.dp)
    ) {
        Text(
            text = "This image cannot be previewed on this device.",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        Text(
            text = "The format may need a decoder that is not available. The bytes are still readable in the hex viewer.",
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFBDBDBD),
            modifier = Modifier.padding(top = 8.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onOpenHex) {
                Text("Open in hex")
            }
            TextButton(onClick = onShare) {
                Text(stringResource(strings.share))
            }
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
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}

private data class ImageInfo(
    val width: Int,
    val height: Int,
    val mime: String,
    val exif: List<Pair<String, String>>
)

private fun readImageInfo(file: File): ImageInfo {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }
    val exif = mutableListOf<Pair<String, String>>()
    runCatching {
        val reader = ExifInterface(file.absolutePath)
        fun add(label: String, tag: String) {
            reader.getAttribute(tag)?.takeIf { it.isNotBlank() }?.let { exif += label to it }
        }
        add("Camera make", ExifInterface.TAG_MAKE)
        add("Camera model", ExifInterface.TAG_MODEL)
        add("Taken", ExifInterface.TAG_DATETIME_ORIGINAL)
        add("Exposure", ExifInterface.TAG_EXPOSURE_TIME)
        add("Aperture", ExifInterface.TAG_F_NUMBER)
        add("ISO", ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
        add("Focal length", ExifInterface.TAG_FOCAL_LENGTH)
        add("Orientation", ExifInterface.TAG_ORIENTATION)
        reader.latLong?.let {
            exif += "GPS" to String.format(Locale.US, "%.6f, %.6f", it[0], it[1])
        }
    }
    return ImageInfo(
        width = options.outWidth,
        height = options.outHeight,
        mime = FileTypes.mimeType(file.name),
        exif = exif
    )
}

private fun shareImage(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = FileTypes.mimeType(file.name)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }.onFailure {
        Toast.makeText(context, "Cannot share this file", Toast.LENGTH_SHORT).show()
    }
}

private fun copyPath(context: Context, path: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("path", path))
    Toast.makeText(context, "Path copied", Toast.LENGTH_SHORT).show()
}
