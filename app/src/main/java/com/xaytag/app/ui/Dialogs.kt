package com.xaytag.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

@Composable
fun NameDialog(title: String, initial: String, action: String, note: String? = null, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    fun done() {
        if (value.text.isNotBlank()) {
            onDismiss()
            onDone(value.text.trim())
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value, { value = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, supportingText = note?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(::done) { Text(action) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, action: String, danger: Boolean = false, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = {
        TextButton({ onDismiss(); onConfirm() }) { Text(action, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) }
    },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)

/** Ordner wählen oder gleich einen neuen anlegen. */
@Composable
fun FolderDialog(folders: List<String>, onDismiss: () -> Unit, onNew: () -> Unit, onPick: (String) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Move to folder") },
    text = {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            item { FolderLine("No folder", 0) { onDismiss(); onPick("") } }
            items(folders, key = { it }) { f -> FolderLine(f.substringAfterLast('/'), f.count { it == '/' }) { onDismiss(); onPick(f) } }
        }
    },
    confirmButton = { TextButton({ onDismiss(); onNew() }) { Text("New folder") } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)

@Composable
private fun FolderLine(name: String, depth: Int, onClick: () -> Unit) =
    Text(name, Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = (depth * 18).dp, top = 13.dp, bottom = 13.dp))
