package com.xaytag.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.Stroke
import com.xaytag.app.core.isHit

private val COLORS = listOf(0xFF111827 to "Black", 0xFF1D5FE0 to "Blue", 0xFFD92D20 to "Red", 0xFF15803D to "Green", 0xFFEA8A00 to "Orange", 0xFF7C3AED to "Purple")
private val WIDTHS = listOf(4f to "Thin", 9f to "Medium", 22f to "Thick")

private fun Stroke.path() = Path().apply {
    moveTo(points[0], points[1])
    if (points.size == 2) lineTo(points[0] + 0.1f, points[1]) else for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
}

private fun DrawScope.line(path: Path, color: Int, width: Float) =
    drawPath(path, Color(color), style = androidx.compose.ui.graphics.drawscope.Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrawScreen(model: NotesModel) {
    var color by remember { mutableIntStateOf(COLORS[0].first.toInt()) }
    var width by remember { mutableStateOf(WIDTHS[1].first) }
    var eraser by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Drawing") },
                navigationIcon = { IconButton(model::closeDrawing) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(model::undoStroke, enabled = model.canUndoStroke) { Icon(painterResource(R.drawable.undo), "Undo") }
                    IconButton(model::redoStroke, enabled = model.canRedoStroke) { Icon(painterResource(R.drawable.redo), "Redo") }
                    TextButton(model::closeDrawing) { Text("Done") }
                },
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).navigationBarsPadding().padding(12.dp, 6.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    COLORS.forEach { (value, name) ->
                        val on = !eraser && color == value.toInt()
                        Box(
                            Modifier.size(44.dp).border(if (on) 3.dp else 0.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape).padding(6.dp)
                                .clip(CircleShape).background(Color(value.toInt())).clickable { color = value.toInt(); eraser = false }.semantics { contentDescription = name },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    WIDTHS.forEach { (value, name) -> FilterChip(!eraser && width == value, { width = value; eraser = false }, { Text(name) }) }
                    FilterChip(eraser, { eraser = !eraser }, { Text("Eraser") })
                }
            }
        },
    ) { insets ->
        BoxWithConstraints(Modifier.padding(insets).fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
            val shape = maxHeight / maxWidth
            LaunchedEffect(Unit) { model.sizeDrawing(1000f * shape) }
            val height = model.drawHeight
            if (height > 0) Paper(model, height, color, width, eraser, if (height / 1000f > shape) Modifier.fillMaxSize().aspectRatio(1000f / height, true) else Modifier.fillMaxWidth().aspectRatio(1000f / height))
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Paper(model: NotesModel, height: Float, color: Int, width: Float, eraser: Boolean, modifier: Modifier) {
    val strokes = model.strokes
    val paths = remember(strokes) { strokes.map { Triple(it.path(), it.color, it.width) } }
    var current by remember { mutableStateOf<List<Float>>(emptyList()) }
    val pen by rememberUpdatedState(color to width)
    val rub by rememberUpdatedState(eraser)
    // Wer einmal einen Stift benutzt, malt nicht mehr mit dem Handballen.
    var penOnly by remember { mutableStateOf(false) }
    Canvas(
        modifier.clipToBounds().background(Color.White).semantics { contentDescription = "Drawing area" }.pointerInput(height) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val stylus = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                if (stylus) penOnly = true else if (penOnly) return@awaitEachGesture
                val f = 1000f / size.width
                val erase = rub || down.type == PointerType.Eraser
                val points = ArrayList<Float>()
                var left = model.strokes
                fun reach(x: Float, y: Float) {
                    val px = (x * f).coerceIn(0f, 1000f)
                    val py = (y * f).coerceIn(0f, height)
                    if (erase) left = left.filterNot { it.isHit(px, py, 14f) }
                    else if (points.size < 2 || kotlin.math.hypot(points[points.size - 2] - px, points[points.size - 1] - py) > 1.2f) {
                        points += px
                        points += py
                    }
                }
                val before = model.strokes
                reach(down.position.x, down.position.y)
                down.consume()
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    change.historical.forEach { reach(it.position.x, it.position.y) }
                    reach(change.position.x, change.position.y)
                    change.consume()
                    if (erase) model.showStrokes(left) else current = points.toList()
                    if (!change.pressed) break
                }
                if (erase) model.erased(before, left) else model.addStroke(Stroke(points.toList(), pen.first, pen.second))
                current = emptyList()
            }
        },
    ) {
        val f = size.width / 1000f
        scale(f, f, androidx.compose.ui.geometry.Offset.Zero) {
            paths.forEach { (path, c, w) -> line(path, c, w) }
            if (current.size >= 2) line(Stroke(current, pen.first, pen.second).path(), pen.first, pen.second)
        }
    }
}
