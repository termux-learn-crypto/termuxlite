package com.termuxlite.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.viewinterop.AndroidView
import com.termuxlite.app.terminal.ClipboardHistoryManager
import com.termuxlite.app.terminal.TerminalFontFamily
import com.termuxlite.app.terminal.TerminalSession
import com.termuxlite.app.terminal.TerminalTheme
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.ExtraKeySpec
import com.termuxlite.app.viewmodel.TerminalViewModel
import android.content.res.Configuration
import android.widget.Toast
import kotlinx.coroutines.launch
import java.io.File

private val localUrlRegex = Regex(
    """https?://(?:localhost|127\.0\.0\.1|0\.0\.0\.0)(?::\d+)?(?:/[^\s"'<>)]*)?"""
)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
@Composable
fun TerminalScreen(viewModel: TerminalViewModel, isSplashVisible: Boolean = false) {
    val sessions by viewModel.sessions.collectAsState()
    val activeIndex by viewModel.activeIndex.collectAsState()
    val theme by viewModel.theme.collectAsState()
    val fontSizeSp by viewModel.fontSizeSp.collectAsState()
    val fontFamilyEnum by viewModel.fontFamily.collectAsState()
    val ctrlActive by viewModel.ctrlActive.collectAsState()
    val altActive by viewModel.altActive.collectAsState()
    val fnActive by viewModel.fnActive.collectAsState()
    val extraKeys by viewModel.extraKeys.collectAsState()
    val extraKeysRows by viewModel.extraKeysRows.collectAsState()
    val codeBarEnabled by viewModel.codeBarEnabled.collectAsState()
    val allInOne by viewModel.showAllInOne.collectAsState()
    val hapticsEnabled by viewModel.hapticsEnabled.collectAsState()
    val customFontPath by viewModel.customFontPath.collectAsState()

    val splitModeEnabled by viewModel.splitModeEnabled.collectAsState()
    val splitPrimarySessionId by viewModel.splitPrimarySessionId.collectAsState()
    val secondarySessionId by viewModel.secondarySessionId.collectAsState()
    val focusedSplitSessionId by viewModel.focusedSplitSessionId.collectAsState()
    val activeSession = sessions.getOrNull(activeIndex)
    val primarySplitSession = sessions.firstOrNull { it.id == splitPrimarySessionId }
    val secondarySession = sessions.firstOrNull { it.id == secondarySessionId }
    val revision by activeSession?.renderRevision?.collectAsState() ?: remember { mutableStateOf(0L) }

    val pendingSharedText by viewModel.pendingSharedText.collectAsState()
    val primarySplitRevision by primarySplitSession?.renderRevision?.collectAsState() ?: remember { mutableStateOf(0L) }
    val secondaryRevision by secondarySession?.renderRevision?.collectAsState() ?: remember { mutableStateOf(0L) }

    LaunchedEffect(sessions, splitPrimarySessionId, secondarySessionId, focusedSplitSessionId, splitModeEnabled) {
        viewModel.ensureSplitState()
    }

    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchMatchLabel by remember { mutableStateOf("0/0") }
    var terminalViewRef by remember { mutableStateOf<RealTerminalView?>(null) }

    LaunchedEffect(isSplashVisible, terminalViewRef) {
        val view = terminalViewRef
        if (isSplashVisible) {
            view?.let {
                val imm = it.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                imm?.hideSoftInputFromWindow(it.windowToken, 0)
            }
        } else if (view != null) {
            view.post {
                view.requestFocus()
                val imm = view.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                imm?.showSoftInput(view, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }
    var renameIndex by remember { mutableStateOf<Int?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showAllTerminals by remember { mutableStateOf(false) }
    var showGitPanel by remember { mutableStateOf(false) }
    var gitCommitMessage by remember { mutableStateOf("") }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var infoDialogTitle by remember { mutableStateOf<String?>(null) }
    var infoDialogMessage by remember { mutableStateOf<String?>(null) }
    var showSshDialog by remember { mutableStateOf(false) }
    var sshTarget by remember { mutableStateOf("") }
    var showSnippets by remember { mutableStateOf(false) }
    var showClipboardSheet by remember { mutableStateOf(false) }
    var clipboardHistory by remember { mutableStateOf(listOf<String>()) }
    var detectedPort by remember { mutableStateOf<Int?>(null) }
    var dismissedPort by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(revision) {
        val port = detectLocalListeningPort()
        if (port == null) {
            detectedPort = null
        } else if (port != dismissedPort) {
            detectedPort = port
        }
    }

    BackHandler(enabled = showOverflowMenu || showGitPanel || showClipboardSheet || showSnippets || searchVisible || splitModeEnabled) {
        when {
            showOverflowMenu -> showOverflowMenu = false
            showGitPanel -> showGitPanel = false
            showClipboardSheet -> showClipboardSheet = false
            showSnippets -> showSnippets = false
            searchVisible -> {
                searchQuery = ""
                searchMatchLabel = "0/0"
                terminalViewRef?.clearSearch()
                searchVisible = false
            }
            splitModeEnabled -> viewModel.toggleSplitMode()
        }
    }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current

    fun performHaptic() {
        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    val composeFontFamily = remember(fontFamilyEnum, customFontPath) {
        val customFile = customFontPath?.let { File(it) }
        if (customFile != null && customFile.exists()) {
            runCatching { FontFamily(Font(customFile)) }.getOrDefault(FontFamily.Monospace)
        } else {
            when (fontFamilyEnum) {
                TerminalFontFamily.MONOSPACE -> FontFamily.Monospace
                TerminalFontFamily.SANS_SERIF -> FontFamily.SansSerif
                TerminalFontFamily.SERIF -> FontFamily.Serif
            }
        }
    }

    val detectedUrl = remember(revision, activeSession) {
        val lines = activeSession?.emulator?.buffer?.toPlainTextLines().orEmpty()
        val tail = lines.takeLast(80).joinToString("\n")
        localUrlRegex.findAll(tail).lastOrNull()?.value
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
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
                            event.key == Key.Enter || event.key == Key.NumPadEnter -> {
                                viewModel.handleEnterKey()
                                true
                            }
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
            // Compact top bar: session tabs + quick actions (menu is the floating overlay)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF111827))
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
                }

                IconButton(onClick = { viewModel.createNewSession() }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Add, contentDescription = "New Session", tint = theme.accent, modifier = Modifier.size(18.dp))
                }
                // Reserve room for the floating Menu button so it never covers the tab bar actions.
                Spacer(modifier = Modifier.width(46.dp))
            }

            // Search bar is rendered as a floating overlay below status bar.

            // URL quick-open banner (local dev servers)
            if (!allInOne && detectedUrl != null) {
                val normalizedUrl = detectedUrl.replace("0.0.0.0", "127.0.0.1")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(theme.accent.copy(alpha = 0.15f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Local server: $detectedUrl",
                        color = theme.foreground,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.openBrowser(normalizedUrl) }) { Text("Open", color = theme.accent, fontSize = 11.sp) }
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalizedUrl))) }
                    }) { Text("External", color = theme.accent, fontSize = 11.sp) }
                    TextButton(onClick = { clipboard.setText(AnnotatedString(detectedUrl)) }) {
                        Text("Copy", color = theme.accent, fontSize = 11.sp)
                    }
                }
            }

            if (allInOne) {
                AllInOneGrid(
                    sessions = sessions,
                    activeIndex = activeIndex,
                    theme = theme,
                    fontFamily = composeFontFamily,
                    fontSize = fontSizeSp,
                    modifier = Modifier.weight(1f),
                    onSelect = { viewModel.selectSession(it) }
                )
            } else if (splitModeEnabled && primarySplitSession != null && secondarySession != null && primarySplitSession.id != secondarySession.id) {
                val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                // Keep focus indicator in sync with the actual active session/tab.
                val activeId = activeSession?.id
                val focusedId = when {
                    focusedSplitSessionId == primarySplitSession.id || focusedSplitSessionId == secondarySession.id -> focusedSplitSessionId
                    activeId == primarySplitSession.id || activeId == secondarySession.id -> activeId
                    else -> primarySplitSession.id
                }

                val pane1Title by primarySplitSession.title.collectAsState()
                val pane2Title by secondarySession.title.collectAsState()
                val pane1Focused = primarySplitSession.id == focusedId
                val pane2Focused = secondarySession.id == focusedId
                var pane1ViewRef by remember { mutableStateOf<RealTerminalView?>(null) }
                var pane2ViewRef by remember { mutableStateOf<RealTerminalView?>(null) }

                fun focusPane(paneSession: TerminalSession, view: RealTerminalView?) {
                    viewModel.setFocusedPane(paneSession.id)
                    val target = view
                    if (target != null) {
                        terminalViewRef = target
                        target.requestFocus()
                        val imm = target.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                        imm?.showSoftInput(target, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                    }
                }

                @Composable
                fun PaneHeader(label: String, title: String, focused: Boolean, onClick: () -> Unit) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .background(if (focused) Color(0xFF1E293B) else Color(0xFF0F172A))
                            .clickable { onClick() }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(if (focused) Color(0xFF38BDF8) else Color(0xFF64748B), RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "$label • ${title.ifBlank { "session" }}",
                            color = if (focused) Color(0xFFE2E8F0) else Color(0xFF94A3B8),
                            fontSize = 10.sp,
                            maxLines = 1
                        )
                    }
                }

                @Composable
                fun PaneTerminal(
                    paneSession: TerminalSession,
                    paneRevision: Long,
                    isFocused: Boolean,
                    onViewReady: (RealTerminalView) -> Unit,
                    modifier: Modifier
                ) {
                    Box(
                        modifier = modifier
                            .clipToBounds()
                            .background(theme.background)
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                RealTerminalView(ctx).apply {
                                    this.viewModel = viewModel
                                    this.session = paneSession
                                    this.terminalTheme = theme
                                    this.fontSizeSp = fontSizeSp
                                    this.onFontSizeChanged = { viewModel.setFontSize(it) }
                                    this.onPaneTouched = {
                                        viewModel.setFocusedPane(paneSession.id)
                                        terminalViewRef = this
                                        requestFocus()
                                    }
                                    onViewReady(this)
                                    if (isFocused) terminalViewRef = this
                                    attachSession(paneSession)
                                    postInvalidate()
                                }
                            },
                            update = { view ->
                                onViewReady(view)
                                if (isFocused) terminalViewRef = view
                                view.viewModel = viewModel
                                view.onPaneTouched = {
                                    viewModel.setFocusedPane(paneSession.id)
                                    terminalViewRef = view
                                    view.requestFocus()
                                }
                                if (view.session !== paneSession) {
                                    view.session = paneSession
                                    view.postInvalidate()
                                }
                                // Also ensure grid/PTY is synced for split attachment.
                                view.attachSession(paneSession)
                                view.terminalTheme = theme
                                if (view.fontSizeSp != fontSizeSp) view.fontSizeSp = fontSizeSp
                                view.onFontSizeChanged = { viewModel.setFontSize(it) }
                                if (isFocused && searchVisible) {
                                    searchMatchLabel = view.setSearchQuery(searchQuery)
                                } else {
                                    view.clearSearch()
                                    if (isFocused) searchMatchLabel = "0/0"
                                }
                                view.notifyRevisionChanged()
                                paneRevision.let { /* recompose trigger */ }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                if (isLandscape) {
                    Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        Column(modifier = Modifier.weight(1f).fillMaxSize().clipToBounds()) {
                            PaneHeader("Pane 1", pane1Title, pane1Focused) { focusPane(primarySplitSession, pane1ViewRef) }
                            PaneTerminal(primarySplitSession, primarySplitRevision, pane1Focused, onViewReady = { pane1ViewRef = it }, modifier = Modifier.fillMaxWidth().weight(1f))
                        }
                        Box(modifier = Modifier.width(2.dp).fillMaxSize().background(Color(0xFF334155)))
                        Column(modifier = Modifier.weight(1f).fillMaxSize().clipToBounds()) {
                            PaneHeader("Pane 2", pane2Title, pane2Focused) { focusPane(secondarySession, pane2ViewRef) }
                            PaneTerminal(secondarySession, secondaryRevision, pane2Focused, onViewReady = { pane2ViewRef = it }, modifier = Modifier.fillMaxWidth().weight(1f))
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        Column(modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                            PaneHeader("Pane 1", pane1Title, pane1Focused) { focusPane(primarySplitSession, pane1ViewRef) }
                            PaneTerminal(primarySplitSession, primarySplitRevision, pane1Focused, onViewReady = { pane1ViewRef = it }, modifier = Modifier.fillMaxWidth().weight(1f))
                        }
                        Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(Color(0xFF334155)))
                        Column(modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                            PaneHeader("Pane 2", pane2Title, pane2Focused) { focusPane(secondarySession, pane2ViewRef) }
                            PaneTerminal(secondarySession, secondaryRevision, pane2Focused, onViewReady = { pane2ViewRef = it }, modifier = Modifier.fillMaxWidth().weight(1f))
                        }
                    }
                }
            } else {
                // Real terminal viewport: direct keyboard input + cell-grid canvas renderer.
                AndroidView(
                    factory = { ctx ->
                        RealTerminalView(ctx).apply {
                            this.viewModel = viewModel
                            attachSession(activeSession)
                            this.terminalTheme = theme
                            this.fontSizeSp = fontSizeSp
                            this.onFontSizeChanged = { viewModel.setFontSize(it) }
                            terminalViewRef = this
                            setOnClickListener {
                                requestFocus()
                                (ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                                    ?.showSoftInput(this, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                            }
                            postInvalidateOnAnimation()
                        }
                    },
                    update = { view ->
                        terminalViewRef = view
                        view.viewModel = viewModel
                        view.attachSession(activeSession)
                        view.terminalTheme = theme
                        if (view.fontSizeSp != fontSizeSp) view.fontSizeSp = fontSizeSp
                        view.onFontSizeChanged = { viewModel.setFontSize(it) }
                        if (searchVisible) {
                            searchMatchLabel = view.setSearchQuery(searchQuery)
                        } else {
                            view.clearSearch()
                            searchMatchLabel = "0/0"
                        }
                        // Redraw on terminal output revisions.
                        revision.let { view.notifyRevisionChanged() }
                        view.postInvalidateOnAnimation()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }


            pendingSharedText?.let { shared ->
                val hasDangerous = shared.any { ch ->
                    ch == '\n' || ch == '\r' || ch == '\u001B' || (ch.code < 0x20 && ch != '\t') || ch.code == 0x7F
                }
                val preview = buildString {
                    val limit = 2000
                    val slice = shared.take(limit)
                    slice.forEach { ch ->
                        when (ch) {
                            '\n' -> append("⏎\\n")
                            '\r' -> append("␍")
                            '\t' -> append("⇥")
                            '\u001B' -> append("\\x1b")
                            else -> if ((ch.code < 0x20) || ch.code == 0x7F) append("\\x%02x".format(ch.code)) else append(ch)
                        }
                    }
                    if (shared.length > limit) append("\\n… (truncated in preview)")
                }
                AlertDialog(
                    onDismissRequest = { viewModel.clearPendingSharedText() },
                    containerColor = theme.surface,
                    titleContentColor = theme.foreground,
                    textContentColor = theme.foreground,
                    title = { Text("Shared Text Received") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Text came from another app and was NOT sent to the terminal automatically.", fontSize = 12.sp)
                            if (hasDangerous) {
                                Text(
                                    "Warning: This text contains multiple lines or control/escape sequences that could run commands if pasted directly.",
                                    color = Color(0xFFFFB74D),
                                    fontSize = 12.sp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .background(Color(0xFF0F172A), RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                Text(preview, color = Color(0xFFE2E8F0), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(shared))
                            ClipboardHistoryManager.add(context, shared)
                            viewModel.clearPendingSharedText()
                            Toast.makeText(context, "Copied to clipboard — paste manually when ready", Toast.LENGTH_SHORT).show()
                        }) { Text("Copy to Clipboard", color = theme.accent) }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.clearPendingSharedText() }) { Text("Dismiss", color = theme.foreground) }
                    }
                )
            }

            if (showSshDialog) {
                AlertDialog(
                    onDismissRequest = { showSshDialog = false },
                    containerColor = theme.surface,
                    titleContentColor = theme.foreground,
                    textContentColor = theme.foreground,
                    title = { Text("SSH") },
                    text = {
                        OutlinedTextField(
                            value = sshTarget,
                            onValueChange = { sshTarget = it },
                            singleLine = true,
                            label = { Text("user@host (optional port: user@host -p 22)") }
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val target = sshTarget.trim()
                            if (target.isNotEmpty()) viewModel.sendTextOrControl("ssh $target\n")
                            showSshDialog = false
                        }) { Text("Connect", color = theme.accent) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showSshDialog = false }) { Text("Cancel", color = theme.foreground) }
                    }
                )
            }

            infoDialogTitle?.let { title ->
                AlertDialog(
                    onDismissRequest = { infoDialogTitle = null; infoDialogMessage = null },
                    containerColor = theme.surface,
                    titleContentColor = theme.foreground,
                    textContentColor = theme.foreground,
                    title = { Text(title) },
                    text = { Text(infoDialogMessage.orEmpty(), fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                    confirmButton = {
                        TextButton(onClick = { infoDialogTitle = null; infoDialogMessage = null }) { Text("OK", color = theme.accent) }
                    }
                )
            }

            if (codeBarEnabled) {
                CodeKeysRow(
                    theme = theme,
                    keys = com.termuxlite.app.viewmodel.ExtraKeysConfig.codeKeys,
                    onSendKey = { seq ->
                        performHaptic()
                        viewModel.sendTextOrControl(seq)
                    }
                )
            }

            ExtraKeysRow(
                theme = theme,
                keys = extraKeys,
                rows = extraKeysRows,
                ctrlActive = ctrlActive,
                altActive = altActive,
                fnActive = fnActive,
                onToggleCtrl = { performHaptic(); viewModel.toggleCtrl() },
                onToggleAlt = { performHaptic(); viewModel.toggleAlt() },
                onToggleFn = { performHaptic(); viewModel.toggleFn() },
                onSendKey = { seq ->
                    performHaptic()
                    viewModel.sendSpecialKey(seq)
                }
            )
        }

        // Always-visible menu: drawn as a child of the root Box AFTER the terminal
        // Column, so Compose places it on top of the AndroidView instead of behind it.
        Box(
            modifier = Modifier
                .statusBarsPadding()
                .padding(top = 6.dp, end = 6.dp)
                .align(Alignment.TopEnd)
        ) {
            IconButton(
                onClick = { showOverflowMenu = true },
                modifier = Modifier
                    .size(40.dp)
                    .background(Color(0xAA1E242B), RoundedCornerShape(20.dp))
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Menu",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            // This Material3 version has no containerColor parameter on DropdownMenu,
            // so provide a dark surface locally via the color scheme.
            MaterialTheme(
                colorScheme = MaterialTheme.colorScheme.copy(
                    surface = Color(0xFF1E242B),
                    surfaceContainer = Color(0xFF1E242B),
                    onSurface = Color.White
                )
            ) {
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("New Session", color = Color.White) },
                        onClick = { showOverflowMenu = false; viewModel.createNewSession() }
                    )
                    DropdownMenuItem(
                        text = { Text("Sessions", color = Color.White) },
                        onClick = { showOverflowMenu = false; showAllTerminals = true }
                    )
                    DropdownMenuItem(
                        text = { Text(if (splitModeEnabled) "Exit Split" else "Split Screen", color = Color.White) },
                        onClick = { showOverflowMenu = false; viewModel.toggleSplitMode() }
                    )
                    DropdownMenuItem(
                        text = { Text("SSH Manager", color = Color.White) },
                        onClick = { showOverflowMenu = false; viewModel.navigate(AppDestination.SSH_MANAGER) }
                    )
                    DropdownMenuItem(
                        text = { Text("Find", color = Color.White) },
                        onClick = { showOverflowMenu = false; searchVisible = true }
                    )
                    DropdownMenuItem(
                        text = { Text("Clipboard", color = Color.White) },
                        onClick = {
                            showOverflowMenu = false
                            ClipboardHistoryManager.captureSystemClipboard(context)
                            clipboardHistory = ClipboardHistoryManager.getHistory(context)
                            showClipboardSheet = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Snippets", color = Color.White) },
                        onClick = { showOverflowMenu = false; showSnippets = true }
                    )
                    DropdownMenuItem(
                        text = { Text("Packages", color = Color.White) },
                        onClick = { showOverflowMenu = false; viewModel.navigate(AppDestination.PACKAGES) }
                    )
                    DropdownMenuItem(
                        text = { Text("Files", color = Color.White) },
                        onClick = { showOverflowMenu = false; viewModel.navigate(AppDestination.FILES) }
                    )
                    DropdownMenuItem(
                        text = { Text("Settings", color = Color.White) },
                        onClick = { showOverflowMenu = false; viewModel.navigate(AppDestination.SETTINGS) }
                    )
                    DropdownMenuItem(
                        text = { Text("Clear", color = Color.White) },
                        onClick = {
                            showOverflowMenu = false
                            activeSession?.clearScreen()
                            terminalViewRef?.resetViewportToBottom()
                            terminalViewRef?.postInvalidate()
                        }
                    )
                    if (sessions.size > 1) {
                        DropdownMenuItem(
                            text = { Text("Close Session", color = Color.White) },
                            onClick = { showOverflowMenu = false; viewModel.closeSession(activeIndex) }
                        )
                    }
                }
            }
        }

        if (searchVisible) {
            Surface(
                color = Color(0xEE1E242B),
                shape = RoundedCornerShape(10.dp),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 8.dp, top = 6.dp, end = 56.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            searchMatchLabel = terminalViewRef?.setSearchQuery(it) ?: "0/0"
                        },
                        textStyle = TextStyle(color = Color.White, fontFamily = composeFontFamily, fontSize = 13.sp),
                        cursorBrush = SolidColor(theme.accent),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (searchQuery.isEmpty()) Text("Find in scrollback...", color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
                            inner()
                        }
                    )
                    Text(searchMatchLabel, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 6.dp))
                    IconButton(onClick = { searchMatchLabel = terminalViewRef?.jumpToPrevMatch() ?: searchMatchLabel }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Prev", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { searchMatchLabel = terminalViewRef?.jumpToNextMatch() ?: searchMatchLabel }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = {
                        searchQuery = ""
                        searchMatchLabel = "0/0"
                        terminalViewRef?.clearSearch()
                        searchVisible = false
                    }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        detectedPort?.let { port ->
            Surface(
                color = Color(0xE61E242B),
                shape = RoundedCornerShape(20.dp),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 96.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Open :$port",
                        color = Color(0xFF7EE787),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            val url = "http://127.0.0.1:$port"
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        }
                    )
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { dismissedPort = port; detectedPort = null }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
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
        Dialog(onDismissRequest = { showAllTerminals = false }) {
            Surface(color = theme.surface, shape = RoundedCornerShape(12.dp)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "All Terminals (${sessions.size})",
                        color = theme.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                color = theme.background,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.selectSession(index)
                                        showAllTerminals = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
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
                                    }
                                    IconButton(onClick = {
                                        renameIndex = index
                                        showAllTerminals = false
                                    }, modifier = Modifier.size(28.dp)) {
                                        Icon(
                                            imageVector = Icons.Default.Code,
                                            contentDescription = "Rename",
                                            tint = theme.foreground.copy(alpha = 0.6f),
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    TextButton(onClick = {
                                        viewModel.duplicateSession(index)
                                        showAllTerminals = false
                                    }) {
                                        Text("Dup", color = theme.accent, fontSize = 10.sp)
                                    }
                                    if (sessions.size > 1) {
                                        IconButton(onClick = {
                                            viewModel.closeSession(index)
                                            showAllTerminals = false
                                        }, modifier = Modifier.size(28.dp)) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Close",
                                                tint = theme.foreground.copy(alpha = 0.6f),
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showAllTerminals = false }) {
                            Text("Dismiss", color = theme.foreground)
                        }
                        TextButton(onClick = {
                            viewModel.createNewSession()
                            showAllTerminals = false
                        }) {
                            Text("Create New", color = theme.accent)
                        }
                    }
                }
            }
        }
    }

    if (showGitPanel) {
        AlertDialog(
            onDismissRequest = { showGitPanel = false },
            title = { Text("Git — ${viewModel.envManager.homeDir.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        viewModel.toShellPath(viewModel.envManager.homeDir),
                        color = theme.foreground.copy(alpha = 0.7f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("status" to "Status", "diff" to "Diff", "log --oneline -15" to "Log").forEach { (cmd, label) ->
                            Button(
                                onClick = {
                                    viewModel.runGitCommand(viewModel.envManager.homeDir, cmd)
                                    showGitPanel = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = theme.surface)
                            ) { Text(label, color = theme.foreground, fontSize = 11.sp) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("pull" to "Pull", "push" to "Push").forEach { (cmd, label) ->
                            Button(
                                onClick = {
                                    viewModel.runGitCommand(viewModel.envManager.homeDir, cmd)
                                    showGitPanel = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = theme.surface)
                            ) { Text(label, color = theme.foreground, fontSize = 11.sp) }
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
                            viewModel.runGitCommitAll(viewModel.envManager.homeDir, gitCommitMessage)
                            showGitPanel = false
                        },
                        enabled = gitCommitMessage.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                    ) { Text("Commit all changes", color = theme.background) }
                }
            },
            confirmButton = { TextButton(onClick = { showGitPanel = false }) { Text("Close") } }
        )
    }
    if (showSnippets) {
        SnippetsSheet(viewModel = viewModel, theme = theme, onDismiss = { showSnippets = false })
    }

    if (showClipboardSheet) {
        Dialog(onDismissRequest = { showClipboardSheet = false }) {
            Surface(
                color = Color(0xFF1E242B),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Clipboard History", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            ClipboardHistoryManager.clear(context)
                            clipboardHistory = emptyList()
                        }) { Text("Clear All", color = Color(0xFFFF8A80), fontSize = 12.sp) }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (clipboardHistory.isEmpty()) {
                        Text("No copied items yet.", color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, modifier = Modifier.padding(vertical = 16.dp))
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(clipboardHistory.size) { idx ->
                                val item = clipboardHistory[idx]
                                Surface(color = Color(0xFF11161D), shape = RoundedCornerShape(10.dp)) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                        Text(
                                            text = item.replace("\n", "⏎"),
                                            color = Color.White.copy(alpha = 0.9f),
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("${item.length} chars", color = Color.White.copy(alpha = 0.45f), fontSize = 10.sp)
                                            Spacer(Modifier.weight(1f))
                                            TextButton(onClick = {
                                                viewModel.pasteFromClipboardHistory(item)
                                                showClipboardSheet = false
                                            }) { Text("Paste", color = theme.accent, fontSize = 12.sp) }
                                            TextButton(onClick = {
                                                ClipboardHistoryManager.remove(context, item)
                                                clipboardHistory = ClipboardHistoryManager.getHistory(context)
                                            }) { Text("Delete", color = Color(0xFFFF8A80), fontSize = 12.sp) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showClipboardSheet = false }) { Text("Close", color = Color.White) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AllInOneGrid(
    sessions: List<TerminalSession>,
    activeIndex: Int,
    theme: TerminalTheme,
    fontFamily: FontFamily,
    fontSize: Float,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        sessions.forEachIndexed { index, session ->
            val rev by session.renderRevision.collectAsState()
            val isActive = index == activeIndex
            val lines = remember(rev, theme) {
                session.emulator.buffer.renderAnnotatedLines(theme).takeLast(120)
            }
            Surface(
                color = theme.surface,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable { onSelect(index) }
            ) {
                Column(modifier = Modifier.padding(6.dp)) {
                    Text(
                        text = "● Session ${index + 1}" + if (isActive) " (active)" else "",
                        color = if (isActive) theme.accent else theme.foreground.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(lines.size) { i ->
                            Text(
                                text = lines[i],
                                fontFamily = fontFamily,
                                fontSize = (fontSize * 0.8f).sp,
                                lineHeight = (fontSize * 1.1f).sp,
                                softWrap = false,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeKeysRow(
    theme: TerminalTheme,
    keys: List<ExtraKeySpec>,
    onSendKey: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(theme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        keys.forEach { spec ->
            Surface(
                color = theme.background,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.clickable { spec.sequence?.let(onSendKey) }
            ) {
                Text(
                    text = spec.label,
                    color = theme.foreground,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun ExtraKeysRow(
    theme: TerminalTheme,
    keys: List<ExtraKeySpec>,
    rows: Int = 1,
    ctrlActive: Boolean,
    altActive: Boolean,
    fnActive: Boolean,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onToggleFn: () -> Unit,
    onSendKey: (String) -> Unit
) {
    val rowLists = if (rows <= 1 || keys.size <= 8) {
        listOf(keys)
    } else {
        val mid = (keys.size + 1) / 2
        listOf(keys.take(mid), keys.drop(mid))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(theme.background)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        rowLists.forEach { rowKeys ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowKeys.forEach { spec ->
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
    }
}

private fun detectLocalListeningPort(): Int? {
    val preferred = listOf(3000, 5000, 5173, 8000, 8080, 8888)
    val listening = mutableSetOf<Int>()
    fun scan(path: String) {
        val file = java.io.File(path)
        if (!file.canRead()) return
        runCatching {
            file.useLines { lines ->
                lines.drop(1).forEach { line ->
                    val parts = line.trim().split(Regex("\\s+"))
                    if (parts.size < 4) return@forEach
                    val local = parts[1]
                    val state = parts[3]
                    if (state.uppercase() != "0A") return@forEach // LISTEN
                    val portHex = local.substringAfter(':', "")
                    val port = portHex.toIntOrNull(16) ?: return@forEach
                    if (port in 1..65535) listening += port
                }
            }
        }
    }
    scan("/proc/net/tcp")
    scan("/proc/net/tcp6")
    if (listening.isEmpty()) return null
    return preferred.firstOrNull { it in listening } ?: listening.firstOrNull { it in 1024..65535 }
}
