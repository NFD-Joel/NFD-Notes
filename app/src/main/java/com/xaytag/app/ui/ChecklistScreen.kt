package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.Check
import com.xaytag.app.core.Note
import com.xaytag.app.core.show

/** Eine Zeile der Liste mit einer Nummer, die beim Umsortieren gleich bleibt. */
data class CheckRow(val id: Int, val check: Check)

/** Checkliste: Offenes oben, Erledigtes darunter. Gespeichert wird dieselbe Markdown-Liste wie immer. */
@Composable
fun ChecklistBody(model: NotesModel, note: Note, modifier: Modifier) {
    val rows = model.checks
    val open = rows.filter { !it.check.done }
    val done = rows.filter { it.check.done }
    val colors = MaterialTheme.colorScheme
    val card = colors.surfaceContainerLow
    fun shape(first: Boolean, last: Boolean): Shape = RoundedCornerShape(if (first) 18.dp else 0.dp, if (first) 18.dp else 0.dp, if (last) 18.dp else 0.dp, if (last) 18.dp else 0.dp)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 40.dp)) {
        item(key = "title") {
            Column(Modifier.padding(4.dp, 0.dp, 4.dp, 16.dp)) {
                TitleField(model, Modifier) { model.focusCheck = open.firstOrNull()?.id }
                ReminderLine(note, Modifier.padding(bottom = 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Bar(if (rows.isEmpty()) 0f else done.size.toFloat() / rows.size, Modifier.weight(1f))
                    Text("${done.size} of ${rows.size}", Modifier.padding(start = 14.dp), color = colors.primary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        items(open, key = { it.id }, contentType = { "open" }) { row ->
            Column(Modifier.animateItem().background(card, shape(row == open.first(), false))) {
                Line(model, row)
                HorizontalDivider(Modifier.padding(start = 56.dp), color = colors.outlineVariant)
            }
        }
        item(key = "add") {
            Row(
                Modifier.animateItem().fillMaxWidth().clip(shape(open.isEmpty(), true)).background(card).clickable { model.addCheck() }.padding(16.dp).semantics { contentDescription = "Add item" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.plus), null, Modifier.size(26.dp), tint = colors.primary)
                Text("Add item", Modifier.padding(start = 14.dp), color = colors.primary, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (done.isNotEmpty()) {
            item(key = "done") {
                Row(Modifier.animateItem().fillMaxWidth().padding(4.dp, 10.dp, 0.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Done", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
                    TextButton(model::uncheckAll) { Text("Uncheck all") }
                }
            }
            items(done, key = { it.id }, contentType = { "done" }) { row ->
                Column(Modifier.animateItem().background(colors.surfaceContainerHighest.copy(alpha = 0.7f), shape(row == done.first(), row == done.last()))) { Line(model, row) }
            }
        }
        item(key = "files") { AttachmentList(model, note) }
    }
}

@Composable
private fun Line(model: NotesModel, row: CheckRow) {
    val colors = MaterialTheme.colorScheme
    val check = row.check
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var value by remember { mutableStateOf(TextFieldValue(check.text, TextRange(check.text.length))) }
    // Rückgängig oder eine andere Änderung von außen.
    if (value.text != check.text) value = TextFieldValue(check.text, TextRange(check.text.length))
    LaunchedEffect(model.focusCheck) {
        if (model.focusCheck == row.id) {
            focus.requestFocus()
            model.focusCheck = null
        }
    }
    fun split() {
        val at = value.selection.min
        model.splitCheck(row.id, value.text.substring(0, at).trimEnd(), value.text.substring(value.selection.max).trimStart())
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = (check.indent.length * 10).coerceAtMost(80).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(56.dp, 54.dp).clickable { model.toggleCheck(row.id) }.semantics { contentDescription = (if (check.done) "Uncheck " else "Check ") + check.text }, Alignment.Center,
        ) { CheckBox(check.done) }
        val shown = remember(value.text) { show(value.text) }
        val style = MaterialTheme.typography.bodyLarge.copy(
            fontSize = 17.sp, color = if (check.done) colors.onSurfaceVariant else colors.onSurface, textDecoration = if (check.done) TextDecoration.LineThrough else null,
        )
        BasicTextField(
            value,
            { new ->
                if ('\n' in new.text) {
                    value = new
                    model.pasteChecks(row.id, new.text)
                } else {
                    val out = model.typedIn(value, new)
                    value = out
                    model.editCheck(row.id, out.text)
                }
            },
            Modifier.weight(1f).padding(vertical = 14.dp).focusRequester(focus).onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent {
                if (it.key == Key.Backspace && it.type == KeyEventType.KeyDown && value.text.isEmpty()) {
                    model.removeCheck(row.id)
                    true
                } else false
            }.semantics { contentDescription = "Item" },
            textStyle = style, cursorBrush = SolidColor(colors.primary), visualTransformation = rememberLook(value.text, shown),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next), keyboardActions = KeyboardActions(onNext = { split() }),
        )
        if (focused) IconButton({ model.removeCheck(row.id) }) { Icon(painterResource(R.drawable.close), "Delete item", Modifier.size(20.dp), tint = colors.onSurfaceVariant) }
        else Spacer(Modifier.width(16.dp))
    }
}
