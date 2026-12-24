package com.xaytag.app.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.xaytag.app.R
import com.xaytag.app.core.Attachment
import com.xaytag.app.core.FileKind
import com.xaytag.app.core.Note
import com.xaytag.app.data.Attachments
import com.xaytag.app.data.Recorder
import com.xaytag.app.data.Sound
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

fun clock(ms: Long): String = (ms.coerceAtLeast(0) / 1000).let { "%d:%02d".format(it / 60, it % 60) }

@Composable
fun preview(store: Attachments, a: Attachment, size: Int): State<Bitmap?> = produceState(store.cached(a, size), a, size) { value = store.picture(a, size) }

/** Menü hinter der Büroklammer. Fotos kommen über die Auswahl von Android, die App sieht den Rest der Galerie nie. */
@Composable
fun AttachMenu(model: NotesModel, open: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    var record by remember { mutableStateOf(false) }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { model.attach(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.attach(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { model.photoTaken(it) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) record = true else model.message = Message("Allow the microphone to record voice notes")
    }
    fun start(work: () -> Unit) {
        close()
        runCatching(work).onFailure { model.message = Message("No app available for this") }
    }
    DropdownMenu(open, close) {
        DropdownMenuItem({ Text("Photo or video") }, { start { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) } })
        DropdownMenuItem({ Text("Take photo") }, { start { camera.launch(model.newPhoto()) } })
        DropdownMenuItem({ Text("File") }, { start { files.launch(arrayOf("*/*")) } })
        DropdownMenuItem({ Text("Voice note") }, {
            start { if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record = true else mic.launch(Manifest.permission.RECORD_AUDIO) }
        })
        DropdownMenuItem({ Text("Drawing") }, { start { model.draw(null) } })
    }
    if (record) RecordDialog(model) { record = false }
}

@Composable
private fun RecordDialog(model: NotesModel, close: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val recorder = remember { Recorder(context) }
    var time by remember { mutableLongStateOf(0L) }
    var level by remember { mutableFloatStateOf(0f) }
    var ended by remember { mutableStateOf(false) }
    fun finish(keep: Boolean) {
        if (ended) return
        ended = true
        val file = recorder.stop()
        if (keep) model.recorded(file) else file?.delete()
        close()
    }
    DisposableEffect(Unit) {
        Sound.stop()
        view.keepScreenOn = true
        runCatching { recorder.start() }.onFailure {
            ended = true
            model.message = Message("The microphone can't be used right now")
            close()
        }
        onDispose {
            view.keepScreenOn = false
            finish(true)
        }
    }
    // Im Hintergrund bekommt die App keinen Ton mehr, deshalb lieber gleich speichern.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { finish(true) }
    LaunchedEffect(Unit) {
        while (true) {
            time = System.currentTimeMillis() - recorder.since
            level = maxOf(recorder.level, level * 0.7f)
            delay(80)
        }
    }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Recording") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(clock(time), Modifier.fillMaxWidth().padding(bottom = 16.dp), style = MaterialTheme.typography.displaySmall)
                LinearProgressIndicator({ level.coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton({ finish(true) }) { Text("Save") } },
        dismissButton = { TextButton({ finish(false) }) { Text("Discard") } },
    )
}

/** Anhänge unter dem Text: Bilder als Kacheln, alles andere als Zeile. */
@Composable
fun AttachmentList(model: NotesModel, note: Note) {
    if (note.files.isEmpty() && model.adding == 0) return
    val pictures = note.files.filter { it.kind == FileKind.IMAGE || it.kind == FileKind.VIDEO || it.kind == FileKind.DRAWING }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
        if (model.adding > 0) LinearProgressIndicator(Modifier.fillMaxWidth())
        pictures.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { a -> Tile(model, note, a, pictures, Modifier.weight(1f)) }
                if (row.size == 1 && pictures.size > 1) Spacer(Modifier.weight(1f))
            }
        }
        (note.files - pictures.toSet()).forEach { a -> if (a.kind == FileKind.AUDIO) AudioRow(model, note, a) else FileRow(model, note, a) }
    }
}

