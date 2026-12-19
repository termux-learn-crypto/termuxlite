package com.termuxlite.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termuxlite.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.termuxlite.app.service.TerminalService
import com.termuxlite.app.terminal.CursorStyle
import com.termuxlite.app.terminal.TerminalFontFamily
import com.termuxlite.app.terminal.TerminalTheme
import com.termuxlite.app.terminal.TerminalThemes
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.ExtraKeysConfig
import com.termuxlite.app.viewmodel.TerminalViewModel
import com.termuxlite.app.viewmodel.UpdateChecker
import com.termuxlite.app.viewmodel.UpdateInfo

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(viewModel: TerminalViewModel) {
    val theme by viewModel.theme.collectAsState()
    val fontSize by viewModel.fontSizeSp.collectAsState()
    val fontFamily by viewModel.fontFamily.collectAsState()
    val cursorStyle by viewModel.cursorStyle.collectAsState()
    val activeExtraKeys by viewModel.extraKeys.collectAsState()
    val customFontPath by viewModel.customFontPath.collectAsState()
    val volumeKeys by viewModel.volumeKeysEnabled.collectAsState()
    val codeBar by viewModel.codeBarEnabled.collectAsState()
    val allInOne by viewModel.showAllInOne.collectAsState()
    val haptics by viewModel.hapticsEnabled.collectAsState()
    val wakeLock by viewModel.wakeLockEnabled.collectAsState()
    val autoClose by viewModel.autoCloseExited.collectAsState()
    val startupCommand by viewModel.startupCommand.collectAsState()
    val showKaliBanner by viewModel.showKaliBanner.collectAsState()
    val selectedDistro by viewModel.selectedDistro().collectAsState()
    val envStatus = viewModel.getEnvironmentStatus()

    val context = LocalContext.current
    var startupDraft by remember { mutableStateOf(startupCommand) }
    var storageGranted by remember { mutableStateOf(hasAllFilesAccess()) }
    var showSwitchDistroConfirm by remember { mutableStateOf(false) }
    val backupInProgress by viewModel.backupInProgress.collectAsState()
    val backupStatus by viewModel.backupStatus.collectAsState()
    var showRestoreDialog by remember { mutableStateOf(false) }
    var backupFiles by remember { mutableStateOf(listOf<java.io.File>()) }
    var pendingRestore by remember { mutableStateOf<java.io.File?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var showAboutDiagnostics by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updateChecking by remember { mutableStateOf(false) }
    val settingsScope = rememberCoroutineScope()

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importCustomFont(uri)
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingRestoreUri = uri
    }

    fun openStorageSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = android.net.Uri.parse("package:${context.packageName}")
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.parse("package:${context.packageName}")
            }
        }
        runCatching { context.startActivity(intent) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.surface)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { viewModel.navigate(AppDestination.TERMINAL) }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = theme.foreground)
            }
            Text("Settings", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }

        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionTitle("Theme", theme)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalThemes.all.forEach { t ->
                    FilterChip(
                        selected = t.name == theme.name,
                        onClick = { viewModel.setTheme(t) },
                        label = { Text(t.name) }
                    )
                }
            }

            SectionTitle("Font Size: ${fontSize.toInt()} sp", theme)
            Slider(
                value = fontSize,
                onValueChange = { viewModel.setFontSize(it) },
                valueRange = 10f..24f
            )

            Surface(color = theme.background, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Live preview", color = theme.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Surface(color = theme.surface, shape = RoundedCornerShape(8.dp)) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("root@kali:~# echo hello", color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = fontSize.sp)
                            Text("hello", color = theme.palette.getOrNull(2) ?: theme.foreground, fontFamily = FontFamily.Monospace, fontSize = fontSize.sp)
                            Text("root@kali:~# █", color = theme.cursor, fontFamily = FontFamily.Monospace, fontSize = fontSize.sp)
                        }
                    }
                }
            }

            SectionTitle("Font Family", theme)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalFontFamily.entries.forEach { f ->
                    FilterChip(
                        selected = f == fontFamily,
                        onClick = { viewModel.setFontFamily(f) },
                        label = { Text(f.displayName) }
                    )
                }
            }

            SectionTitle("Custom Font", theme)
            Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = customFontPath?.let { it.substringAfterLast('/') } ?: "Using built-in font",
                        color = theme.foreground.copy(alpha = 0.8f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { fontPicker.launch(arrayOf("*/*")) },
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                        ) { Text("Import .ttf / .otf", color = theme.background) }
                        if (customFontPath != null) {
                            TextButton(onClick = { viewModel.clearCustomFont() }) {
                                Text("Remove", color = theme.accent)
                            }
                        }
                    }
                }
            }

            SectionTitle("Cursor Style", theme)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CursorStyle.entries.forEach { c ->
                    FilterChip(
                        selected = c == cursorStyle,
                        onClick = { viewModel.setCursorStyle(c) },
                        label = { Text(c.name) }
                    )
                }
            }

            SectionTitle("Extra Keys Toolbar", theme)
            val extraRows by viewModel.extraKeysRows.collectAsState()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Rows:", color = theme.foreground.copy(alpha = 0.8f), fontSize = 12.sp)
                FilterChip(selected = extraRows == 1, onClick = { viewModel.setExtraKeysRows(1) }, label = { Text("1") })
                FilterChip(selected = extraRows == 2, onClick = { viewModel.setExtraKeysRows(2) }, label = { Text("2") })
                TextButton(onClick = { viewModel.resetExtraKeys() }) { Text("Reset to Default", color = theme.accent) }
            }
            Text("Tap to add/remove. Use ◀ ▶ to reorder active keys.", color = theme.foreground.copy(alpha = 0.65f), fontSize = 11.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val palette = (ExtraKeysConfig.defaultKeys + ExtraKeysConfig.codeKeys + listOf(
                    com.termuxlite.app.viewmodel.ExtraKeySpec(":", ":"),
                    com.termuxlite.app.viewmodel.ExtraKeySpec("\"", "\""),
                    com.termuxlite.app.viewmodel.ExtraKeySpec("'", "'"),
                    com.termuxlite.app.viewmodel.ExtraKeySpec("^L", "\u000C")
                )).distinctBy { it.label }
                palette.forEach { spec ->
                    val enabled = activeExtraKeys.any { it.label == spec.label }
                    Surface(
                        color = if (enabled) theme.accent.copy(alpha = 0.25f) else theme.surface,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable { viewModel.toggleExtraKeyEnabled(spec.label) }
                    ) {
                        Text(
                            text = spec.label,
                            color = theme.foreground,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            if (activeExtraKeys.isNotEmpty()) {
                Text("Active order", color = theme.foreground.copy(alpha = 0.8f), fontSize = 12.sp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    activeExtraKeys.forEach { spec ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(spec.label, color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { viewModel.moveExtraKey(spec.label, -1) }) { Text("◀", color = theme.accent) }
                            TextButton(onClick = { viewModel.moveExtraKey(spec.label, 1) }) { Text("▶", color = theme.accent) }
                        }
                    }
                }
            }

            SectionTitle("Terminal Behaviour", theme)
            ToggleRow("CODE keys bar", "Extra programming symbols above the keyboard", codeBar, theme) {
                viewModel.setCodeBarEnabled(it)
            }
            ToggleRow("Volume keys as Ctrl/Esc", "Vol-Down = Ctrl, Vol-Up = Esc", volumeKeys, theme) {
                viewModel.setVolumeKeysEnabled(it)
            }
            ToggleRow("Haptic feedback", "Vibrate on extra-key presses", haptics, theme) {
                viewModel.setHapticsEnabled(it)
            }
            ToggleRow("Keep CPU awake", "Hold a wake lock while the terminal runs", wakeLock, theme) {
                viewModel.setWakeLockEnabled(it)
            }
            ToggleRow("Close tab when shell exits", "Automatically remove finished sessions", autoClose, theme) {
                viewModel.setAutoCloseExited(it)
            }
            ToggleRow("All-in-one grid view", "Show every session in a single pane", allInOne, theme) {
                viewModel.setShowAllInOne(it)
            }

            SectionTitle("Startup Command", theme)
            Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startupDraft,
                        onValueChange = { startupDraft = it },
                        placeholder = { Text("e.g. cd ~/project && clear", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.setStartupCommand(startupDraft) },
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                        ) { Text("Save", color = theme.background) }
                        TextButton(onClick = {
                            startupDraft = ""
                            viewModel.setStartupCommand("")
                        }) { Text("Clear", color = theme.accent) }
                    }
                }
            }

            SectionTitle("Startup & Banner", theme)
            Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToggleRow(
                        title = "Show Kali Banner / MOTD",
                        subtitle = "When off, creates .hushlogin in home and /root to suppress the Kali welcome banner.",
                        checked = showKaliBanner,
                        theme = theme
                    ) { viewModel.setShowKaliBanner(it) }

                    Text(
                        "Startup Script (.bashrc)",
                        color = theme.foreground,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp
                    )
                    Text(
                        "Edit ~/.bashrc for aliases/startup commands. Runs on shell startup.",
                        color = theme.foreground.copy(alpha = 0.7f),
                        fontSize = 11.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.openBashrcInEditor() },
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                        ) { Text("Edit .bashrc", color = theme.background) }
                        TextButton(onClick = { viewModel.resetBashrcTemplate() }) {
                            Text("Reset / Example Aliases", color = theme.accent)
                        }
                    }
                }
            }

            SectionTitle("Storage Access", theme)
            Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (storageGranted) "All-files access granted — /sdcard is mounted in Linux"
                        else "Grant access to browse and edit Android shared storage",
                        color = theme.foreground.copy(alpha = 0.85f),
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                openStorageSettings()
                                storageGranted = hasAllFilesAccess()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                        ) { Text(if (storageGranted) "Open settings" else "Grant access", color = theme.background) }
                        TextButton(onClick = { storageGranted = hasAllFilesAccess() }) {
                            Text("Refresh", color = theme.accent)
                        }
                    }
                }
            }

            SectionTitle("Updates", theme)
            Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val currentVersion = remember { UpdateChecker.getCurrentVersion(context) }
                    val statusText = when {
                        updateChecking -> "Checking for updates..."
                        updateInfo != null && updateInfo!!.isUpdateAvailable -> "Update available: v${updateInfo!!.latestVersion} (current v${updateInfo!!.currentVersion})"
                        updateInfo != null -> "Up to date (v${updateInfo!!.currentVersion})"
                        updateStatus != null -> updateStatus!!
                        else -> "Current version: v$currentVersion"
                    }
                    Text(statusText, color = theme.foreground, fontSize = 13.sp)
                    val notes = updateInfo?.releaseNotes?.take(280)
                    if (updateInfo?.isUpdateAvailable == true && !notes.isNullOrBlank()) {
                        Text(notes, color = theme.foreground.copy(alpha = 0.72f), fontSize = 11.sp)
                    }
                    val expectedSha = updateInfo?.sha256
                    if (updateInfo?.isUpdateAvailable == true) {
                        Text(
                            if (!expectedSha.isNullOrBlank()) "Expected SHA-256: $expectedSha" else "Expected SHA-256: unavailable (verify manually before install)",
                            color = if (!expectedSha.isNullOrBlank()) theme.foreground.copy(alpha = 0.85f) else Color(0xFFFFB74D),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (updateChecking) return@Button
                                updateChecking = true
                                updateStatus = null
                                settingsScope.launch {
                                    val result = UpdateChecker.check(context)
                                    updateChecking = false
                                    result.onSuccess { updateInfo = it }
                                        .onFailure { updateStatus = "Could not check updates (offline?)" }
                                }
                            },
                            enabled = !updateChecking,
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                        ) { Text(if (updateChecking) "Checking..." else "Check for Updates", color = theme.background) }
                        if (updateInfo?.isUpdateAvailable == true) {
                            if (!expectedSha.isNullOrBlank()) {
                                TextButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Update SHA-256", expectedSha))
                                    updateStatus = "SHA-256 copied"
                                }) { Text("Copy SHA-256", color = theme.accent) }
                            }
                            TextButton(onClick = {
                                val url = updateInfo?.downloadUrl ?: updateInfo?.releaseUrl
                                if (!url.isNullOrBlank()) {
                                    // In-app download+install is intentionally not wired here because
                                    // REQUEST_INSTALL_PACKAGES/FileProvider install flow is not configured.
                                    // SHA-256 is shown for manual verification before install.
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                                }
                            }) { Text("Download Update", color = theme.accent) }
                        }
                    }
                }
            }

            SectionTitle("About & Diagnostics", theme)
            Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Version, device info, and Kali rootfs health checks.",
                        color = theme.foreground.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = { showAboutDiagnostics = true },
                        colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                    ) { Text("Open About & Diagnostics", color = theme.background) }
                }
            }

            SectionTitle("Backup & Restore", theme)
            Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Save snapshots to /sdcard/Download (storage permission required).",
                        color = theme.foreground.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                storageGranted = hasAllFilesAccess()
                                if (!storageGranted) openStorageSettings() else viewModel.backupHome()
                            },
                            enabled = !backupInProgress,
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                        ) { Text("Backup Home", color = theme.background, fontSize = 12.sp) }
                        Button(
                            onClick = {
                                storageGranted = hasAllFilesAccess()
                                if (!storageGranted) openStorageSettings() else viewModel.backupFullLinux()
                            },
                            enabled = !backupInProgress,
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                        ) { Text("Backup Full Linux", color = theme.background, fontSize = 12.sp) }
                    }
                    Button(
                        onClick = {
                            storageGranted = hasAllFilesAccess()
                            if (!storageGranted) {
                                openStorageSettings()
                            } else {
                                backupFiles = viewModel.listBackupFiles()
                                showRestoreDialog = true
                            }
                        },
                        enabled = !backupInProgress,
                        colors = ButtonDefaults.buttonColors(containerColor = theme.surface)
                    ) { Text("Restore Backup", color = theme.foreground) }
                    if (backupInProgress) {
                        Text("Working... please wait.", color = theme.accent, fontSize = 12.sp)
                    }
                    if (backupStatus.isNotBlank()) {
                        Text(
                            backupStatus,
                            color = theme.foreground.copy(alpha = 0.8f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            SectionTitle("Android Bridge", theme)
            Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Listening on 127.0.0.1:${TerminalService.BRIDGE_PORT}",
                        color = theme.foreground,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                    Text(
                        "Commands: clip, openurl, toast, battery, vibrate, notify, share, setup-storage, termux-setup-storage",
                        color = theme.foreground.copy(alpha = 0.7f),
                        fontSize = 11.sp
                    )
                }
            }

            SectionTitle("Linux Environment Status", theme)
            Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Bootstrapped: ${envStatus.isBootstrapped}", color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text("PRoot available: ${envStatus.hasProot}", color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text("Architecture: ${envStatus.architecture}", color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text("Rootfs: ${envStatus.rootfsPath}", color = theme.foreground.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }

            Button(
                onClick = { viewModel.navigate(AppDestination.BOOTSTRAP) },
                colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
            ) {
                Text("Open Linux Bootstrap / Repair", color = theme.background, fontWeight = FontWeight.Bold)
            }

            Button(
                onClick = { showSwitchDistroConfirm = true },
                colors = ButtonDefaults.buttonColors(containerColor = theme.surface)
            ) {
                Text("Switch / Reinstall Linux (Debian / Kali)", color = theme.foreground)
            }

            Button(
                onClick = { viewModel.navigate(AppDestination.ABOUT) },
                colors = ButtonDefaults.buttonColors(containerColor = theme.surface)
            ) {
                Text("About KaliRootless", color = theme.foreground)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showSwitchDistroConfirm) {
        AlertDialog(
            onDismissRequest = { showSwitchDistroConfirm = false },
            containerColor = theme.surface,
            titleContentColor = theme.foreground,
            textContentColor = theme.foreground,
            title = { Text("Switch / Reinstall Linux") },
            text = {
                Text(
                    "This will close running sessions and remove the installed rootfs (${selectedDistro.displayName} selected). " +
                    "Your home files in app storage may remain, but the Linux system will be reinstalled. Continue?"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSwitchDistroConfirm = false
                    viewModel.switchLinuxDistro()
                }) { Text("Switch / Reinstall", color = theme.accent) }
            },
            dismissButton = {
                TextButton(onClick = { showSwitchDistroConfirm = false }) { Text("Cancel", color = theme.foreground) }
            }
        )
    }

    if (showRestoreDialog) {
        AlertDialog(
            onDismissRequest = { showRestoreDialog = false },
            containerColor = theme.surface,
            titleContentColor = theme.foreground,
            textContentColor = theme.foreground,
            title = { Text("Restore Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Select a backup from /sdcard/Download:", fontSize = 12.sp)
                    if (backupFiles.isEmpty()) {
                        Text("No termuxlite-backup-*.tar.gz files found.", color = theme.foreground.copy(alpha = 0.7f), fontSize = 12.sp)
                    } else {
                        backupFiles.take(20).forEach { f ->
                            Surface(color = theme.background, shape = RoundedCornerShape(6.dp), modifier = Modifier.fillMaxWidth().clickable {
                                pendingRestore = f
                                showRestoreDialog = false
                            }) {
                                Text(f.name, color = theme.foreground, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(8.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRestoreDialog = false }) { Text("Close", color = theme.accent) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showRestoreDialog = false
                    restorePicker.launch(arrayOf("application/gzip", "application/x-gzip", "application/x-gtar", "application/octet-stream", "*/*"))
                }) { Text("Pick .tar.gz", color = theme.accent) }
            }
        )
    }

    pendingRestore?.let { f ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            containerColor = theme.surface,
            titleContentColor = theme.foreground,
            textContentColor = theme.foreground,
            title = { Text("Confirm Restore") },
            text = {
                Text(
                    "Restore ${f.name}? This will extract into /home/termuxlite and may overwrite existing home files."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = f
                    pendingRestore = null
                    viewModel.restoreBackup(target)
                }) { Text("Restore", color = theme.accent) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text("Cancel", color = theme.foreground) }
            }
        )
    }

    pendingRestoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            containerColor = theme.surface,
            titleContentColor = theme.foreground,
            textContentColor = theme.foreground,
            title = { Text("Confirm Restore") },
            text = { Text("Restore selected backup into /home/termuxlite? This may overwrite existing home files.") },
            confirmButton = {
                TextButton(onClick = {
                    val target = uri
                    pendingRestoreUri = null
                    viewModel.restoreHomeBackupFromUri(target)
                }) { Text("Restore", color = theme.accent) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUri = null }) { Text("Cancel", color = theme.foreground) }
            }
        )
    }

    if (showAboutDiagnostics) {
        AboutDiagnosticsDialog(
            theme = theme,
            viewModel = viewModel,
            onDismiss = { showAboutDiagnostics = false }
        )
    }
}

