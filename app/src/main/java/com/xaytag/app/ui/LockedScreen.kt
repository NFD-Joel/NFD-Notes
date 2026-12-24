package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.xaytag.app.R
import com.xaytag.app.core.Note
import kotlinx.coroutines.launch

/** Steht vor allem, was gesperrt ist, bis entsperrt wurde. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LockedScreen(model: NotesModel, note: Note) {
    // Fragt einmal von selbst. Nach einem Abbruch nur noch über den Knopf, sonst käme die Abfrage endlos wieder.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.askOnce(note.id) }
    Scaffold(topBar = { TopAppBar(title = {}, navigationIcon = { IconButton(model::leaveLocked) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }) }) { insets ->
        Column(Modifier.padding(insets).fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.lock), null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Text(note.publicTitle, Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Button({ model.asking = {} }, Modifier.padding(top = 24.dp)) { Text("Unlock") }
        }
    }
}

/** Gesperrter Eintrag in der Liste: nur Titel, Datum und Erinnerung. */
@Composable
fun LockedRow(note: Note, selected: Boolean, showFolder: Boolean, trash: Boolean, onClick: () -> Unit, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) colors.primary.copy(alpha = 0.16f).compositeOver(colors.surface) else colors.surfaceContainerLow, RoundedCornerShape(14.dp))
            .selectable(onClick, onSelect).padding(16.dp, 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.lock), "Locked", Modifier.size(24.dp), tint = colors.primary)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(note.publicTitle, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (note.pinned) Icon(painterResource(R.drawable.pin), "Pinned", Modifier.padding(start = 8.dp).size(16.dp), tint = colors.primary)
                if (selected) Icon(Icons.Default.CheckCircle, "Selected", Modifier.padding(start = 8.dp).size(20.dp), tint = colors.primary)
            }
            Text(
                listOfNotNull(if (trash) "Deleted ${ago(note.trashed ?: 0)}" else ago(note.modified), if (note.recording) "Recording" else null, note.folder.takeIf { showFolder && it.isNotEmpty() }).joinToString(" · "),
                Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = colors.outline,
            )
            if (!trash) ReminderLine(note, Modifier.padding(top = 4.dp))
        }
    }
}

/** [twice]: neues Passwort, zur Sicherheit zweimal. [onDone] liefert einen Fehler oder null. */
@Composable
fun PasswordDialog(title: String, note: String, action: String, twice: Boolean, onDismiss: () -> Unit, onDone: suspend (String) -> String?) {
    var one by remember { mutableStateOf("") }
    var two by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun done() {
        error = when {
            twice && one.length < 8 -> "Use at least 8 characters"
            twice && one != two -> "The two passwords are different"
            one.isEmpty() -> "Enter the password"
            else -> null
        }
        if (error != null || busy) return
        busy = true
        scope.launch {
            error = onDone(one)
            busy = false
            if (error == null) onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column {
                Text(note)
                val keys = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
                OutlinedTextField(one, { one = it }, Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = keys)
                if (twice) OutlinedTextField(two, { two = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text("Repeat password") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = keys)
                error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
                if (busy) Box(Modifier.fillMaxWidth().padding(top = 12.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
            }
        },
        confirmButton = { TextButton(::done, enabled = !busy) { Text(action) } },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text("Cancel") } },
    )
}
