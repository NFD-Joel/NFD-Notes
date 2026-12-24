package com.xaytag.app.ui

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import com.xaytag.app.Accents
import com.xaytag.app.LocalAccents
import com.xaytag.app.core.COLORS
import com.xaytag.app.core.highlight
import com.xaytag.app.core.markerColor
import com.xaytag.app.core.parseChecks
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val paper = if (model.asList) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surfaceContainerLowest
    var attach by remember { mutableStateOf(false) }
    var paint by remember { mutableStateOf(false) }
    // Beim Schreiben stehen unten die Formate, sonst die Aktionen für die ganze Notiz.
    var inText by remember { mutableStateOf(false) }
    val hardware = LocalConfiguration.current.let { it.keyboard != Configuration.KEYBOARD_NOKEYS && it.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO }
    val writing = WindowInsets.isImeVisible || inText && (hardware || !model.body.selection.collapsed)
    val acting = if (model.asList) !WindowInsets.isImeVisible else !writing
    Scaffold(
        containerColor = paper,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(paper),
                title = { Text(note.folder.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
                navigationIcon = { IconButton(model::closeEditor) { Icon(painterResource(R.drawable.back), "Back") } },
                actions = {
                    ReminderButton(model, note)
                    IconButton(model::undo, enabled = remember(steps) { model.history.canUndo }) { Icon(painterResource(R.drawable.undo), "Undo") }
                    IconButton(model::redo, enabled = remember(steps) { model.history.canRedo }) { Icon(painterResource(R.drawable.redo), "Redo") }
                    Box {
                        IconButton({ menu = true }) { Icon(painterResource(R.drawable.more), "More") }
                        DropdownMenu(menu, { menu = false }) {
                            if (model.asList && model.checks.any { it.check.done }) DropdownMenuItem({ Text("Delete done items") }, { menu = false; model.removeDone() })
                            if (model.asList) DropdownMenuItem({ Text("Show as text") }, { menu = false; model.showAsList(false) })
                            else if (remember(text) { parseChecks(text) != null }) DropdownMenuItem({ Text("Show as checklist") }, { menu = false; model.showAsList(true) })
                            DropdownMenuItem({ Text(if (note.locked) "Remove lock" else "Lock") }, { menu = false; model.lock(setOf(note.id)) })
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.imePadding()) {
                RecordBar(model, if (acting) Modifier else Modifier.navigationBarsPadding())
                // Hängt an beiden Leisten, aber nur einmal: Beim Wechsel der Leiste ginge sonst das ausgesuchte Foto verloren.
                Box(Modifier.padding(start = 12.dp)) { AttachMenu(model, attach) { attach = false } }
                if (acting) Actions {
                    Action(R.drawable.attach, "Attach") { attach = true }
                    Action(R.drawable.pin, if (note.pinned) "Unpin" else "Pin") { model.pin(setOf(note.id)) }
                    if (model.notes.accents) Action(R.drawable.color, "Color") { paint = true }
                    Action(R.drawable.folder, "Move") { move = true }
                    Action(R.drawable.share, "Share") { model.saveNow(); model.notes[note.id]?.let { share(context, model.store, listOf(it)) } }
                    Action(R.drawable.trash, "Delete") { model.closeEditor(); model.trash(setOf(note.id)) }
                } else if (!model.asList) Column(Modifier.navigationBarsPadding()) { Toolbar(model, shown, { attach = true }) { link = true } }
            }
        },
    ) { insets ->
        if (model.asList) ChecklistBody(model, note, Modifier.padding(insets)) else Fields(model, note, shown, Modifier.padding(insets)) { inText = it }
    }
    if (paint) ColorDialog(note.color, { paint = false }) { model.paint(setOf(note.id), it) }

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
private fun Fields(model: NotesModel, note: Note, shown: Shown?, modifier: Modifier, onFocus: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val body by rememberUpdatedState(model.body)
    LaunchedEffect(model.openId) { if (model.fresh) focus.requestFocus() }
    val text = model.body.text
    val checkMark = painterResource(R.drawable.check)
    val seen by rememberUpdatedState(shown)
    val look = rememberLook(text, shown)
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
            TitleField(model, Modifier) { focus.requestFocus() }
            if (note.remind != null) ReminderLine(note, Modifier.padding(bottom = 12.dp))
            BasicTextField(
                model.body, model::type,
                Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { onFocus(it.isFocused) }.semantics { contentDescription = "Note" }.drawBehind {
                    // Gezeichnete Kästchen statt der Zeichen ☐ und ☑, die nur ihren Platz freihalten.
                    val l = layout ?: return@drawBehind
                    val s = seen ?: return@drawBehind
                    if (l.layoutInput.text.length != s.visible.length) return@drawBehind
                    val side = 20.dp.toPx()
                    val round = CornerRadius(7.dp.toPx())
                    s.boxes.forEach { (at, done) ->
                        val r = l.getBoundingBox(s.toVisible(at))
                        // Mitte der Großbuchstaben, damit Kästchen und Text auf einer Höhe sind.
                        val top = Offset(r.left + 1.dp.toPx(), l.getLineBaseline(l.getLineForOffset(s.toVisible(at))) - 6.sp.toPx() - side / 2)
                        if (done) {
                            drawRoundRect(colors.primaryContainer, top, Size(side, side), round)
                            translate(top.x + side * 0.14f, top.y + side * 0.14f) { with(checkMark) { draw(Size(side * 0.72f, side * 0.72f), colorFilter = ColorFilter.tint(colors.onPrimaryContainer)) } }
                        } else {
                            val w = 2.dp.toPx()
                            drawRoundRect(colors.outline, top + Offset(w / 2, w / 2), Size(side - w, side - w), round, Stroke(w))
                        }
                    }
                }.pointerInput(Unit) {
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
                textStyle = MaterialTheme.typography.bodyLarge.copy(colors.onSurface, 17.sp, lineHeight = 28.sp),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                visualTransformation = look,
                onTextLayout = { layout = it },
                decorationBox = { field ->
                    if (model.body.text.isEmpty()) Text("Start writing", fontSize = 17.sp, lineHeight = 28.sp, color = colors.outline)
                    field()
                },
            )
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

@Composable
fun TitleField(model: NotesModel, modifier: Modifier, onNext: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.headlineMedium
    BasicTextField(
        model.title, model::typeTitle, modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp).semantics { contentDescription = "Title" },
        textStyle = style.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next), keyboardActions = KeyboardActions(onNext = { onNext() }),
        decorationBox = { field ->
            if (model.title.isEmpty()) Text("Title", style = style, color = colors.outline)
            field()
        },
    )
}

/** Zeigt [text] ohne die Formatzeichen. */
@Composable
fun rememberLook(text: String, shown: Shown?): VisualTransformation {
    val colors = MaterialTheme.colorScheme
    val accents = LocalAccents.current
    return remember(shown, text, colors) {
        VisualTransformation { raw ->
            if (shown == null || raw.text != text) TransformedText(raw, OffsetMapping.Identity)
            else TransformedText(
                AnnotatedString(shown.visible, shown.styles.map { AnnotatedString.Range(style(it.look, colors.primary, colors.outline, accents), shown.toVisible(it.start), shown.toVisible(it.end)) }.filter { it.start < it.end }),
                object : OffsetMapping {
                    override fun originalToTransformed(offset: Int) = shown.toVisible(offset)
                    override fun transformedToOriginal(offset: Int) = shown.toSource(offset)
                },
            )
        }
    }
}

private fun style(look: Look, accent: Color, faint: Color, accents: Accents): SpanStyle = when (look) {
    Look.BOX -> SpanStyle(color = Color.Transparent)
    Look.YELLOW, Look.ORANGE, Look.RED, Look.GREEN, Look.TEAL, Look.VIOLET -> SpanStyle(background = accents.fill(markerColor(listOf(look))!!)!!)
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
private fun Toolbar(model: NotesModel, shown: Shown?, onAttach: () -> Unit, onLink: () -> Unit) {
    val context = LocalContext.current
    val at = model.body.selection
    val url = shown?.links?.firstOrNull { at.min >= it.first && at.max <= it.second }?.third
        ?.takeIf { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("mailto:") }
    val on = remember(shown, at) { shown?.spans?.filter { at.min >= it.b && at.max <= it.c || !at.collapsed && at.min == it.a && at.max == it.d }?.flatMap { it.looks }.orEmpty() }
    var marking by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(12.dp, 4.dp, 12.dp, 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (marking) {
            val now = markerColor(on)
            fun mark(c: String?) {
                val before = model.body.text
                model.apply { highlight(it, c) }
                if (c != null && model.body.text == before && now != c) model.message = Message("Select the text you want to mark")
            }
            Row(Modifier.padding(bottom = 8.dp).background(colors.surfaceContainerHigh, RoundedCornerShape(20.dp)).padding(6.dp, 4.dp)) {
                COLORS.forEach { c -> Swatch(c, "Mark ${c}", c == now) { mark(c) } }
                IconButton({ mark(null) }) { Icon(painterResource(R.drawable.close), "Remove mark") }
            }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainerHigh).horizontalScroll(rememberScrollState()).padding(6.dp)) {
            if (url != null) TextButton({
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { model.message = Message("No app can open this link") }
            }) { Text("Open link") }
            IconButton(onAttach) { Icon(painterResource(R.drawable.attach), "Attach") }
            IconButton({ if (model.body.text.isBlank()) model.startChecks() else model.apply { toggleLines(it, LineKind.CHECK) } }) { Icon(painterResource(R.drawable.checklist), "Checklist") }
            IconButton({ model.apply { toggleLines(it, LineKind.BULLET) } }) { Icon(painterResource(R.drawable.bullets), "Bullet list") }
            Letter("1.", "Numbered list") { model.apply { toggleLines(it, LineKind.NUMBER) } }
            Letter("H", "Heading") { model.apply { toggleLines(it, LineKind.HEADING) } }
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(if (marking) colors.primaryContainer else Color.Transparent).clickable { marking = !marking }, Alignment.Center) {
                Icon(painterResource(R.drawable.marker), "Text marker", tint = if (marking) colors.onPrimaryContainer else colors.onSurface)
            }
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
    colors = ButtonDefaults.textButtonColors(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent), shape = RoundedCornerShape(14.dp),
) { Text(AnnotatedString(text, style), fontSize = 18.sp, color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface) }
