package com.xaytag.app.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.BuildConfig

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(model: NotesModel) {
    val notes = model.notes
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) notes.chooseBackup(it) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) model.importFolder(it) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) model.importFiles(it) }
    var stop by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf(false) }
    var noPassword by remember { mutableStateOf(false) }
    var days by remember { mutableStateOf(false) }
    fun open(launch: () -> Unit) = try {
        launch()
    } catch (_: ActivityNotFoundException) {
        model.message = Message("Android's file picker is not available")
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Settings") },
            navigationIcon = { IconButton(model::back) { Icon(painterResource(R.drawable.back), "Back") } },
        )
    }) { insets ->
        LazyColumn(Modifier.padding(insets).fillMaxSize()) {
            if (model.importing || notes.backingUp) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item { Header("Appearance") }
            item {
                ListItem(
                    { Text("Color accents") }, Modifier.toggleable(notes.accents, role = Role.Switch, onValueChange = notes::showAccents),
                    supportingContent = { Text("Small colored squares in the lists. Turn off to keep everything grey. Marked text stays marked.") }, trailingContent = { Switch(notes.accents, null) },
                )
            }
            item {
                val icon = rememberAppIcon("com.xaytag.app.MainActivity", "com.xaytag.app.Icon")
                var now by remember { mutableStateOf(icon.current) }
                IconPicker("App icon", R.drawable.ic_fg, icon, now) { now = it }
            }
            item { Header("Backup") }
            item {
                val folder = notes.backupFolder
                val status = when {
                    folder == null -> "Off. Your notes are only on this phone."
                    notes.backupError != null -> "Problem: ${notes.backupError}"
                    notes.backingUp -> "Saving…"
                    else -> "${folder.lastPathSegment?.substringAfter(':').orEmpty().ifEmpty { "Chosen folder" }}. " +
                        if (notes.lastBackup > 0) "Last backup ${ago(notes.lastBackup)}" else "Not saved yet"
                }
                ListItem(
                    { Text(if (folder == null) "Choose backup folder" else "Backup folder") }, Modifier.clickable { open { backupPicker.launch(null) } },
                    supportingContent = { Text(status, color = if (notes.backupError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
                )
            }
            if (notes.backupFolder != null) {
                item { ListItem({ Text("Back up now") }, Modifier.clickable { notes.backup() }, supportingContent = { Text("Also happens every time you leave the app") }) }
                item { ListItem({ Text("Turn off backup") }, Modifier.clickable { stop = true }) }
            }
            item {
                Text(
                    "Each note becomes a readable Markdown file, with its photos and files in the \"attachments\" folder. Copy the folder to a computer or USB stick now and then, because it is on the same phone.",
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                val locked = notes.all.orEmpty().count { it.locked }
                ListItem(
                    { Text("Password for locked items") }, Modifier.clickable { password = true },
                    supportingContent = { Text(if (notes.secret != null) "Set. Locked items are saved encrypted." else "Not set. ${if (locked > 0) "$locked locked, not in the backup." else "Locked items stay out of the backup."}", color = if (locked > 0 && notes.secret == null && notes.backupFolder != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
                    trailingContent = { if (notes.secret != null) TextButton({ noPassword = true }) { Text("Remove") } },
                )
            }
            item { Header("Import and restore") }
            item {
                ListItem(
                    { Text("Import a folder") }, Modifier.clickable { open { folderPicker.launch(null) } },
                    supportingContent = { Text("Markdown and text files with their subfolders and pictures. Choose your backup folder to restore it.") },
                )
            }
            item { ListItem({ Text("Import files") }, Modifier.clickable { open { filePicker.launch(arrayOf("text/*", "application/octet-stream")) } }) }
            item { Header("Quick settings tiles") }
            item { TileList { model.message = Message(it) } }
            item { Header("Trash") }
            item {
                Box {
                    ListItem(
                        { Text("Empty trash automatically") }, Modifier.clickable { days = true },
                        supportingContent = { Text(if (notes.trashDays == 0) "Never" else "After ${notes.trashDays} days") },
                    )
                    DropdownMenu(days, { days = false }) {
                        listOf(7, 30, 90, 0).forEach { DropdownMenuItem({ Text(if (it == 0) "Never" else "After $it days") }, { days = false; notes.keepTrash(it) }) }
                    }
                }
            }
            item { Header("About") }
            item { ListItem({ Text("NFD Notes ${BuildConfig.VERSION_NAME}") }, supportingContent = { Text("No internet, no Google services. The microphone is only used while you record.") }) }
        }
    }
    if (password) PasswordDialog(
        if (notes.secret == null) "Set a password" else "Change the password",
        "Locked notes and recordings are saved encrypted with it. Write it down: without it they can't be restored from the backup. On this phone you keep using your fingerprint or PIN.", "Save", true, { password = false },
    ) { p ->
        notes.setPassword(p)
        model.message = Message("Password saved")
        null
    }
    if (noPassword) ConfirmDialog("Remove password?", "Locked items are deleted from the backup folder. They stay on this phone.", "Remove", true, { noPassword = false }) { notes.removePassword() }
    if (stop) ConfirmDialog("Turn off backup?", "The files already in the folder stay there.", "Turn off", onDismiss = { stop = false }) { notes.chooseBackup(null) }
}

@Composable
private fun Header(text: String) = Text(
    text, Modifier.padding(start = 16.dp, top = 18.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
)
