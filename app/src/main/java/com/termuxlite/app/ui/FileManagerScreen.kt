package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.termuxlite.app.storage.ProjectTemplate
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.TerminalViewModel
import java.io.File

private val scriptExtensions = setOf("py", "sh", "bash", "js", "ts", "rb", "pl", "php", "c", "cpp", "cc", "cxx", "go", "rs", "java", "html", "htm")
private val codeExtensions = scriptExtensions + setOf("txt", "md", "json", "yml", "yaml", "xml", "css", "ini", "conf", "toml", "csv", "log", "kt", "java")

@OptIn(ExperimentalLayoutApi::class)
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

    // Allow other screens to open Files/Editor in a specific path.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val requested = viewModel.consumeFileManagerStartPath() ?: return@LaunchedEffect
        val mapped = when {
            requested == "/home/termuxlite" -> viewModel.envManager.homeDir
            requested.startsWith("/home/termuxlite/") -> {
                val rel = requested.removePrefix("/home/termuxlite/")
                java.io.File(viewModel.envManager.homeDir, rel)
            }
            else -> java.io.File(requested)
        }
        val target = if (mapped.exists() && mapped.isDirectory) mapped else mapped.parentFile
        if (target != null && target.exists() && target.isDirectory) {
            currentDir = target
        }
    }

    fun isProtected(file: File): Boolean {
        val criticalFiles = listOf(".bashrc", ".bash_profile", ".bash_history")
        val isCriticalConfig = file.parentFile == viewModel.envManager.homeDir &&
            file.name in criticalFiles
        val isProtectedDir = file == viewModel.envManager.homeDir ||
            file == viewModel.envManager.usrDir ||
            file == viewModel.envManager.tmpDir ||
            file == viewModel.envManager.varDir ||
            file == viewModel.envManager.rootfsDir
        return isCriticalConfig || isProtectedDir
    }

    var clipboardFile by remember { mutableStateOf<Pair<File, Boolean>?>(null) }
    var createDialogType by remember { mutableStateOf<String?>(null) }
    var newItemName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var previewTarget by remember { mutableStateOf<File?>(null) }
    var showGitPanel by remember { mutableStateOf(false) }
    var showProjectDialog by remember { mutableStateOf(false) }
    var projectName by remember { mutableStateOf("") }
    var projectTemplate by remember { mutableStateOf(ProjectTemplate.PYTHON) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var backupName by remember { mutableStateOf("termuxlite-backup-${System.currentTimeMillis() / 1000}.zip") }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var gitCommitMessage by remember { mutableStateOf("") }

    val entries = remember(currentDir, showHidden, refreshTick) {
        val raw = currentDir.listFiles()?.toList().orEmpty()
        raw.filter { showHidden || !it.name.startsWith(".") }
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

    fun openEditor(file: File) {
        viewModel.openFileInEditor(file)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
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
            IconButton(onClick = { showProjectDialog = true; projectName = "" }) {
                Icon(Icons.Default.Archive, contentDescription = "New Project", tint = theme.accent)
            }
            IconButton(onClick = { showGitPanel = true }) {
                Icon(Icons.Default.AccountTree, contentDescription = "Git", tint = theme.accent)
            }
            IconButton(onClick = { showBackupDialog = true }) {
                Icon(Icons.Default.UploadFile, contentDescription = "Backup", tint = theme.accent)
            }
            IconButton(onClick = { showRestoreDialog = true }) {
                Icon(Icons.Default.Restore, contentDescription = "Restore", tint = theme.accent)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.surface)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { createDialogType = "folder"; newItemName = "" }) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = "New Folder", tint = theme.foreground)
            }
            IconButton(onClick = { createDialogType = "file"; newItemName = "" }) {
                Icon(Icons.Default.NoteAdd, contentDescription = "New File", tint = theme.foreground)
            }
            IconButton(onClick = { onRequestImportFile(currentDir) }) {
                Icon(Icons.Default.UploadFile, contentDescription = "Import from Android", tint = theme.accent)
            }
            TextButton(onClick = { currentDir = viewModel.envManager.homeDir }) {
                Text("Home", color = theme.accent, fontSize = 11.sp)
            }
            TextButton(onClick = {
                val shared = File("/sdcard")
                if (shared.exists() && shared.canRead()) currentDir = shared
            }) {
                Text("SD Card", color = theme.accent, fontSize = 11.sp)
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
                            .clickable {
                                val parent = currentDir.parentFile ?: return@clickable
                                currentDir = parent
                            }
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
                            if (file.isDirectory) currentDir = file
                            else if (file.extension.lowercase() in codeExtensions) openEditor(file)
                            else previewTarget = file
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
                            DropdownMenuItem(
                                text = { Text("Code Editor") },
                                leadingIcon = { Icon(Icons.Default.Code, contentDescription = null) },
                                onClick = { menuOpen = false; openEditor(file) }
                            )
                            if (file.extension.lowercase() in scriptExtensions) {
                                DropdownMenuItem(
                                    text = { Text("Run File") },
                                    leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                                    onClick = { menuOpen = false; viewModel.runCodeFile(file) }
                                )
                            }
                            DropdownMenuItem(text = { Text("View Text") }, onClick = { menuOpen = false; previewTarget = file })
                            DropdownMenuItem(text = { Text("Open in Nano") }, onClick = { menuOpen = false; viewModel.openInEditor("nano", file) })
                            DropdownMenuItem(text = { Text("Open in Vim") }, onClick = { menuOpen = false; viewModel.openInEditor("vim", file) })
                            DropdownMenuItem(text = { Text("Export to Android") }, onClick = { menuOpen = false; onRequestExportFile(file) })
                        } else {
                            DropdownMenuItem(
                                text = { Text("Git panel here") },
                                onClick = { menuOpen = false; currentDir = file; showGitPanel = true }
                            )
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

    // ---- Create file / folder dialog --------------------------------------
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

    // ---- Rename dialog ----------------------------------------------------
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

    // ---- File preview -----------------------------------------------------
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
                TextButton(onClick = { previewTarget = null; openEditor(file) }) { Text("Edit in Code Editor") }
            },
            dismissButton = {
                TextButton(onClick = { previewTarget = null; viewModel.openInEditor("nano", file) }) { Text("Nano") }
            }
        )
    }

    // ---- New project dialog -----------------------------------------------
    if (showProjectDialog) {
        AlertDialog(
            onDismissRequest = { showProjectDialog = false },
            title = { Text("New Project") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = projectName,
                        onValueChange = { projectName = it },
                        singleLine = true,
                        label = { Text("Project name") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ProjectTemplate.entries.forEach { template ->
                            FilterChip(
                                selected = template == projectTemplate,
                                onClick = { projectTemplate = template },
                                label = { Text(template.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    Text(
                        projectTemplate.description,
                        color = theme.foreground.copy(alpha = 0.7f),
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (projectName.isNotBlank()) {
                        viewModel.createProject(projectTemplate, currentDir, projectName)
                        refreshTick++
                    }
                    showProjectDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showProjectDialog = false }) { Text("Cancel") } }
        )
    }

    // ---- Git quick panel ---------------------------------------------------
    if (showGitPanel) {
        AlertDialog(
            onDismissRequest = { showGitPanel = false },
            title = { Text("Git — ${currentDir.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        viewModel.toShellPath(currentDir),
                        color = theme.foreground.copy(alpha = 0.7f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    Text(
                        "Commands run in the active shell and output appears in the terminal.",
                        color = theme.foreground.copy(alpha = 0.75f),
                        fontSize = 11.sp
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("status" to "Status", "diff" to "Diff", "log --oneline -15" to "Log",
                            "pull" to "Pull", "push" to "Push").forEach { (cmd, label) ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    viewModel.runGitCommand(currentDir, cmd)
                                    showGitPanel = false
                                },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = gitCommitMessage,
                        onValueChange = { gitCommitMessage = it },
                        singleLine = true,
                        label = { Text("Commit message") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            viewModel.runGitCommitAll(currentDir, gitCommitMessage)
                            showGitPanel = false
                        },
                        enabled = gitCommitMessage.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                    ) { Text("Commit all changes", color = theme.background) }
                }
            },
            confirmButton = { TextButton(onClick = { showGitPanel = false }) { Text("Close") } },
            dismissButton = null
        )
    }

    // ---- Backup dialog -----------------------------------------------------
    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            title = { Text("Backup home directory") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = backupName,
                        onValueChange = { backupName = it },
                        singleLine = true,
                        label = { Text("Archive name") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Saved into ${viewModel.envManager.homeDir.name}/backups and offered for export.",
                        color = theme.foreground.copy(alpha = 0.7f),
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val fileName = backupName.trim().ifEmpty { "termuxlite-backup.zip" }
                        .let { if (it.endsWith(".zip")) it else "$it.zip" }
                    val dest = File(File(viewModel.envManager.homeDir, "backups"), fileName)
                    viewModel.createBackup(dest).onSuccess { onRequestExportFile(it) }
                    showBackupDialog = false
                    refreshTick++
                }) { Text("Backup") }
            },
            dismissButton = { TextButton(onClick = { showBackupDialog = false }) { Text("Cancel") } }
        )
    }

    // ---- Restore dialog ----------------------------------------------------
    if (showRestoreDialog) {
        val archives = remember(refreshTick, showRestoreDialog) {
            val dirs = listOf(File(viewModel.envManager.homeDir, "backups"), currentDir)
            dirs.flatMap { d -> d.listFiles()?.filter { it.isFile && it.extension.lowercase() == "zip" }.orEmpty() }
                .distinctBy { it.absolutePath }
        }
        AlertDialog(
            onDismissRequest = { showRestoreDialog = false },
            title = { Text("Restore backup") },
            text = {
                if (archives.isEmpty()) {
                    Text("No .zip backups found in this folder or in ~/backups.", color = theme.foreground.copy(alpha = 0.8f), fontSize = 12.sp)
                } else {
                    Column(
                        modifier = Modifier.height(260.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        archives.forEach { zip ->
                            Surface(
                                color = theme.surface,
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    viewModel.restoreBackup(zip)
                                    refreshTick++
                                    showRestoreDialog = false
                                }
                            ) {
                                Text(
                                    zip.name,
                                    color = theme.foreground,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRestoreDialog = false }) { Text("Close") } }
        )
    }
}
