package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Default.Edit
import androidx.compose.material.icons.Default.Terminal
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termuxlite.app.terminal.TerminalFontFamily
import com.termuxlite.app.terminal.TerminalTheme
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.ExtraKeySpec
import com.termuxlite.app.viewmodel.TerminalViewModel

@Composable
fun TerminalScreen(viewModel: TerminalViewModel) {
    val sessions by viewModel.sessions.collectAsState()
    val activeIndex by viewModel.activeIndex.collectAsState()
    val theme by viewModel.theme.collectAsState()
    val fontSizeSp by viewModel.fontSizeSp.collectAsState()
    val fontFamilyEnum by viewModel.fontFamily.collectAsState()
    val ctrlActive by viewModel.ctrlActive.collectAsState()
    val altActive by viewModel.altActive.collectAsState()
    val fnActive by viewModel.fnActive.collectAsState()
    val extraKeys by viewModel.extraKeys.collectAsState()

    val activeSession = sessions.getOrNull(activeIndex)
    val revision by activeSession?.renderRevision?.collectAsState() ?: remember { mutableStateOf(0L) }

    var inputBuffer by remember { mutableStateOf("") }
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var renameIndex by remember { mutableStateOf<Int?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showAllTerminals by remember { mutableStateOf(false) }

    val clipboard = LocalClipboardManager.current

    val composeFontFamily = when (fontFamilyEnum) {
        TerminalFontFamily.MONOSPACE -> FontFamily.Monospace
        TerminalFontFamily.SANS_SERIF -> FontFamily.SansSerif
        TerminalFontFamily.SERIF -> FontFamily.Serif
    }

    val renderedLines = remember(revision, theme, searchQuery, activeSession) {
        activeSession?.let {
            it.emulator.buffer.renderAnnotatedLines(theme, searchQuery)
        } ?: emptyList()
    }
    val listState = rememberLazyListState()

    LaunchedEffect(revision, renderedLines.size) {
        if (listState.firstVisibleItemIndex != renderedLines.size - 1) {
            listState.scrollToItem(renderedLines.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when {
                        event.isCtrlPressed && event.key == Key.C -> {
                            viewModel.sendSpecialKey("\u0003")
                            true
                        }
                        event.isCtrlPressed && event.key == Key.D -> {
                            viewModel.sendSpecialKey("\u0004")
                            true
                        }
                        event.isCtrlPressed && event.key == Key.Z -> {
                            viewModel.sendSpecialKey("\u001A")
                            true
                        }
                        event.key == Key.DirectionUp -> { viewModel.sendSpecialKey("\u001B[A"); true }
                        event.key == Key.DirectionDown -> { viewModel.sendSpecialKey("\u001B[B"); true }
                        event.key == Key.DirectionLeft -> { viewModel.sendSpecialKey("\u001B[D"); true }
                        event.key == Key.DirectionRight -> { viewModel.sendSpecialKey("\u001B[C"); true }
                        event.key == Key.Tab -> { viewModel.sendSpecialKey("\t"); true }
                        event.key == Key.Escape -> { viewModel.sendSpecialKey("\u001B"); true }
                        else -> false
                    }
                } else false
            }
    ) {
        // Session Tabs + Top Navigation Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.surface)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                sessions.forEachIndexed { index, session ->
                    val selected = index == activeIndex
                    val title by session.title.collectAsState()
                    Surface(
                        color = if (selected) theme.accent.copy(alpha = 0.22f) else Color.Transparent,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable {
                            if (selected) {
                                renameIndex = index
                                renameText = title
                            } else {
                                viewModel.selectSession(index)
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = title,
                                color = if (selected) theme.accent else theme.foreground.copy(alpha = 0.75f),
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                            if (sessions.size > 1) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close Session",
                                    tint = theme.foreground.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { viewModel.closeSession(index) }
                                )
                            }
                        }
                    }
                }

                // All Terminals pill
                Surface(
                    modifier = Modifier.clickable { showAllTerminals = true },
                    color = theme.surface,
                    shape = RoundedCornerShape(16.dp),
                    elevation = 2.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = "All Terminals",
                            tint = theme.foreground,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "${sessions.size}",
                            color = theme.foreground,
                            fontSize = 12.sp
                        )
                    }
                }

                IconButton(onClick = { viewModel.createNewSession() }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Add, contentDescription = "New Session", tint = theme.accent, modifier = Modifier.size(18.dp))
                }
            }

            IconButton(onClick = { searchVisible = !searchVisible }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Search, contentDescription = "Search", tint = theme.foreground, modifier = Modifier.size(17.dp))
            }
            IconButton(onClick = { viewModel.setFontSize(fontSizeSp - 1f) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.ZoomOut, contentDescription = "Zoom Out", tint = theme.foreground, modifier = Modifier.size(17.dp))
            }
            IconButton(onClick = { viewModel.setFontSize(fontSizeSp + 1f) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.ZoomIn, contentDescription = "Zoom In", tint = theme.foreground, modifier = Modifier.size(17.dp))
            }
            IconButton(onClick = { activeSession?.clearScreen() }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "Clear", tint = theme.foreground, modifier = Modifier.size(17.dp))
            }
            IconButton(onClick = { viewModel.navigate(AppDestination.FILES) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Folder, contentDescription = "Files", tint = theme.foreground, modifier = Modifier.size(17.dp))
            }
            IconButton(onClick = { viewModel.navigate(AppDestination.SETTINGS) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = theme.foreground, modifier = Modifier.size(17.dp))
            }
            IconButton(onClick = { viewModel.navigate(AppDestination.ABOUT) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Info, contentDescription = "About", tint = theme.foreground, modifier = Modifier.size(17.dp))
            }
        }

        if (searchVisible) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.surface)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    textStyle = TextStyle(color = theme.foreground, fontFamily = composeFontFamily, fontSize = 13.sp),
                    cursorBrush = SolidColor(theme.accent),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (searchQuery.isEmpty()) Text("Search terminal output...", color = theme.foreground.copy(alpha = 0.5f), fontSize = 13.sp)
                        inner()
                    }
                )
                IconButton(onClick = { searchQuery = ""; searchVisible = false }, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close Search", tint = theme.foreground, modifier = Modifier.size(16.dp))
                }
            }
        }

        // Terminal Output Viewport
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            if (renderedLines.isNotEmpty()) {
                items(renderedLines.size) { index: Int ->
                    SelectionContainer {
                        Text(
                            text = renderedLines[index],
                            fontFamily = composeFontFamily,
                            fontSize = fontSizeSp.sp,
                            lineHeight = (fontSizeSp * 1.35f).sp
                        )
                    }
                }
            }
        }

        // Command Input Row + Paste
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.surface)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$ ",
                color = theme.accent,
                fontFamily = composeFontFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            BasicTextField(
                value = inputBuffer,
                onValueChange = { newText ->
                    if (ctrlActive && newText.length == 1) {
                        viewModel.sendTextOrControl(newText)
                        inputBuffer = ""
                    } else {
                        inputBuffer = newText
                    }
                },
                textStyle = TextStyle(
                    color = theme.foreground,
                    fontFamily = composeFontFamily,
                    fontSize = 14.sp
                ),
                cursorBrush = SolidColor(theme.accent),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        viewModel.sendTextOrControl("$inputBuffer\n")
                        inputBuffer = ""
                    }
                ),
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = {
                    val clip = clipboard.getText()?.text
                    if (!clip.isNullOrEmpty()) {
                        viewModel.sendTextOrControl(clip)
                    }
                }
            ) {
                Text("PASTE", color = theme.accent, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
            IconButton(
                onClick = {
                    viewModel.sendTextOrControl("$inputBuffer\n")
                    inputBuffer = ""
                },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(Icons.Default.Send, contentDescription = "Run", tint = theme.accent, modifier = Modifier.size(18.dp))
            }
        }

        ExtraKeysRow(
            theme = theme,
            keys = extraKeys,
            ctrlActive = ctrlActive,
            altActive = altActive,
            fnActive = fnActive,
            onToggleCtrl = { viewModel.toggleCtrl() },
            onToggleAlt = { viewModel.toggleAlt() },
            onToggleFn = { viewModel.toggleFn() },
            onSendKey = { seq -> viewModel.sendSpecialKey(seq) }
        )
    }

    renameIndex?.let { idx ->
        AlertDialog(
            onDismissRequest = { renameIndex = null },
            title = { Text("Rename Session") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Session name") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameSession(idx, renameText)
                    renameIndex = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameIndex = null }) { Text("Cancel") }
            }
        )
    }

    if (showAllTerminals) {
        AlertDialog(
            onDismissRequest = { showAllTerminals = false },
            title = { Text("All Terminals (${sessions.size})") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.createNewSession()
                    showAllTerminals = false
                }) { Text("Create New") }
            },
            dismissButton = {
                TextButton(onClick = { showAllTerminals = false }) { Text("Dismiss") }
            }
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalScroll = rememberLazyListState(),
                contentPadding = PaddingValues(8.dp),
            ) {
                items(sessions.size) { index ->
                    val session = sessions[index]
                    val isActive = index == activeIndex
                    val title by session.title.collectAsState()
                    val isProot by session.isLinuxProot.collectAsState()
                    val isRunning by session.isRunning.collectAsState()
                    val mode = if (isProot) "Debian PRoot" else "Shell"
                    val status = if (isRunning) "Running" else "Exited"

                    Surface(
                        color = theme.surface,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable {
                            viewModel.selectSession(index)
                            showAllTerminals = false
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "● $title",
                                color = if (isActive) theme.accent else theme.foreground,
                                fontSize = 12.sp,
                            )
                            Text(
                                text = "$mode • $status",
                                color = theme.foreground.copy(alpha = 0.7f),
                                fontSize = 11.sp,
                            )
                            if (sessions.size > 1) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Rename",
                                    tint = theme.foreground.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable {
                                            renameIndex = index
                                            showAllTerminals = false
                                        }
                                )
                                if (sessions.size > 1) {
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Close",
                                        tint = theme.foreground.copy(alpha = 0.6f),
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clickable {
                                                viewModel.closeSession(index)
                                                showAllTerminals = false
                                            }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtraKeysRow(
    theme: TerminalTheme,
    keys: List<ExtraKeySpec>,
    ctrlActive: Boolean,
    altActive: Boolean,
    fnActive: Boolean,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onToggleFn: () -> Unit,
    onSendKey: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(theme.background)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        keys.forEach { spec ->
            val isHighlighted = (spec.label == "CTRL" && ctrlActive) ||
                (spec.label == "ALT" && altActive) ||
                (spec.label == "FN" && fnActive)

            Surface(
                color = if (isHighlighted) theme.accent else theme.surface,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.clickable {
                    when (spec.label) {
                        "CTRL" -> onToggleCtrl()
                        "ALT" -> onToggleAlt()
                        "FN" -> onToggleFn()
                        else -> spec.sequence?.let(onSendKey)
                    }
                }
            ) {
                Text(
                    text = spec.label,
                    color = if (isHighlighted) theme.background else theme.foreground,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}