@Composable
private fun ItemMenu(model: NotesModel, note: Note, a: Attachment, open: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    DropdownMenu(open, close) {
        if (a.kind == FileKind.DRAWING) DropdownMenuItem({ Text("Edit drawing") }, { close(); model.draw(a) })
        DropdownMenuItem({ Text("Open with another app") }, { close(); if (!model.store.open(context, a)) model.message = Message("No app can open this file") })
        DropdownMenuItem({ Text("Share") }, { close(); context.startActivity(model.store.shareIntent(listOf(a), null, null)) })
        DropdownMenuItem({ Text("Remove") }, { close(); model.detach(note.id, a) })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(model: NotesModel, note: Note, a: Attachment, all: List<Attachment>, modifier: Modifier) {
    val context = LocalContext.current
    val image by preview(model.store, a, 900)
    var menu by remember { mutableStateOf(false) }
    Box(
        modifier.aspectRatio(if (all.size == 1) 1.33f else 1f).clip(RoundedCornerShape(14.dp)).background(if (a.kind == FileKind.DRAWING) Color.White else MaterialTheme.colorScheme.surfaceVariant)
            .semantics { contentDescription = a.name }
            .combinedClickable(
                onLongClickLabel = "Options", onLongClick = { menu = true },
                onClick = {
                    when (a.kind) {
                        FileKind.VIDEO -> if (!model.store.open(context, a)) model.message = Message("No app can open this file")
                        FileKind.DRAWING -> model.draw(a)
                        else -> model.view(all.filter { it.kind == FileKind.IMAGE }, a)
                    }
                },
            ),
        Alignment.Center,
    ) {
        image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (a.kind == FileKind.DRAWING) ContentScale.Fit else ContentScale.Crop) }
        if (a.kind == FileKind.VIDEO) Icon(Icons.Default.PlayArrow, "Video", Modifier.size(48.dp).background(Color(0x99000000), RoundedCornerShape(50)), tint = Color.White)
        Box(Modifier.align(Alignment.BottomEnd)) { ItemMenu(model, note, a, menu) { menu = false } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(model: NotesModel, note: Note, a: Attachment) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .combinedClickable(onLongClickLabel = "Options", onLongClick = { menu = true }) { if (!model.store.open(context, a)) model.message = Message("No app can open this file") }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.note), null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(remember(a) { Formatter.formatShortFileSize(context, model.store.file(a).length()) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box { ItemMenu(model, note, a, menu) { menu = false } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AudioRow(model: NotesModel, note: Note, a: Attachment) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val mine = Sound.current == a.file
    val length by produceState(0, a) {
        value = withContext(Dispatchers.IO) {
            runCatching { MediaMetadataRetriever().use { it.setDataSource(model.store.file(a).path); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toInt() } }.getOrNull() ?: 0
        }
    }
    var at by remember { mutableIntStateOf(0) }
    LaunchedEffect(mine) {
        at = 0
        while (mine) {
            at = Sound.position
            delay(150)
        }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .combinedClickable(onLongClickLabel = "Options", onLongClick = { menu = true }) { if (!Sound.toggle(context, model.store.file(a))) model.message = Message("This recording can't be played") }
            .padding(6.dp, 8.dp, 14.dp, 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ if (!Sound.toggle(context, model.store.file(a))) model.message = Message("This recording can't be played") }) {
            if (mine && Sound.playing) Icon(painterResource(R.drawable.pause), "Pause", tint = MaterialTheme.colorScheme.primary)
            else Icon(Icons.Default.PlayArrow, "Play", tint = MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.weight(1f)) {
            Text(a.name.substringBeforeLast('.'), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (mine && length > 0) Slider((at.toFloat() / length).coerceIn(0f, 1f), { Sound.seek((it * length).toInt()); at = (it * length).toInt() })
            Text(if (mine) "${clock(at.toLong())} / ${clock(length.toLong())}" else clock(length.toLong()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box { ItemMenu(model, note, a, menu) { menu = false } }
    }
}

/** Bilder groß ansehen, mit Zoom und Wischen. */
@Composable
fun PictureViewer(model: NotesModel, list: List<Attachment>, start: Int) {
    val context = LocalContext.current
    val pager = rememberPagerState(start) { list.size }
    val view = LocalView.current
    // Helle Symbole in den Systemleisten, solange der Hintergrund schwarz ist.
    DisposableEffect(Unit) {
        val bars = (context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        val status = bars?.isAppearanceLightStatusBars
        val navigation = bars?.isAppearanceLightNavigationBars
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            status?.let { bars.isAppearanceLightStatusBars = it }
            navigation?.let { bars.isAppearanceLightNavigationBars = it }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, key = { list[it].file }, pageSpacing = 16.dp) { ZoomPicture(model.store, list[it]) }
        Row(Modifier.fillMaxWidth().background(Color(0x99000000)).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ model.closeView() }) { Icon(Icons.Default.Close, "Close picture", tint = Color.White) }
            Text(list[pager.currentPage].name, Modifier.weight(1f).padding(horizontal = 8.dp), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ context.startActivity(model.store.shareIntent(listOf(list[pager.currentPage]), null, null)) }) { Icon(Icons.Default.Share, "Share picture", tint = Color.White) }
        }
        if (list.size > 1) Text("${pager.currentPage + 1} / ${list.size}", Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp), color = Color.White)
    }
}

@Composable
private fun ZoomPicture(store: Attachments, a: Attachment) {
    var failed by remember { mutableStateOf(false) }
    val image by produceState(store.cached(a, 3000), a) {
        value = store.picture(a, 3000)
        failed = value == null
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun zoomTo(target: Float, at: Offset, pan: Offset = Offset.Zero) {
        val new = target.coerceIn(1f, 8f)
        val c = at - Offset(size.width / 2f, size.height / 2f)
        val moved = (offset - c) * (new / scale) + c + pan
        val x = size.width * (new - 1) / 2
        val y = size.height * (new - 1) / 2
        scale = new
        offset = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
    }
    Box(
        Modifier.fillMaxSize().onSizeChanged { size = it }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoomTo(if (scale > 1.05f) 1f else 2.5f, it) }) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > 0 && (scale > 1.01f || fingers > 1)) {
                            val center = event.calculateCentroid(useCurrent = false)
                            if (center != Offset.Unspecified) zoomTo(scale * event.calculateZoom(), center, event.calculatePan())
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        Alignment.Center,
    ) {
        val shown = image
        if (shown != null) Image(
            shown.asImageBitmap(), a.name,
            Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
        ) else if (failed) Text("This picture can't be shown.", color = Color.White) else CircularProgressIndicator(color = Color.White)
    }
}
