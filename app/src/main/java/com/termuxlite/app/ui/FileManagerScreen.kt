package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.TerminalViewModel
import java.io.File

@Composable
fun FileManagerScreen(
    viewModel: TerminalViewModel,
    onRequestImportFile: (File) -> Unit,
    onRequestExportFile: (File) -> Unit
) {
    val theme by viewModel.theme.collectAsState()
    val notice by viewModel.storageNotice.collectAsState()
    val rootBoundary = viewModel.envManager.filesDir

    var currentDir by remember { mutableStateOf(viewModel.envManager.homeDir) }
    var showHidden by remember { mutableStateOf(true) }
    var refreshTick by remember { mutableStateOf(0) }

    fun isProtected(file: File): Boolean {
        // Critical Linux config files inside homeDir
        val criticalFiles = listOf(".bashrc", ".bash_profile", ".bash_history")
        val isCriticalConfig = file.parentFile == viewModel.envManager.homeDir &&
            file.name in criticalFiles
        // Protected directories
        val isProtectedDir = file == viewModel.envManager.homeDir ||
            file == viewModel.envManager.usrDir ||
            file == viewModel.envManager.tmpDir ||
            file == viewModel.envManager.varDir ||
            file == viewModel.envManager.rootfsDir
        return isCriticalConfig || isProtectedDir
    }

    var clipboardFile by remember { mutableStateOf<Pair<File, Boolean>?>(null) } // file, isMove
    var createDialogType by remember { mutableStateOf<String?>(null) }
    var newItemName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var previewTarget by remember { mutableStateOf<File?>(null) }

    val entries = remember(currentDir, showHidden, refreshTick) {
        val raw = currentDir.listFiles()?.toList().orEmpty()
        raw.filter { showHidden || !it.name.startsWith(".") }
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.surface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { viewModel.navigate(AppDestination.TERMINAL) }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = theme.foreground)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Linux File Manager", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(currentDir.absolutePath, color = theme.foreground.copy(alpha = 0.7f), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
            IconButton(onClick = { showHidden = !showHidden }) {
                Icon(
                    if (showHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = "Toggle Hidden",
                    tint = theme.foreground
                )
            }
            IconButton(onClick = { createDialogType = "folder"; newItemName = "" }) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = "New Folder", tint = theme.foreground)
            }
            IconButton(onClick = { createDialogType = "file"; newItemName = "" }) {
                Icon(Icons.Default.NoteAdd, contentDescription = "New File", tint = theme.foreground)
            }
            IconButton(onClick = { onRequestImportFile(currentDir) }) {
                Icon(Icons.Default.UploadFile, contentDescription = "Import from Android", tint = theme.accent)
            }
        }

        notice?.let { msg ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.accent.copy(alpha = 0.15f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(msg, color = theme.foreground, fontSize = 12.sp)
                TextButton(onClick = { viewModel.clearStorageNotice() }) { Text("Dismiss", color = theme.accent) }
            }
        }

        clipboardFile?.let { (src, isMove) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.surface)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${if (isMove) "Move" else "Copy"}: ${src.name}", color = theme.foreground, fontSize = 12.sp)
                Row {
                    TextButton(onClick = {
                        val dest = File(currentDir, src.name)
                        if (src.exists() && dest != src) {
                            if (isMove) src.renameTo(dest) else src.copyRecursively(dest, overwrite = true)
                            refreshTick++
                        }
                        clipboardFile = null
                    }) { Text("Paste Here", color = theme.accent) }
                    TextButton(onClick = { clipboardFile = null }) { Text("Cancel", color = theme.foreground) }
                }
            }
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            if (currentDir.canonicalPath != rootBoundary.canonicalPath && currentDir.parentFile != null) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { currentDir = currentDir.parentFile!! }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = null, tint = theme.accent)
                        Text("  ..", color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                    }
                }
            }

            items(entries, key = { it.absolutePath }) { file ->
                var menuOpen by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (file.isDirectory) currentDir = file else previewTarget = file
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (file.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                        contentDescription = null,
                        tint = if (file.isDirectory) theme.accent else theme.foreground.copy(alpha = 0.7f)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp)
                    ) {
                        Text(file.name, color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                        val perms = buildString {
                            append(if (file.isDirectory) "d" else "-")
                            append(if (file.canRead()) "r" else "-")
                            append(if (file.canWrite()) "w" else "-")
                            append(if (file.canExecute()) "x" else "-")
                        }
                        val sizeText = if (file.isDirectory) "dir" else "${file.length()} B"
                        val subtitle = "$perms  $sizeText${if (isProtected(file)) "  • protected" else ""}"
                        Text(subtitle, color = theme.foreground.copy(alpha = 0.55f), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Actions", tint = theme.foreground)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (!file.isDirectory) {
                            DropdownMenuItem(text = { Text("View Text") }, onClick = { menuOpen = false; previewTarget = file })
                            DropdownMenuItem(text = { Text("Open in Nano") }, onClick = { menuOpen = false; viewModel.openInEditor("nano", file) })
                            DropdownMenuItem(text = { Text("Open in Vim") }, onClick = { menuOpen = false; viewModel.openInEditor("vim", file) })
                            DropdownMenuItem(text = { Text("Export to Android") }, onClick = { menuOpen = false; onRequestExportFile(file) })
                        }
                        DropdownMenuItem(
                            text = { Text("Copy") },
                            onClick = { menuOpen = false; clipboardFile = file to false },
                            enabled = !isProtected(file)
                        )
                        DropdownMenuItem(
                            text = { Text("Move") },
                            onClick = { menuOpen = false; clipboardFile = file to true },
                            enabled = !isProtected(file)
                        )
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            onClick = { menuOpen = false; renameTarget = file; renameInput = file.name },
                            enabled = !isProtected(file)
                        )
                        DropdownMenuItem(
                            text = { Text("Delete") },
                            onClick = {
                                menuOpen = false
                                file.deleteRecursively()
                                refreshTick++
                            },
                            enabled = !isProtected(file)
                        )
                    }
                }
            }
        }
    }

    createDialogType?.let { type ->
        AlertDialog(
            onDismissRequest = { createDialogType = null },
            title = { Text(if (type == "folder") "Create Folder" else "Create File") },
            text = {
                OutlinedTextField(value = newItemName, onValueChange = { newItemName = it }, singleLine = true, label = { Text("Name") })
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = newItemName.trim()
                    if (clean.isNotEmpty() && !clean.contains("/")) {
                        val target = File(currentDir, clean)
                        if (type == "folder") target.mkdirs() else target.createNewFile()
                        refreshTick++
                    }
                    createDialogType = null
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { createDialogType = null }) { Text("Cancel") } }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename ${target.name}") },
            text = {
                OutlinedTextField(value = renameInput, onValueChange = { renameInput = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = renameInput.trim()
                    if (clean.isNotEmpty() && !clean.contains("/")) {
                        target.renameTo(File(target.parentFile, clean))
                        refreshTick++
                    }
                    renameTarget = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    previewTarget?.let { file ->
        val content = remember(file) {
            runCatching {
                if (file.length() > 256_000) "[File too large to preview (${file.length()} bytes)]"
                else file.readText()
            }.getOrElse { "Unable to read file: ${it.message}" }
        }
        AlertDialog(
            onDismissRequest = { previewTarget = null },
            title = { Text(file.name, fontFamily = FontFamily.Monospace) },
            text = {
                Column(modifier = Modifier.height(320.dp).verticalScroll(rememberScrollState())) {
                    Text(content, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { previewTarget = null; viewModel.openInEditor("nano", file) }) { Text("Edit in Nano") }
            },
            dismissButton = {
                TextButton(onClick = { previewTarget = null }) { Text("Close") }
            }
        )
    }
}
