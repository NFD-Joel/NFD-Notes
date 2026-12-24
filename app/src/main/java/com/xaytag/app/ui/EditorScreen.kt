package com.xaytag.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.Edit
import com.xaytag.app.core.LineKind
import com.xaytag.app.core.Look
import com.xaytag.app.core.MAX_STYLED
import com.xaytag.app.core.Note
import com.xaytag.app.core.Shown
import com.xaytag.app.core.checkboxAt
import com.xaytag.app.core.cursorMatters
import com.xaytag.app.core.indent
import com.xaytag.app.core.show
import com.xaytag.app.core.toggleCheckbox
import com.xaytag.app.core.toggleLines
import com.xaytag.app.core.toggleWrap

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(model: NotesModel) {
    val context = LocalContext.current
    val note = model.openId?.let { model.notes[it] } ?: return
    var menu by remember { mutableStateOf(false) }
    var move by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf(false) }
    val steps = model.steps
    val text = model.body.text
    val cursor = model.body.selection.let { if (it.collapsed && cursorMatters(text, it.start)) it.start else -1 }
    val shown = remember(text, cursor) { if (text.length > MAX_STYLED) null else show(text, cursor) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(note.folder.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
                navigationIcon = { IconButton(model::closeEditor) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    ReminderButton(model, note)
                    IconButton(model::undo, enabled = remember(steps) { model.history.canUndo }) { Icon(painterResource(R.drawable.undo), "Undo") }
                    IconButton(model::redo, enabled = remember(steps) { model.history.canRedo }) { Icon(painterResource(R.drawable.redo), "Redo") }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(if (note.pinned) "Unpin" else "Pin") }, { menu = false; model.pin(setOf(note.id)) })
                            DropdownMenuItem({ Text("Move to folder") }, { menu = false; move = true })
                            DropdownMenuItem({ Text(if (note.locked) "Remove lock" else "Lock") }, { menu = false; model.lock(setOf(note.id)) })
                            DropdownMenuItem({ Text("Share") }, { menu = false; model.saveNow(); model.notes[note.id]?.let { share(context, model.store, listOf(it)) } })
                            DropdownMenuItem({ Text("Delete") }, {
                                menu = false
                                model.closeEditor()
                                model.trash(setOf(note.id))
                            })
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.imePadding().navigationBarsPadding()) {
                RecordBar(model)
                Toolbar(model, shown) { link = true }
            }
        },
    ) { insets -> Fields(model, note, shown, Modifier.padding(insets)) }

    if (move) FolderDialog(model.notes.folders, { move = false }, { newFolder = true }) { model.move(setOf(note.id), it) }
    if (newFolder) NameDialog("New folder", "", "Create", "Use / for a subfolder, like Work/Ideas", { newFolder = false }) { model.move(setOf(note.id), com.xaytag.app.core.cleanFolder(it)) }
    val here = shown?.spans?.firstOrNull { Look.LINK in it.looks && model.body.selection.min >= it.a && model.body.selection.max <= it.d }
    if (link && here != null) NameDialog("Edit link", text.substring(here.c + 2, here.d - 1), "Save", onDismiss = { link = false }) { url ->
        model.apply { Edit(it.text.replaceRange(here.c + 2, here.d - 1, url.replace(" ", "%20").replace(")", "%29")), here.c) }
    } else if (link) NameDialog("Add link", "https://", "Add", onDismiss = { link = false }) { url ->
        model.apply { e ->
            val address = (if (Regex("^[a-z][a-z0-9+.-]*:").containsMatchIn(url)) url else "https://$url").replace(" ", "%20").replace(")", "%29")
            val text = e.text.substring(e.start, e.end).replace("\n", " ").ifBlank { address.removePrefix("https://").trimEnd('/') }
            val add = "[$text]($address)"
            Edit(e.text.replaceRange(e.start, e.end, add), e.start + add.length)
        }
    }
}

