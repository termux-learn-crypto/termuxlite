package com.termuxlite.app.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.termuxlite.app.linux.BootstrapState
import com.termuxlite.app.linux.DebianBootstrapManager
import com.termuxlite.app.linux.LinuxEnvironmentManager
import com.termuxlite.app.linux.LinuxEnvironmentStatus
import com.termuxlite.app.service.TerminalService
import com.termuxlite.app.storage.ProjectTemplate
import com.termuxlite.app.storage.StorageManager
import com.termuxlite.app.terminal.CursorStyle
import com.termuxlite.app.terminal.SessionManager
import com.termuxlite.app.terminal.TerminalFontFamily
import com.termuxlite.app.terminal.TerminalSession
import com.termuxlite.app.terminal.TerminalTheme
import com.termuxlite.app.terminal.TerminalThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AppDestination {
    TERMINAL,
    FILES,
    SETTINGS,
    ABOUT,
    BOOTSTRAP,
    EDITOR,
    STORE,
    BROWSER,
    PACKAGES,
    SSH_MANAGER
}

data class ExtraKeySpec(
    val label: String,
    val sequence: String? = null,
    val isModifier: Boolean = false
)

object ExtraKeysConfig {
    val defaultKeys: List<ExtraKeySpec> = listOf(
        ExtraKeySpec("ESC", "\u001B"),
        ExtraKeySpec("TAB", "\t"),
        ExtraKeySpec("CTRL", isModifier = true),
        ExtraKeySpec("ALT", isModifier = true),
        ExtraKeySpec("FN", isModifier = true),
        ExtraKeySpec("^C", "\u0003"),
        ExtraKeySpec("^D", "\u0004"),
        ExtraKeySpec("^Z", "\u001A"),
        ExtraKeySpec("HOME", "\u001B[H"),
        ExtraKeySpec("END", "\u001B[F"),
        ExtraKeySpec("PGUP", "\u001B[5~"),
        ExtraKeySpec("PGDN", "\u001B[6~"),
        ExtraKeySpec("↑", "\u001B[A"),
        ExtraKeySpec("↓", "\u001B[B"),
        ExtraKeySpec("←", "\u001B[D"),
        ExtraKeySpec("→", "\u001B[C"),
        ExtraKeySpec("/", "/"),
        ExtraKeySpec("-", "-"),
        ExtraKeySpec("_", "_"),
        ExtraKeySpec("|", "|"),
        ExtraKeySpec("~", "~"),
        ExtraKeySpec("&", "&"),
        ExtraKeySpec(";", ";"),
        ExtraKeySpec("(", "("),
        ExtraKeySpec(")", ")"),
        ExtraKeySpec("{", "{"),
        ExtraKeySpec("}", "}"),
        ExtraKeySpec("[", "["),
        ExtraKeySpec("]", "]")
    )

    /** Symbols shown when the CODE extra-keys bar is enabled. */
    val codeKeys: List<ExtraKeySpec> = listOf(
        ExtraKeySpec("TAB", "    "),
        ExtraKeySpec("{", "{"),
        ExtraKeySpec("}", "}"),
        ExtraKeySpec("(", "("),
        ExtraKeySpec(")", ")"),
        ExtraKeySpec("[", "["),
        ExtraKeySpec("]", "]"),
        ExtraKeySpec(";", ";"),
        ExtraKeySpec("=", "="),
        ExtraKeySpec("\"", "\""),
        ExtraKeySpec("'", "'"),
        ExtraKeySpec("#", "#"),
        ExtraKeySpec("$", "$"),
        ExtraKeySpec("&", "&"),
        ExtraKeySpec("|", "|"),
        ExtraKeySpec("~", "~"),
        ExtraKeySpec("->", "->"),
        ExtraKeySpec("=>", "=>"),
        ExtraKeySpec("::", "::"),
        ExtraKeySpec("_", "_"),
        ExtraKeySpec("/", "/"),
        ExtraKeySpec("\\", "\\")
    )

    fun mapCtrlKey(ch: Char): Byte? {
        val upper = ch.uppercaseChar()
        if (upper in 'A'..'Z') {
            return (upper.code - 'A'.code + 1).toByte()
        }
        return null
    }
}

class TerminalViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("termuxlite_prefs", Context.MODE_PRIVATE)
    val envManager = LinuxEnvironmentManager(application)
    val bootstrapManager = DebianBootstrapManager(envManager, prefs)
    val storageManager = StorageManager(application)

    val sessions: StateFlow<List<TerminalSession>> = SessionManager.sessions
    val activeIndex: StateFlow<Int> = SessionManager.activeIndex

    private val _splitModeEnabled = MutableStateFlow(false)
    val splitModeEnabled: StateFlow<Boolean> = _splitModeEnabled.asStateFlow()

    private val _splitPrimarySessionId = MutableStateFlow<String?>(null)
    val splitPrimarySessionId: StateFlow<String?> = _splitPrimarySessionId.asStateFlow()

    private val _secondarySessionId = MutableStateFlow<String?>(null)
    val secondarySessionId: StateFlow<String?> = _secondarySessionId.asStateFlow()

    private val _focusedSplitSessionId = MutableStateFlow<String?>(null)
    val focusedSplitSessionId: StateFlow<String?> = _focusedSplitSessionId.asStateFlow()
    val bootstrapState: StateFlow<BootstrapState> = bootstrapManager.state

    private val _destination = MutableStateFlow(
        if (envManager.isBootstrapped()) AppDestination.TERMINAL else AppDestination.BOOTSTRAP
    )
    val destination: StateFlow<AppDestination> = _destination.asStateFlow()

    private val _theme = MutableStateFlow(TerminalThemes.byName(prefs.getString("theme", "Kali Dark") ?: "Kali Dark"))
    val theme: StateFlow<TerminalTheme> = _theme.asStateFlow()

    private val _fontSizeSp = MutableStateFlow(prefs.getFloat("font_size", 13f))
    val fontSizeSp: StateFlow<Float> = _fontSizeSp.asStateFlow()

    private val _fontFamily = MutableStateFlow(
        TerminalFontFamily.entries.firstOrNull { it.name == prefs.getString("font_family", "MONOSPACE") }
            ?: TerminalFontFamily.MONOSPACE
    )
    val fontFamily: StateFlow<TerminalFontFamily> = _fontFamily.asStateFlow()

    private val _cursorStyle = MutableStateFlow(
        CursorStyle.entries.firstOrNull { it.name == prefs.getString("cursor_style", "BLOCK") }
            ?: CursorStyle.BLOCK
    )
    val cursorStyle: StateFlow<CursorStyle> = _cursorStyle.asStateFlow()

    private val _ctrlActive = MutableStateFlow(false)
    val ctrlActive: StateFlow<Boolean> = _ctrlActive.asStateFlow()

    private val _altActive = MutableStateFlow(false)
    val altActive: StateFlow<Boolean> = _altActive.asStateFlow()

    private val _fnActive = MutableStateFlow(false)
    val fnActive: StateFlow<Boolean> = _fnActive.asStateFlow()

    private val _extraKeys = MutableStateFlow(loadExtraKeys())
    val extraKeys: StateFlow<List<ExtraKeySpec>> = _extraKeys.asStateFlow()

    private val _extraKeysRows = MutableStateFlow(prefs.getInt("extra_keys_rows", 1).coerceIn(1, 2))
    val extraKeysRows: StateFlow<Int> = _extraKeysRows.asStateFlow()

    private val _storageNotice = MutableStateFlow<String?>(null)
    val storageNotice: StateFlow<String?> = _storageNotice.asStateFlow()

    // ---- Feature settings -------------------------------------------------

    private val _volumeKeysEnabled = MutableStateFlow(prefs.getBoolean("volume_keys", false))
    val volumeKeysEnabled: StateFlow<Boolean> = _volumeKeysEnabled.asStateFlow()

    private val _codeBarEnabled = MutableStateFlow(prefs.getBoolean("code_bar", false))
    val codeBarEnabled: StateFlow<Boolean> = _codeBarEnabled.asStateFlow()

    private val _showAllInOne = MutableStateFlow(prefs.getBoolean("all_in_one", false))
    val showAllInOne: StateFlow<Boolean> = _showAllInOne.asStateFlow()

    private val _hapticsEnabled = MutableStateFlow(prefs.getBoolean("haptics", true))
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    private val _wakeLockEnabled = MutableStateFlow(prefs.getBoolean("wake_lock", true))
    val wakeLockEnabled: StateFlow<Boolean> = _wakeLockEnabled.asStateFlow()

    private val _autoCloseExited = MutableStateFlow(prefs.getBoolean("auto_close_exited", false))
    val autoCloseExited: StateFlow<Boolean> = _autoCloseExited.asStateFlow()

    private val _startupCommand = MutableStateFlow(prefs.getString("startup_command", "") ?: "")
    val startupCommand: StateFlow<String> = _startupCommand.asStateFlow()

    private val _showKaliBanner = MutableStateFlow(prefs.getBoolean("show_kali_banner", true))
    val showKaliBanner: StateFlow<Boolean> = _showKaliBanner.asStateFlow()

    private val _customFontPath = MutableStateFlow(prefs.getString("custom_font_path", null))
    val customFontPath: StateFlow<String?> = _customFontPath.asStateFlow()

    // ---- Code editor ------------------------------------------------------

    private val _editorFile = MutableStateFlow<File?>(null)
    val editorFile: StateFlow<File?> = _editorFile.asStateFlow()

    private val _editorInitialContent = MutableStateFlow("")
    val editorInitialContent: StateFlow<String> = _editorInitialContent.asStateFlow()

    private val _editorNotice = MutableStateFlow<String?>(null)
    val editorNotice: StateFlow<String?> = _editorNotice.asStateFlow()

    private val _fileManagerStartPath = MutableStateFlow<String?>(null)
    val fileManagerStartPath: StateFlow<String?> = _fileManagerStartPath.asStateFlow()

    // ---- Linux App Store / Toolkit --------------------------------------

    private val _storeInstalling = MutableStateFlow(false)
    val storeInstalling: StateFlow<Boolean> = _storeInstalling.asStateFlow()

    private val _storeLogs = MutableStateFlow("")
    val storeLogs: StateFlow<String> = _storeLogs.asStateFlow()

    private val _storeActivePack = MutableStateFlow<String?>(null)
    val storeActivePack: StateFlow<String?> = _storeActivePack.asStateFlow()

    // ---- 1-Tap Packages -------------------------------------------------

    private val _installingPackage = MutableStateFlow<String?>(null)
    val installingPackage: StateFlow<String?> = _installingPackage.asStateFlow()

    private val _packageInstallLog = MutableStateFlow("")
    val packageInstallLog: StateFlow<String> = _packageInstallLog.asStateFlow()

    private val _installedPackages = MutableStateFlow<Set<String>>(emptySet())
    val installedPackages: StateFlow<Set<String>> = _installedPackages.asStateFlow()

    // ---- In-app browser -------------------------------------------------

    private val _browserUrl = MutableStateFlow("http://127.0.0.1:3000")
    val browserUrl: StateFlow<String> = _browserUrl.asStateFlow()

    // ---- Backup / restore -----------------------------------------------

    private val _backupInProgress = MutableStateFlow(false)
    val backupInProgress: StateFlow<Boolean> = _backupInProgress.asStateFlow()

    private val _backupStatus = MutableStateFlow("")
    val backupStatus: StateFlow<String> = _backupStatus.asStateFlow()

    init {
        SessionManager.init(application)
        SessionManager.autoCloseExitedEnabled = _autoCloseExited.value
        SessionManager.startupCommand = _startupCommand.value.takeIf { it.isNotBlank() }
    }

    // ---- Navigation / bootstrap ------------------------------------------

    fun navigate(dest: AppDestination) {
        _destination.value = dest
    }

    fun startBootstrap(forceReinstall: Boolean = false) {
        viewModelScope.launch {
            val ok = bootstrapManager.startBootstrap(forceReinstall)
            if (ok) {
                SessionManager.closeAll()
                SessionManager.createNewSession(getApplication())
                _destination.value = AppDestination.TERMINAL
            }
        }
    }

    fun skipBootstrapToShell() {
        _destination.value = AppDestination.TERMINAL
    }

    fun getEnvironmentStatus(): LinuxEnvironmentStatus = envManager.getStatus()

    fun selectedDistro() = bootstrapManager.selectedDistro
    fun setSelectedDistro(distro: com.termuxlite.app.linux.DistroType) = bootstrapManager.setSelectedDistro(distro)

    fun switchLinuxDistro() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                SessionManager.closeAll()
                bootstrapManager.clearInstalledRootfs()
            }
            _destination.value = AppDestination.BOOTSTRAP
        }
    }

    // ---- Terminal sessions -----------------------------------------------

    private fun ensureTerminalServiceRunning() {
        val app = getApplication<Application>()
        val intent = Intent(app, TerminalService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            app.startForegroundService(intent)
        } else {
            app.startService(intent)
        }
    }

    fun toggleSplitMode() {
        if (_splitModeEnabled.value) {
            _splitModeEnabled.value = false
            _splitPrimarySessionId.value = null
            _secondarySessionId.value = null
            _focusedSplitSessionId.value = null
            return
        }
        val before = sessions.value
        val previousActiveIdx = activeIndex.value
        val previousActiveId = before.getOrNull(previousActiveIdx)?.id

        if (before.size < 2) {
            createNewSession()
        }
        val updated = sessions.value
        val primaryId = previousActiveId?.takeIf { id -> updated.any { it.id == id } }
            ?: updated.getOrNull(activeIndex.value)?.id
            ?: updated.firstOrNull()?.id
        val secondaryId = updated.firstOrNull { it.id != primaryId }?.id

        if (primaryId != null && secondaryId != null && primaryId != secondaryId) {
            _splitPrimarySessionId.value = primaryId
            _secondarySessionId.value = secondaryId
            _focusedSplitSessionId.value = primaryId
            val primaryIdx = updated.indexOfFirst { it.id == primaryId }
            if (primaryIdx >= 0) SessionManager.selectSession(primaryIdx)
            _splitModeEnabled.value = true
        } else {
            _splitModeEnabled.value = false
            _splitPrimarySessionId.value = null
            _secondarySessionId.value = null
            _focusedSplitSessionId.value = null
        }
    }

    fun setFocusedPane(sessionId: String) {
        val idx = sessions.value.indexOfFirst { it.id == sessionId }
        if (idx >= 0) {
            SessionManager.selectSession(idx)
        }
        if (_splitModeEnabled.value) {
            val isKnown = sessionId == _splitPrimarySessionId.value || sessionId == _secondarySessionId.value
            if (isKnown) {
                _focusedSplitSessionId.value = sessionId
            } else if (idx >= 0) {
                // Keep focus state consistent if caller passed a valid session.
                _focusedSplitSessionId.value = sessionId
            }
        }
        ensureSplitState()
    }

    fun ensureSplitState() {
        if (!_splitModeEnabled.value) return
        val list = sessions.value
        if (list.size <= 1) {
            _splitModeEnabled.value = false
            _splitPrimarySessionId.value = null
            _secondarySessionId.value = null
            _focusedSplitSessionId.value = null
            return
        }

        var primaryId = _splitPrimarySessionId.value
        var secondaryId = _secondarySessionId.value
        val activeId = list.getOrNull(activeIndex.value)?.id

        if (primaryId == null || list.none { it.id == primaryId }) {
            primaryId = activeId ?: list.firstOrNull()?.id
        }
        if (secondaryId == null || list.none { it.id == secondaryId } || secondaryId == primaryId) {
            secondaryId = list.firstOrNull { it.id != primaryId }?.id
        }

        if (primaryId == null || secondaryId == null || primaryId == secondaryId) {
            _splitModeEnabled.value = false
            _splitPrimarySessionId.value = null
            _secondarySessionId.value = null
            _focusedSplitSessionId.value = null
            return
        }

        _splitPrimarySessionId.value = primaryId
        _secondarySessionId.value = secondaryId

        val focused = _focusedSplitSessionId.value
        if (focused != primaryId && focused != secondaryId) {
            _focusedSplitSessionId.value = activeId?.takeIf { it == primaryId || it == secondaryId } ?: primaryId
        }

        // Keep SessionManager active index aligned with focused pane (controls keyboard/extra keys).
        val focusId = _focusedSplitSessionId.value
        if (focusId != null) {
            val focusIdx = list.indexOfFirst { it.id == focusId }
            if (focusIdx >= 0 && focusIdx != activeIndex.value) {
                SessionManager.selectSession(focusIdx)
            }
        }
    }

    fun createNewSession() {
        ensureTerminalServiceRunning()
        SessionManager.createNewSession(getApplication())
        refreshTerminalNotification()
    }

    fun duplicateSession(index: Int) {
        val source = sessions.value.getOrNull(index) ?: return createNewSession()
        val baseName = source.title.value
        ensureTerminalServiceRunning()
        SessionManager.createNewSession(getApplication())
        val newIndex = sessions.value.lastIndex
        if (newIndex >= 0) {
            SessionManager.renameSession(newIndex, "$baseName copy")
            SessionManager.selectSession(newIndex)
        }
        refreshTerminalNotification()
    }

    private fun refreshTerminalNotification() {
        val app = getApplication<Application>()
        runCatching {
            app.startService(
                Intent(app, TerminalService::class.java)
                    .setAction(TerminalService.ACTION_REFRESH_NOTIFICATION)
            )
        }
    }

    fun selectSession(index: Int) {
        SessionManager.selectSession(index)
        if (_splitModeEnabled.value) {
            val id = sessions.value.getOrNull(index)?.id
            if (id != null && (id == _splitPrimarySessionId.value || id == _secondarySessionId.value)) {
                _focusedSplitSessionId.value = id
            }
        }
    }

    fun renameSession(index: Int, name: String) {
        SessionManager.renameSession(index, name)
    }

    fun closeSession(index: Int) {
        SessionManager.closeSession(index, getApplication())
        refreshTerminalNotification()
    }

    fun activeSession(): TerminalSession? = SessionManager.activeSession()

    fun resizeActiveSession(rows: Int, cols: Int) {
        activeSession()?.resize(rows, cols)
    }

    fun restartSession() {
        ensureTerminalServiceRunning()
        SessionManager.restartSession(activeIndex.value, getApplication())
    }

    fun toggleCtrl() {
        _ctrlActive.value = !_ctrlActive.value
    }

    fun toggleAlt() {
        _altActive.value = !_altActive.value
    }

    fun toggleFn() {
        _fnActive.value = !_fnActive.value
    }

    fun sendTextOrControl(text: String) {
        val session = activeSession() ?: return
        if (!session.isRunning.value) {
            // On a dead session, Enter (or any input ending with Enter) restarts it.
            if (text.contains("\n") || text.contains("\r")) restartSession()
            return
        }
        if (_ctrlActive.value && text.length == 1) {
            val ctrlByte = ExtraKeysConfig.mapCtrlKey(text[0])
            if (ctrlByte != null) {
                session.writeBytes(byteArrayOf(ctrlByte))
                _ctrlActive.value = false
                return
            }
        }
        if (_altActive.value) {
            session.write("\u001B$text")
            _altActive.value = false
            return
        }
        session.write(text)
    }

    fun sendSpecialKey(sequence: String) {
        val session = activeSession() ?: return
        if (!session.isRunning.value) {
            if (sequence == "\r" || sequence == "\n") restartSession()
            return
        }
        if (sequence == "\u0003") {
            session.sendSigInt()
        } else if (sequence == "\u001A") {
            session.sendSigTstp()
        } else {
            session.write(sequence)
        }
        _ctrlActive.value = false
        _altActive.value = false
        _fnActive.value = false
    }

    /** Enter on a dead session restarts it; otherwise sends a newline. */
    fun handleEnterKey() {
        val session = activeSession() ?: return
        if (!session.isRunning.value) {
            restartSession()
        } else {
            session.write("\n")
        }
    }

    // ---- Appearance / settings -------------------------------------------

    fun setTheme(newTheme: TerminalTheme) {
        _theme.value = newTheme
        prefs.edit().putString("theme", newTheme.name).apply()
    }

    fun setFontSize(size: Float) {
        val clamped = size.coerceIn(9f, 24f)
        _fontSizeSp.value = clamped
        prefs.edit().putFloat("font_size", clamped).apply()
    }

    fun zoomFontBy(delta: Float) {
        setFontSize(_fontSizeSp.value + delta)
    }

    fun setFontFamily(family: TerminalFontFamily) {
        _fontFamily.value = family
        prefs.edit().putString("font_family", family.name).apply()
    }

    fun setCursorStyle(style: CursorStyle) {
        _cursorStyle.value = style
        prefs.edit().putString("cursor_style", style.name).apply()
    }

    private fun allExtraKeySpecs(): List<ExtraKeySpec> {
        val base = (ExtraKeysConfig.defaultKeys + ExtraKeysConfig.codeKeys)
        val extras = listOf(
            ExtraKeySpec(":", ":"),
            ExtraKeySpec("\"", "\""),
            ExtraKeySpec("'", "'"),
            ExtraKeySpec("^L", "\u000C")
        )
        return (base + extras).distinctBy { it.label + "|" + (it.sequence ?: "") + "|" + it.isModifier }
    }

    private fun loadExtraKeys(): List<ExtraKeySpec> {
        val raw = prefs.getString("extra_keys_layout", null) ?: return ExtraKeysConfig.defaultKeys
        val labels = raw.split("\u001f").map { it.trim() }.filter { it.isNotEmpty() }
        if (labels.isEmpty()) return ExtraKeysConfig.defaultKeys
        val palette = allExtraKeySpecs()
        val mapped = labels.mapNotNull { label -> palette.firstOrNull { it.label == label } }
        return mapped.ifEmpty { ExtraKeysConfig.defaultKeys }
    }

    private fun persistExtraKeys(keys: List<ExtraKeySpec>) {
        prefs.edit().putString("extra_keys_layout", keys.joinToString("\u001f") { it.label }).apply()
    }

    fun toggleExtraKeyEnabled(label: String) {
        val current = _extraKeys.value
        val exists = current.any { it.label == label }
        val next = if (exists) {
            current.filterNot { it.label == label }
        } else {
            val item = allExtraKeySpecs().firstOrNull { it.label == label } ?: return
            current + item
        }
        _extraKeys.value = next
        persistExtraKeys(next)
    }

    fun moveExtraKey(label: String, delta: Int) {
        val current = _extraKeys.value.toMutableList()
        val index = current.indexOfFirst { it.label == label }
        if (index < 0) return
        val target = (index + delta).coerceIn(0, current.lastIndex)
        if (target == index) return
        val item = current.removeAt(index)
        current.add(target, item)
        _extraKeys.value = current
        persistExtraKeys(current)
    }

    fun resetExtraKeys() {
        _extraKeys.value = ExtraKeysConfig.defaultKeys
        persistExtraKeys(_extraKeys.value)
    }

    fun setExtraKeysRows(rows: Int) {
        val clamped = rows.coerceIn(1, 2)
        _extraKeysRows.value = clamped
        prefs.edit().putInt("extra_keys_rows", clamped).apply()
    }

    fun setVolumeKeysEnabled(enabled: Boolean) {
        _volumeKeysEnabled.value = enabled
        prefs.edit().putBoolean("volume_keys", enabled).apply()
    }

    fun setCodeBarEnabled(enabled: Boolean) {
        _codeBarEnabled.value = enabled
        prefs.edit().putBoolean("code_bar", enabled).apply()
    }

    fun setShowAllInOne(enabled: Boolean) {
        _showAllInOne.value = enabled
        prefs.edit().putBoolean("all_in_one", enabled).apply()
    }

    fun setHapticsEnabled(enabled: Boolean) {
        _hapticsEnabled.value = enabled
        prefs.edit().putBoolean("haptics", enabled).apply()
    }

    fun setWakeLockEnabled(enabled: Boolean) {
        _wakeLockEnabled.value = enabled
        prefs.edit().putBoolean("wake_lock", enabled).apply()
        val action = if (enabled) TerminalService.ACTION_ACQUIRE_WAKELOCK else TerminalService.ACTION_RELEASE_WAKELOCK
        getApplication<Application>().startService(
            Intent(getApplication<Application>(), TerminalService::class.java).setAction(action)
        )
    }

    fun setAutoCloseExited(enabled: Boolean) {
        _autoCloseExited.value = enabled
        SessionManager.autoCloseExitedEnabled = enabled
        prefs.edit().putBoolean("auto_close_exited", enabled).apply()
    }

    fun setStartupCommand(command: String) {
        _startupCommand.value = command
        SessionManager.startupCommand = command.takeIf { it.isNotBlank() }
        prefs.edit().putString("startup_command", command).apply()
    }

    fun setShowKaliBanner(enabled: Boolean) {
        _showKaliBanner.value = enabled
        prefs.edit().putBoolean("show_kali_banner", enabled).apply()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { applyKaliBannerSetting(enabled) }
        }
    }

    private fun applyKaliBannerSetting(enabled: Boolean) {
        val targets = listOf(
            File(envManager.homeDir, ".hushlogin"),
            File(envManager.rootfsDir, "root/.hushlogin")
        )
        targets.forEach { file ->
            if (enabled) {
                if (file.exists()) file.delete()
            } else {
                file.parentFile?.mkdirs()
                if (!file.exists()) file.writeText("")
            }
        }
    }

    fun openBashrcInEditor() {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching { ensureBashrcExists() }.getOrNull()
            } ?: return@launch
            openFileInEditor(file)
        }
    }

    fun resetBashrcTemplate() {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val f = ensureBashrcExists()
                    val header = """# KaliRootless ~/.bashrc
# Add your shell customizations here.

alias ll='ls -lah'
alias cls='clear'
alias update='apt update && apt upgrade -y'
"""
                    f.writeText(header)
                    f
                }.getOrNull()
            } ?: return@launch
            openFileInEditor(file)
        }
    }

    private fun ensureBashrcExists(): File {
        val file = File(envManager.homeDir, ".bashrc")
        file.parentFile?.mkdirs()
        if (!file.exists()) {
            file.writeText("""# KaliRootless ~/.bashrc
# Add your shell customizations here.
""")
        }
        return file
    }

    fun importCustomFont(uri: Uri) {
        viewModelScope.launch {
            val fontsDir = File(envManager.filesDir, "fonts")
            val result = withContext(Dispatchers.IO) { storageManager.importFont(uri, fontsDir) }
            result.fold(
                onSuccess = { font ->
                    _customFontPath.value = font.absolutePath
                    prefs.edit().putString("custom_font_path", font.absolutePath).apply()
                    _storageNotice.value = "Imported font ${font.name}"
                },
                onFailure = { _storageNotice.value = "Font import failed: ${it.message}" }
            )
        }
    }

    fun clearCustomFont() {
        runCatching {
            File(envManager.filesDir, "fonts").listFiles()?.forEach { runCatching { it.delete() } }
        }
        _customFontPath.value = null
        prefs.edit().remove("custom_font_path").apply()
        _storageNotice.value = "Custom font removed"
    }

    // ---- SAF import / export ----------------------------------------------

    fun importFileToHome(uri: Uri, targetDir: File = envManager.homeDir) {
        viewModelScope.launch {
            val res = storageManager.importDocument(uri, targetDir)
            _storageNotice.value = res.fold(
                onSuccess = { "Imported ${it.name} to ${targetDir.name}/" },
                onFailure = { "Import failed: ${it.message}" }
            )
        }
    }

    fun exportFileFromLinux(sourceFile: File, destUri: Uri) {
        viewModelScope.launch {
            val res = storageManager.exportFile(sourceFile, destUri)
            _storageNotice.value = res.fold(
                onSuccess = { "Exported ${sourceFile.name} successfully" },
                onFailure = { "Export failed: ${it.message}" }
            )
        }
    }

    fun clearStorageNotice() {
        _storageNotice.value = null
    }


    // ---- Linux App Store / Toolkit --------------------------------------
    fun installStorePack(packId: String) {
        if (_storeInstalling.value) return
        viewModelScope.launch {
            _storeInstalling.value = true
            _storeActivePack.value = packId
            _storeLogs.value = "Installing $packId...\n"
            val distro = envManager.getInstalledDistro()
            val aptGuard = """
                set -e
                export DEBIAN_FRONTEND=noninteractive
                printf '#!/bin/sh\nexit 101\n' > /usr/sbin/policy-rc.d && chmod +x /usr/sbin/policy-rc.d
                if [ ! -s /usr/bin/perl ]; then P="${'$'}(ls /usr/bin/perl5.* 2>/dev/null | grep -E 'perl5\.[0-9]+\.[0-9]+${'$'}' | head -n1 || true)"; [ -n "${'$'}P" ] && ln -sf "${'$'}P" /usr/bin/perl || true; fi
                dpkg --configure -a || true
                apt-get update
                DEBIAN_FRONTEND=noninteractive apt-get --fix-broken install -y -o Dpkg::Options::="--force-confdef" -o Dpkg::Options::="--force-confold" || true
                DEBIAN_FRONTEND=noninteractive apt-get full-upgrade -y -o Dpkg::Options::="--force-confdef" -o Dpkg::Options::="--force-confold" || true
            """.trimIndent()
            val command = when (packId) {
                "dev" -> """$aptGuard
DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends -o Dpkg::Options::="--force-confdef" -o Dpkg::Options::="--force-confold" python3 python3-pip nodejs npm git curl build-essential
echo __PACK_DONE__""".trimIndent()
                "security" -> """$aptGuard
DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends -o Dpkg::Options::="--force-confdef" -o Dpkg::Options::="--force-confold" nmap netcat-openbsd sqlmap hydra nikto john binwalk
echo __PACK_DONE__""".trimIndent()
                "metasploit" -> if (distro.key == "kali_rolling") {
                    """$aptGuard
DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends -o Dpkg::Options::="--force-confdef" -o Dpkg::Options::="--force-confold" metasploit-framework
echo __PACK_DONE__""".trimIndent()
                } else {
                    // Do not download/execute remote installer scripts from mutable refs.
                    // Prefer distro package; fail loudly with manual instructions if unavailable.
                    """$aptGuard
if apt-cache show metasploit-framework >/dev/null 2>&1; then
  DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends -o Dpkg::Options::="--force-confdef" -o Dpkg::Options::="--force-confold" metasploit-framework
  echo __PACK_DONE__
else
  echo "metasploit-framework package not available in this distro." >&2
  echo "For safety, automatic remote installer execution is disabled." >&2
  echo "Install manually from a trusted, verified source." >&2
  exit 1
fi""".trimIndent()
                }
                else -> { appendStoreLog("Unknown pack: $packId"); _storeInstalling.value=false; _storeActivePack.value=null; return@launch }
            }
            val ok = withContext(Dispatchers.IO) { runProotCommandStreaming(command) { appendStoreLog(it) } }
            _storeInstalling.value = false
            _storeActivePack.value = null
            appendStoreLog(if (ok) "✅ Pack '$packId' installed." else "❌ Pack '$packId' failed. See logs above.")
        }
    }
    fun clearStoreLogs() { _storeLogs.value = "" }
    private fun appendStoreLog(line: String) { _storeLogs.value = (_storeLogs.value + if (_storeLogs.value.isEmpty()) line else "\n$line").takeLast(16000) }

    // ---- Shared PRoot command helpers ------------------------------------

    private fun buildProotProcess(
        command: String,
        onLine: (String) -> Unit = {}
    ): Process? {
        val proot = envManager.findProotBinary()
        if (proot == null) {
            onLine("PRoot binary not found (libproot.so missing).")
            return null
        }
        if (!envManager.isBootstrapped()) {
            onLine("Linux rootfs is not bootstrapped.")
            return null
        }

        val rootfs = envManager.rootfsDir
        val home = envManager.homeDir
        val tmp = envManager.tmpDir
        val args = mutableListOf(
            proot.absolutePath,
            "-0",
            "--link2symlink",
            "-r", rootfs.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "${home.absolutePath}:/home/termuxlite",
            "-b", "${tmp.absolutePath}:/tmp",
            "-w", "/home/termuxlite",
            "/bin/bash", "-lc", command
        )

        if (File("/sdcard").canRead()) {
            val insertAt = args.indexOf("-w")
            if (insertAt >= 0) {
                args.add(insertAt, "/sdcard:/sdcard")
                args.add(insertAt, "-b")
            }
        }

        return runCatching {
            ProcessBuilder(args)
                .redirectErrorStream(true)
                .apply {
                    environment().apply {
                        this["TERM"] = "xterm-256color"
                        this["COLORTERM"] = "truecolor"
                        this["HOME"] = "/home/termuxlite"
                        this["USER"] = "root"
                        this["LOGNAME"] = "root"
                        this["LANG"] = "C.UTF-8"
                        this["LC_ALL"] = "C.UTF-8"
                        this["TMPDIR"] = "/tmp"
                        this["PROOT_TMP_DIR"] = tmp.absolutePath
                        this["PROOT_NO_SECCOMP"] = "1"
                        this["PROOT_LOADER"] = File(envManager.nativeLibDir, "libproot_loader.so").absolutePath
                        this["PROOT_LOADER_32"] = File(envManager.nativeLibDir, "libproot_loader32.so").absolutePath
                        this["LD_LIBRARY_PATH"] = envManager.nativeLibDir.absolutePath
                        this["PATH"] = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/home/termuxlite/.local/bin:/home/termuxlite/bin"
                        this["DEBIAN_FRONTEND"] = "noninteractive"
                    }
                }
                .start()
        }.getOrElse { e ->
            onLine("Command failed: ${e.message}")
            null
        }
    }

    private fun runProotCommandStreaming(
        command: String,
        onLine: (String) -> Unit = {}
    ): Boolean {
        val proc = buildProotProcess(command, onLine) ?: return false
        return runCatching {
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    onLine(line)
                    line = reader.readLine()
                }
            }
            val code = proc.waitFor()
            onLine("[exit code: $code]")
            code == 0
        }.getOrElse { e ->
            onLine("Command failed: ${e.message}")
            false
        }
    }

    // ---- 1-Tap Packages -------------------------------------------------

    fun refreshInstalledPackages() {
        viewModelScope.launch {
            val installed = withContext(Dispatchers.IO) {
                runCatching {
                    val statusFile = File(envManager.rootfsDir, "var/lib/dpkg/status")
                    if (!statusFile.isFile) return@runCatching emptySet<String>()
                    val names = linkedSetOf<String>()
                    var pkg: String? = null
                    var installedOk = false
                    fun flush() {
                        val p = pkg
                        if (p != null && installedOk) names += p
                        pkg = null
                        installedOk = false
                    }
                    statusFile.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            if (line.isEmpty()) {
                                flush()
                            } else if (line.startsWith("Package:")) {
                                pkg = line.substringAfter(':').trim()
                            } else if (line.startsWith("Status:")) {
                                installedOk = line.contains("install ok installed")
                            }
                        }
                    }
                    flush()
                    names as Set<String>
                }.getOrDefault(emptySet())
            }
            _installedPackages.value = installed
        }
    }

    fun clearPackageInstallLog() {
        _packageInstallLog.value = ""
    }

    private fun appendPackageLog(line: String) {
        val current = _packageInstallLog.value
        val next = if (current.isBlank()) line else current + "\n" + line
        _packageInstallLog.value = if (next.length > 12000) next.takeLast(12000) else next
    }

    fun updatePackageRepos() {
        if (_installingPackage.value != null) return
        viewModelScope.launch {
            _installingPackage.value = "apt update"
            _packageInstallLog.value = "Updating package repositories..."
            val command = """
                set -e
                export DEBIAN_FRONTEND=noninteractive
                apt-get update
            """.trimIndent()
            val ok = withContext(Dispatchers.IO) {
                runProotCommandStreaming(command) { appendPackageLog(it) }
            }
            refreshInstalledPackages()
            _installingPackage.value = null
            appendPackageLog(if (ok) "[repos updated]" else "[update failed]")
        }
    }

    fun installPackage(id: String, aptPackages: String) {
        if (_installingPackage.value != null) return
        viewModelScope.launch {
            _installingPackage.value = id
            _packageInstallLog.value = "Installing $id..."
            val command = """
                set -e
                export DEBIAN_FRONTEND=noninteractive
                printf '#!/bin/sh\nexit 101\n' > /usr/sbin/policy-rc.d && chmod +x /usr/sbin/policy-rc.d
                if [ ! -s /usr/bin/perl ]; then P="${'$'}(ls /usr/bin/perl5.* 2>/dev/null | grep -E 'perl5\.[0-9]+\.[0-9]+${'$'}' | head -n1 || true)"; [ -n "${'$'}P" ] && ln -sf "${'$'}P" /usr/bin/perl || true; fi
                apt-get update
                DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends -o Dpkg::Options::="--force-confdef" -o Dpkg::Options::="--force-confold" $aptPackages
            """.trimIndent()
            val ok = withContext(Dispatchers.IO) {
                runProotCommandStreaming(command) { appendPackageLog(it) }
            }
            refreshInstalledPackages()
            _installingPackage.value = null
            appendPackageLog(if (ok) "[$id installed]" else "[$id failed]")
        }
    }

    fun installCustomPackage(rawName: String) {
        val name = rawName.trim()
        if (name.isEmpty()) return
        // Basic safety: allow common apt package name chars only.
        val safe = name.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (safe.isEmpty() || safe.any { !it.matches(Regex("[A-Za-z0-9.+\\-:]+")) }) {
            _packageInstallLog.value = "Invalid package name. Use letters, numbers, + . - :"
            return
        }
        val aptPackages = safe.joinToString(" ")
        val id = safe.first()
        installPackage(id, aptPackages)
    }

    fun uninstallPackage(id: String, aptPackages: String) {
        if (_installingPackage.value != null) return
        val safe = aptPackages.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (safe.isEmpty() || safe.any { !it.matches(Regex("[A-Za-z0-9.+\\-:]+")) }) {
            _packageInstallLog.value = "Invalid package name."
            return
        }
        val safePkgs = safe.joinToString(" ")
        viewModelScope.launch {
            _installingPackage.value = "remove:$id"
            _packageInstallLog.value = "Uninstalling $id..."
            val command = """
                set -e
                export DEBIAN_FRONTEND=noninteractive
                DEBIAN_FRONTEND=noninteractive apt-get remove -y $safePkgs
            """.trimIndent()
            val ok = withContext(Dispatchers.IO) {
                runProotCommandStreaming(command) { appendPackageLog(it) }
            }
            refreshInstalledPackages()
            _installingPackage.value = null
            appendPackageLog(if (ok) "[$id removed]" else "[$id remove failed]")
        }
    }

    // ---- Browser ----------------------------------------------------------

    fun consumeFileManagerStartPath(): String? {
        val path = _fileManagerStartPath.value
        _fileManagerStartPath.value = null
        return path
    }

    fun openBrowser(url: String? = null) {
        val requested = url ?: _browserUrl.value
        val target = if (requested.isBlank()) "http://127.0.0.1:3000" else requested
        _browserUrl.value = normalizeBrowserUrl(target)
        _destination.value = AppDestination.BROWSER
    }

    fun setBrowserUrl(url: String) {
        _browserUrl.value = normalizeBrowserUrl(url)
    }

    private fun normalizeBrowserUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "http://127.0.0.1:3000"
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    // ---- Snippets / quick commands --------------------------------------

    data class CommandSnippet(
        val id: String,
        val title: String,
        val command: String
    )

    private val _snippets = MutableStateFlow(loadSnippets())
    val snippets: StateFlow<List<CommandSnippet>> = _snippets.asStateFlow()

    private fun defaultSnippets(): List<CommandSnippet> = listOf(
        CommandSnippet("s1", "Update system", "apt update && apt upgrade -y"),
        CommandSnippet("s2", "Nmap localhost", "nmap -sV -sC localhost"),
        CommandSnippet("s3", "Python HTTP server", "python3 -m http.server 8080"),
        CommandSnippet("s4", "IP addresses", "ip a"),
        CommandSnippet("s5", "Listening ports", "ss -tulpn"),
        CommandSnippet("s6", "List files", "ls -la"),
        CommandSnippet("s7", "Disk usage", "df -h"),
        CommandSnippet("s8", "Memory usage", "free -h")
    )

    private fun loadSnippets(): List<CommandSnippet> {
        val raw = prefs.getString("command_snippets_json", null) ?: return defaultSnippets()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            val out = mutableListOf<CommandSnippet>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").trim()
                val command = o.optString("command").trimEnd()
                if (title.isEmpty() || command.isEmpty()) continue
                out += CommandSnippet(o.optString("id", "s${i}_${System.currentTimeMillis()}"), title, command)
            }
            out.ifEmpty { defaultSnippets() }
        }.getOrElse { defaultSnippets() }
    }

    private fun persistSnippets(items: List<CommandSnippet>) {
        val arr = org.json.JSONArray()
        items.forEach { s ->
            arr.put(org.json.JSONObject().apply {
                put("id", s.id)
                put("title", s.title)
                put("command", s.command)
            })
        }
        prefs.edit().putString("command_snippets_json", arr.toString()).apply()
        _snippets.value = items
    }

    fun addOrUpdateSnippet(id: String?, title: String, command: String) {
        val t = title.trim()
        val c = command.trimEnd()
        if (t.isEmpty() || c.isEmpty()) return
        val current = _snippets.value.toMutableList()
        if (id == null) {
            current.add(0, CommandSnippet("s_${System.currentTimeMillis()}", t, c))
        } else {
            val idx = current.indexOfFirst { it.id == id }
            if (idx >= 0) current[idx] = current[idx].copy(title = t, command = c) else current.add(0, CommandSnippet(id, t, c))
        }
        persistSnippets(current)
    }

    fun deleteSnippet(id: String) {
        persistSnippets(_snippets.value.filterNot { it.id == id })
    }

    private val _pendingSharedText = MutableStateFlow<String?>(null)
    val pendingSharedText: StateFlow<String?> = _pendingSharedText.asStateFlow()

    fun queueSharedText(text: String) {
        val capped = if (text.length > 1_000_000) text.take(1_000_000) else text
        _pendingSharedText.value = capped
    }

    fun clearPendingSharedText() {
        _pendingSharedText.value = null
    }

    fun sanitizePastedTextForSession(text: String, bracketed: Boolean): String {
        var sanitized = text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trimEnd('\n')
        // Never allow ESC to break out of bracketed paste or inject terminal controls.
        if (bracketed) {
            sanitized = sanitized.replace("\u001B", "")
        } else {
            // For non-bracketed mode keep printable content but still neutralize ESC.
            sanitized = sanitized.replace("\u001B", "")
        }
        return sanitized
    }

    private fun focusedTerminalSession(): TerminalSession? {
        if (_splitModeEnabled.value) {
            val focusId = _focusedSplitSessionId.value
            if (focusId != null) {
                sessions.value.firstOrNull { it.id == focusId }?.let { return it }
            }
        }
        return activeSession()
    }

    fun pasteSnippet(command: String) {
        val s = sessions.value.getOrNull(activeIndex.value) ?: return
        val bracketed = s.emulator.buffer.bracketedPasteMode
        val sanitized = sanitizePastedTextForSession(command, bracketed)
        if (sanitized.isEmpty()) return
        val payload = if (bracketed) "\u001b[200~$sanitized\u001b[201~" else sanitized
        sendTextOrControl(payload)
    }

    /**
     * User-initiated paste from in-app Clipboard History.
     * Writes sanitized text to the focused terminal session via bounded session queue.
     */
    fun pasteFromClipboardHistory(text: String) {
        val session = focusedTerminalSession() ?: return
        val bracketed = session.emulator.buffer.bracketedPasteMode
        val sanitized = sanitizePastedTextForSession(text, bracketed)
        if (sanitized.isEmpty()) return
        val payload = if (bracketed) "\u001b[200~$sanitized\u001b[201~" else sanitized
        session.write(payload)
    }

    /**
     * External ACTION_SEND only: never auto-write to PTY. Queues text for confirmation dialog.
     */
    fun pasteSharedText(text: String) {
        // Security: never auto-write shared text into PTY. Queue for explicit user action.
        queueSharedText(text)
    }

    fun runSnippet(command: String) {
        val s = sessions.value.getOrNull(activeIndex.value) ?: return
        val sanitized = command.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n')
        if (sanitized.isEmpty()) return
        sendTextOrControl("$sanitized\n")
    }

    // ---- Backup / restore -------------------------------------------------

    fun backupHome() = backupLinux("home")

    fun backupFullLinux() = backupLinux("full")

    private fun backupLinux(type: String) {
        if (_backupInProgress.value) return
        viewModelScope.launch {
            _backupInProgress.value = true
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val name = if (type == "home") "termuxlite-home-backup-$stamp.tar.gz" else "termuxlite-backup-$type-$stamp.tar.gz"
            val dest = "/sdcard/Download/$name"
            _backupStatus.value = "Backing up ($type) to $dest ..."
            val command = if (type == "home") {
                """
                set -e
                mkdir -p /sdcard/Download
                tar -czpf "$dest" -C /home/termuxlite .
                echo __BACKUP_DONE__:$dest
                """.trimIndent()
            } else {
                """
                set -e
                mkdir -p /sdcard/Download
                tar --exclude='./proc/*' --exclude='./sys/*' --exclude='./dev/*' --exclude='./tmp/*' --exclude='./sdcard/*' -czpf "$dest" -C / .
                echo __BACKUP_DONE__:$dest
                """.trimIndent()
            }
            val ok = withContext(Dispatchers.IO) {
                runProotCommandStreaming(command) { line -> _backupStatus.value = line }
            }
            _backupInProgress.value = false
            _backupStatus.value = if (ok) {
                "Backup saved: $dest"
            } else {
                "Backup failed. Check storage permission and logs."
            }
        }
    }

    fun listBackupFiles(): List<File> {
        return File("/sdcard/Download").listFiles()
            ?.filter {
                it.isFile && it.name.endsWith(".tar.gz") &&
                    (it.name.startsWith("termuxlite-backup-") || it.name.startsWith("termuxlite-home-backup-"))
            }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun restoreHomeBackup(file: File) {
        if (_backupInProgress.value) return
        viewModelScope.launch {
            _backupInProgress.value = true
            _backupStatus.value = "Restoring ${file.name}..."
            val command = """
                set -e
                mkdir -p /home/termuxlite
                tar -xzpf ${shellQuote(file.absolutePath)} -C /home/termuxlite
                echo __RESTORE_DONE__
            """.trimIndent()
            val ok = withContext(Dispatchers.IO) {
                runProotCommandStreaming(command) { line -> _backupStatus.value = line }
            }
            _backupInProgress.value = false
            _backupStatus.value = if (ok) "Restore completed: ${file.name}" else "Restore failed: ${file.name}"
        }
    }

    fun restoreHomeBackupFromUri(uri: Uri) {
        if (_backupInProgress.value) return
        viewModelScope.launch {
            _backupInProgress.value = true
            _backupStatus.value = "Importing backup..."
            val temp = withContext(Dispatchers.IO) {
                runCatching {
                    val name = "restore-${System.currentTimeMillis()}.tar.gz"
                    val out = File(getApplication<Application>().cacheDir, name)
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        out.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Could not open selected file")
                    out
                }.getOrNull()
            }
            if (temp == null) {
                _backupInProgress.value = false
                _backupStatus.value = "Restore failed: could not read selected file."
                return@launch
            }
            val command = """
                set -e
                mkdir -p /home/termuxlite
                tar -xzpf ${shellQuote(temp.absolutePath)} -C /home/termuxlite
                echo __RESTORE_DONE__
            """.trimIndent()
            val ok = withContext(Dispatchers.IO) {
                val result = runProotCommandStreaming(command) { line -> _backupStatus.value = line }
                temp.delete()
                result
            }
            _backupInProgress.value = false
            _backupStatus.value = if (ok) "Restore completed from selected backup." else "Restore failed."
        }
    }

    fun createBackup(destFile: File): Result<File> {
        val sources = listOf(envManager.homeDir, envManager.usrDir)
        val result = storageManager.createBackupZip(sources, destFile)
        _storageNotice.value = result.fold(
            onSuccess = { "Backup created: ${it.name}" },
            onFailure = { "Backup failed: ${it.message}" }
        )
        return result
    }

    fun restoreBackup(file: File) {
        val name = file.name.lowercase()
        if (name.endsWith(".tar.gz")) {
            restoreHomeBackup(file)
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                storageManager.restoreFromBackup(file, envManager.filesDir)
            }
            _storageNotice.value = result.fold(
                onSuccess = { "Restored ${file.name}" },
                onFailure = { "Restore failed: ${it.message}" }
            )
        }
    }

    // ---- File / shell helpers ---------------------------------------------

    fun toShellPath(file: File): String {
        val absolute = file.absolutePath
        val homePath = envManager.homeDir.absolutePath
        if (absolute.startsWith(homePath)) {
            return "/home/termuxlite" + absolute.removePrefix(homePath)
        }
        val rootfsPath = envManager.rootfsDir.absolutePath
        if (absolute.startsWith(rootfsPath)) {
            val relative = absolute.removePrefix(rootfsPath)
            return if (relative.isEmpty()) "/" else relative
        }
        return absolute
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun openInEditor(editor: String, file: File) {
        val session = activeSession() ?: return
        session.write("$editor ${shellQuote(toShellPath(file))}\n")
        _destination.value = AppDestination.TERMINAL
    }

    fun openInTerminalEditor(file: File) = openInEditor("nano", file)

    fun openFileInEditor(file: File) {
        viewModelScope.launch {
            val maxBytes = 2L * 1024L * 1024L
            val size = withContext(Dispatchers.IO) { runCatching { file.length() }.getOrDefault(0L) }
            if (size > maxBytes) {
                _storageNotice.value = "File too large to open in editor (${size / 1024} KB). Use nano/vim in terminal."
                return@launch
            }
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    // Quick binary guard: reject if it contains NUL bytes.
                    val bytes = file.readBytes()
                    if (bytes.any { it == 0.toByte() }) {
                        error("Binary file")
                    }
                    bytes.toString(Charsets.UTF_8)
                }.getOrElse { e ->
                    _editorNotice.value = "Could not open ${file.name}: ${e.message}"
                    _storageNotice.value = "Could not open ${file.name}: ${e.message}"
                    return@withContext null
                }
            } ?: return@launch
            _editorFile.value = file
            _editorInitialContent.value = text
            _editorNotice.value = null
            _destination.value = AppDestination.EDITOR
        }
    }

    fun saveEditorContent(text: String): Boolean {
        val file = _editorFile.value ?: return false
        return runCatching {
            file.writeText(text)
            _editorInitialContent.value = text
            _editorNotice.value = "Saved ${file.name}"
            true
        }.getOrElse { e ->
            _editorNotice.value = "Save failed: ${e.message}"
            false
        }
    }

    fun runCodeFile(file: File) {
        val path = shellQuote(toShellPath(file))
        val ext = file.extension.lowercase(Locale.ROOT)
        val command = when (ext) {
            "py" -> "python3 $path"
            "js" -> "node $path"
            "ts" -> "npx tsx $path"
            "sh", "bash" -> "bash $path"
            "rb" -> "ruby $path"
            "pl" -> "perl $path"
            "php" -> "php $path"
            "html", "htm" -> {
                val dir = file.parentFile?.let { shellQuote(toShellPath(it)) } ?: shellQuote("/")
                "python3 -m http.server --directory $dir 8080"
            }
            else -> path
        }
        val session = SessionManager.getOrCreateNamedSession("Run: ${file.name}", getApplication())
        session.write("$command\n")
        _destination.value = AppDestination.TERMINAL
    }

    fun runGitCommand(dir: File, command: String) {
        val allowed = setOf("status -sb", "pull --rebase", "push", "log --oneline -n 20", "branch --show-current")
        val trimmed = command.trim()
        if (trimmed !in allowed) {
            _storageNotice.value = "Blocked unsupported git command."
            return
        }
        val session = SessionManager.getOrCreateNamedSession("git", getApplication())
        session.write("cd ${shellQuote(toShellPath(dir))} && git $trimmed\n")
        _destination.value = AppDestination.TERMINAL
    }

    fun runGitCommitAll(dir: File, message: String) {
        val msg = message.trim().replace("\n", " ").take(200)
        if (msg.isBlank()) return
        val session = SessionManager.getOrCreateNamedSession("git", getApplication())
        session.write("cd ${shellQuote(toShellPath(dir))} && git add -A && git commit -m ${shellQuote(msg)}\n")
        _destination.value = AppDestination.TERMINAL
    }

    fun createProject(template: ProjectTemplate, parent: File, name: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                storageManager.createProject(template, parent, name)
            }
            _storageNotice.value = result.fold(
                onSuccess = { "Created project ${it.name}" },
                onFailure = { "Project creation failed: ${it.message}" }
            )
        }
    }
}