private data class DiagnosticItem(
    val name: String,
    val status: String, // PASS / WARN / FAIL
    val detail: String
)

@Composable
private fun AboutDiagnosticsDialog(
    theme: TerminalTheme,
    viewModel: TerminalViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<DiagnosticItem>>(emptyList()) }
    var running by remember { mutableStateOf(false) }
    var reportText by remember { mutableStateOf("") }

    suspend fun runChecks(): List<DiagnosticItem> = withContext(Dispatchers.IO) {
        val env = viewModel.envManager
        val out = mutableListOf<DiagnosticItem>()

        val osRelease = java.io.File(env.rootfsDir, "etc/os-release")
        val pretty = runCatching {
            if (osRelease.exists()) {
                osRelease.readLines().firstOrNull { it.startsWith("PRETTY_NAME=") }
                    ?.substringAfter("=")?.trim()?.trim('"')
            } else null
        }.getOrNull()
        out += if (!pretty.isNullOrBlank()) DiagnosticItem("Rootfs / Distro", "PASS", pretty)
        else DiagnosticItem("Rootfs / Distro", "FAIL", "etc/os-release not found or unreadable")

        val proot = env.findProotBinary()
        val prootOk = proot != null && proot.exists() && proot.canExecute()
        out += DiagnosticItem("PRoot Binary", if (prootOk) "PASS" else "FAIL", proot?.absolutePath ?: "Not found")

        val rootfsSize = runCatching { dirSizeBytes(env.rootfsDir) }.getOrDefault(0L)
        val free = runCatching { StatFs(env.filesDir.absolutePath).availableBytes }.getOrDefault(0L)
        out += DiagnosticItem(
            "Storage Usage",
            if (free > 200L * 1024 * 1024) "PASS" else "WARN",
            "Rootfs ${formatBytes(rootfsSize)} • Free ${formatBytes(free)}"
        )

        val sourcesList = java.io.File(env.rootfsDir, "etc/apt/sources.list")
        val kaliSources = java.io.File(env.rootfsDir, "etc/apt/sources.list.d/kali.sources")
        val hasDup = sourcesList.exists() && kaliSources.exists() &&
            runCatching { sourcesList.readText() }.getOrDefault("").contains("kali-rolling")
        out += DiagnosticItem(
            "APT Sources",
            when {
                hasDup -> "WARN"
                kaliSources.exists() || sourcesList.exists() -> "PASS"
                else -> "WARN"
            },
            when {
                hasDup -> "Duplicate kali-rolling in sources.list + kali.sources"
                kaliSources.exists() && !sourcesList.exists() -> "kali.sources present (clean)"
                sourcesList.exists() -> "sources.list present"
                else -> "No apt source files found"
            }
        )

        val perl = java.io.File(env.rootfsDir, "usr/bin/perl")
        val perlOk = perl.exists() && perl.length() > 0L
        out += DiagnosticItem(
            "Perl Binary",
            if (perlOk) "PASS" else "WARN",
            if (perl.exists()) "${perl.absolutePath} (${formatBytes(perl.length())})" else "Missing (apt may have issues)"
        )

        val ip = runCatching {
            java.net.NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it is java.net.Inet4Address }
                ?.hostAddress
        }.getOrNull()
        val dnsOk = runCatching { java.net.InetAddress.getByName("localhost") != null }.getOrDefault(false)
        out += DiagnosticItem("Network", if (dnsOk) "PASS" else "WARN", "Local IP: ${ip ?: "unavailable"} • DNS/local resolver: ${if (dnsOk) "ok" else "issue"}")
        out
    }

    fun buildReport(list: List<DiagnosticItem>): String {
        val pm = context.packageManager
        val pkg = context.packageName
        val pInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, android.content.pm.PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION") pm.getPackageInfo(pkg, 0)
            }
        }.getOrNull()
        val versionName = pInfo?.versionName ?: "?"
        val versionCode = if (pInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pInfo.longVersionCode else @Suppress("DEPRECATION") pInfo.versionCode.toLong()
        } else -1L
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val header = buildString {
            appendLine("KaliRootless Diagnostics")
            appendLine("Version: $versionName ($versionCode)")
            appendLine("Package: $pkg")
            appendLine("ABI: $abi")
            appendLine()
        }
        val body = if (list.isEmpty()) "No checks run yet." else list.joinToString("\n") { "[${it.status}] ${it.name}: ${it.detail}" }
        return header + body
    }

    LaunchedEffect(Unit) {
        running = true
        items = runCatching { runChecks() }.getOrElse { listOf(DiagnosticItem("Diagnostics", "FAIL", it.message ?: "Unknown error")) }
        reportText = buildReport(items)
        running = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = theme.surface,
        titleContentColor = theme.foreground,
        textContentColor = theme.foreground,
        title = { Text("About & Diagnostics") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AndroidView(
                        factory = { ctx ->
                            ImageView(ctx).apply {
                                setImageResource(R.mipmap.ic_launcher)
                                scaleType = ImageView.ScaleType.FIT_CENTER
                            }
                        },
                        modifier = Modifier.size(56.dp)
                    )
                    Column {
                        Text("KaliRootless", color = theme.foreground, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        val pInfo = runCatching {
                            val pm = context.packageManager
                            val pkg = context.packageName
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) pm.getPackageInfo(pkg, android.content.pm.PackageManager.PackageInfoFlags.of(0))
                            else @Suppress("DEPRECATION") pm.getPackageInfo(pkg, 0)
                        }.getOrNull()
                        val vName = pInfo?.versionName ?: "?"
                        val vCode = if (pInfo != null) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pInfo.longVersionCode else @Suppress("DEPRECATION") pInfo.versionCode.toLong() } else -1L
                        Text("Version $vName ($vCode)", color = theme.foreground.copy(alpha = 0.8f), fontSize = 12.sp)
                        Text(context.packageName, color = theme.foreground.copy(alpha = 0.7f), fontSize = 11.sp)
                        Text("ABI: ${Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"}", color = theme.foreground.copy(alpha = 0.7f), fontSize = 11.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { running = true },
                        enabled = !running,
                        colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                    ) { Text(if (running) "Checking..." else "Run Health Check", color = theme.background) }
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("KaliRootless diagnostics", reportText.ifBlank { buildReport(items) }))
                    }) { Text("Copy Report", color = theme.accent) }
                }

                if (running) Text("Running checks...", color = theme.foreground.copy(alpha = 0.7f), fontSize = 12.sp)

                items.forEach { item ->
                    val badgeColor = when (item.status) {
                        "PASS" -> androidx.compose.ui.graphics.Color(0xFF3FB950)
                        "WARN" -> androidx.compose.ui.graphics.Color(0xFFFACC15)
                        else -> androidx.compose.ui.graphics.Color(0xFFFF6B6B)
                    }
                    Surface(color = theme.background, shape = RoundedCornerShape(8.dp)) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(color = badgeColor.copy(alpha = 0.18f), shape = RoundedCornerShape(999.dp)) {
                                    Text(item.status, color = badgeColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                }
                                Text(item.name, color = theme.foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(item.detail, color = theme.foreground.copy(alpha = 0.75f), fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = theme.accent) } }
    )

    LaunchedEffect(running) {
        if (running && items.isNotEmpty()) {
            items = runCatching { runChecks() }.getOrElse { listOf(DiagnosticItem("Diagnostics", "FAIL", it.message ?: "Unknown error")) }
            reportText = buildReport(items)
            running = false
        }
    }
}

private fun dirSizeBytes(file: java.io.File): Long {
    if (!file.exists()) return 0L
    if (file.isFile) return file.length()
    var total = 0L
    val stack = ArrayDeque<java.io.File>()
    stack.add(file)
    var count = 0
    while (stack.isNotEmpty() && count < 5000) {
        val f = stack.removeLast()
        val children = f.listFiles() ?: continue
        for (c in children) {
            count++
            if (c.isFile) total += c.length() else stack.add(c)
            if (count >= 5000) break
        }
    }
    return total
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format("%.2f GB", gb)
}

private fun hasAllFilesAccess(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
    } else true
}

@Composable
private fun SectionTitle(text: String, theme: TerminalTheme) {
    Text(text, color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    theme: TerminalTheme,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = theme.foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = theme.foreground.copy(alpha = 0.65f), fontSize = 11.sp)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