@Composable
private fun Fields(model: NotesModel, note: Note, shown: Shown?, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val body by rememberUpdatedState(model.body)
    LaunchedEffect(model.openId) { if (model.fresh) focus.requestFocus() }
    val text = model.body.text
    val seen by rememberUpdatedState(shown)
    val look = remember(shown, text, colors) {
        VisualTransformation { raw ->
            if (shown == null || raw.text != text) TransformedText(raw, OffsetMapping.Identity)
            else TransformedText(
                AnnotatedString(shown.visible, shown.styles.map { AnnotatedString.Range(style(it.look, colors.primary, colors.outline), shown.toVisible(it.start), shown.toVisible(it.end)) }.filter { it.start < it.end }),
                object : OffsetMapping {
                    override fun originalToTransformed(offset: Int) = shown.toVisible(offset)
                    override fun transformedToOriginal(offset: Int) = shown.toSource(offset)
                },
            )
        }
    }
    /** Kästchen unter dem Finger. */
    fun boxUnder(at: Offset): Int? {
        val l = layout ?: return null
        val s = seen ?: return null
        if (l.layoutInput.text.length != s.visible.length) return null
        val box = checkboxAt(body.text, s.toSource(l.getOffsetForPosition(at))) ?: return null
        val mark = l.getBoundingBox(s.toVisible((box - 3).coerceAtLeast(0)))
        return box.takeIf { at.x < mark.right + 28 && at.x > mark.left - 40 && at.y in mark.top - 12..mark.bottom + 12 }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val screen = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            BasicTextField(
                model.title, model::typeTitle, Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp).semantics { contentDescription = "Title" },
                textStyle = MaterialTheme.typography.headlineSmall.copy(color = colors.onSurface, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focus.requestFocus() }),
                decorationBox = { field ->
                    if (model.title.isEmpty()) Text("Title", style = MaterialTheme.typography.headlineSmall, color = colors.outline)
                    field()
                },
            )
            BasicTextField(
                model.body, model::type,
                Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Note" }.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val box = boxUnder(down.position) ?: return@awaitEachGesture
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                            if ((finger.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                            if (!finger.pressed) {
                                // Abhaken, ohne den Cursor zu setzen oder die Tastatur zu öffnen.
                                finger.consume()
                                if (box < body.text.length) model.apply { it.copy(text = toggleCheckbox(it.text, box)) }
                                break
                            }
                        }
                    }
                },
                textStyle = TextStyle(colors.onSurface, 17.sp, lineHeight = 26.sp),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                visualTransformation = look,
                onTextLayout = { layout = it },
                decorationBox = { field ->
                    if (model.body.text.isEmpty()) Text("Start writing", fontSize = 17.sp, lineHeight = 26.sp, color = colors.outline)
                    field()
                },
            )
            ReminderLine(note, Modifier.padding(top = 12.dp))
            AttachmentList(model, note)
            // Tippen unter dem Text schreibt am Ende weiter.
            Box(
                Modifier.fillMaxWidth().heightIn(min = screen / 2).clickable(remember { MutableInteractionSource() }, null) {
                    model.type(body.copy(selection = TextRange(body.text.length)))
                    focus.requestFocus()
                },
            )
        }
    }
}

private fun style(look: Look, accent: Color, faint: Color): SpanStyle = when (look) {
    Look.H1 -> SpanStyle(fontSize = 25.sp, fontWeight = FontWeight.Bold)
    Look.H2 -> SpanStyle(fontSize = 21.sp, fontWeight = FontWeight.Bold)
    Look.H3 -> SpanStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Look.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
    Look.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
    Look.STRIKE -> SpanStyle(textDecoration = TextDecoration.LineThrough)
    Look.CODE -> SpanStyle(fontFamily = FontFamily.Monospace, background = faint.copy(alpha = 0.14f))
    Look.LINK -> SpanStyle(color = accent, textDecoration = TextDecoration.Underline)
    Look.MARK -> SpanStyle(color = faint.copy(alpha = 0.55f), fontWeight = FontWeight.Normal)
    Look.DONE -> SpanStyle(color = faint, textDecoration = TextDecoration.LineThrough)
    Look.QUOTE -> SpanStyle(color = accent, fontStyle = FontStyle.Italic)
}

@Composable
private fun Toolbar(model: NotesModel, shown: Shown?, onLink: () -> Unit) {
    val context = LocalContext.current
    val at = model.body.selection
    val url = shown?.links?.firstOrNull { at.min >= it.first && at.max <= it.second }?.third
        ?.takeIf { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("mailto:") }
    val on = remember(shown, at) { shown?.spans?.filter { at.min >= it.b && at.max <= it.c || !at.collapsed && at.min == it.a && at.max == it.d }?.flatMap { it.looks }.orEmpty() }
    var attach by remember { mutableStateOf(false) }
    Surface(tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
            if (url != null) TextButton({
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { model.message = Message("No app can open this link") }
            }) { Text("Open link") }
            Box {
                IconButton({ attach = true }) { Icon(painterResource(R.drawable.attach), "Attach") }
                AttachMenu(model, attach) { attach = false }
            }
            IconButton({ model.apply { toggleLines(it, LineKind.CHECK) } }) { Icon(painterResource(R.drawable.checklist), "Checklist") }
            IconButton({ model.apply { toggleLines(it, LineKind.BULLET) } }) { Icon(painterResource(R.drawable.bullets), "Bullet list") }
            Letter("1.", "Numbered list") { model.apply { toggleLines(it, LineKind.NUMBER) } }
            Letter("H", "Heading") { model.apply { toggleLines(it, LineKind.HEADING) } }
            Letter("B", "Bold", SpanStyle(fontWeight = FontWeight.Black), Look.BOLD in on) { model.apply { toggleWrap(it, "**") } }
            Letter("I", "Italic", SpanStyle(fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif), Look.ITALIC in on) { model.apply { toggleWrap(it, "_") } }
            Letter("S", "Strikethrough", SpanStyle(textDecoration = TextDecoration.LineThrough), Look.STRIKE in on) { model.apply { toggleWrap(it, "~~") } }
            Letter("→", "Indent") { model.apply { indent(it, true) } }
            Letter("←", "Outdent") { model.apply { indent(it, false) } }
            Letter("❝", "Quote") { model.apply { toggleLines(it, LineKind.QUOTE) } }
            Letter("Link", "Add link", onClick = onLink)
        }
    }
}

@Composable
private fun Letter(text: String, label: String, style: SpanStyle = SpanStyle(), on: Boolean = false, onClick: () -> Unit) = TextButton(
    onClick, Modifier.semantics { contentDescription = label; if (on) selected = true },
    colors = ButtonDefaults.textButtonColors(if (on) MaterialTheme.colorScheme.primary else Color.Transparent),
) { Text(AnnotatedString(text, style), fontSize = 18.sp, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) }
