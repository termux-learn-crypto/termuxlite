package com.termuxlite.app.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.termuxlite.app.linux.BootstrapState
import com.termuxlite.app.linux.DebianBootstrapManager
import com.termuxlite.app.linux.LinuxEnvironmentManager
import com.termuxlite.app.linux.LinuxEnvironmentStatus
import com.termuxlite.app.storage.StorageManager
import com.termuxlite.app.terminal.CursorStyle
import com.termuxlite.app.terminal.SessionManager
import com.termuxlite.app.terminal.TerminalFontFamily
import com.termuxlite.app.terminal.TerminalSession
import com.termuxlite.app.terminal.TerminalTheme
import com.termuxlite.app.terminal.TerminalThemes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

enum class AppDestination {
    TERMINAL,
    FILES,
    SETTINGS,
    ABOUT,
    BOOTSTRAP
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
    val bootstrapManager = DebianBootstrapManager(envManager)
    val storageManager = StorageManager(application)

    val sessions: StateFlow<List<TerminalSession>> = SessionManager.sessions
    val activeIndex: StateFlow<Int> = SessionManager.activeIndex
    val bootstrapState: StateFlow<BootstrapState> = bootstrapManager.state

    private val _destination = MutableStateFlow(
        if (envManager.isBootstrapped()) AppDestination.TERMINAL else AppDestination.BOOTSTRAP
    )
    val destination: StateFlow<AppDestination> = _destination.asStateFlow()

    private val _theme = MutableStateFlow(TerminalThemes.byName(prefs.getString("theme", "Termux Dark") ?: "Termux Dark"))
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

    private val _extraKeys = MutableStateFlow(ExtraKeysConfig.defaultKeys)
    val extraKeys: StateFlow<List<ExtraKeySpec>> = _extraKeys.asStateFlow()

    private val _storageNotice = MutableStateFlow<String?>(null)
    val storageNotice: StateFlow<String?> = _storageNotice.asStateFlow()

    init {
        SessionManager.init(application)
    }

    fun navigate(dest: AppDestination) {
        _destination.value = dest
    }

    fun startBootstrap(forceReinstall: Boolean = false) {
        viewModelScope.launch {
            val ok = bootstrapManager.startBootstrap(forceReinstall)
            if (ok) {
                // Restart active session inside the newly bootstrapped Debian environment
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

    fun createNewSession() {
        SessionManager.createNewSession(getApplication())
    }

    fun selectSession(index: Int) {
        SessionManager.selectSession(index)
    }

    fun renameSession(index: Int, name: String) {
        SessionManager.renameSession(index, name)
    }

    fun closeSession(index: Int) {
        SessionManager.closeSession(index, getApplication())
    }

    fun activeSession(): TerminalSession? = SessionManager.activeSession()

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

    fun setTheme(newTheme: TerminalTheme) {
        _theme.value = newTheme
        prefs.edit().putString("theme", newTheme.name).apply()
    }

    fun setFontSize(size: Float) {
        val clamped = size.coerceIn(9f, 24f)
        _fontSizeSp.value = clamped
        prefs.edit().putFloat("font_size", clamped).apply()
    }

    fun setFontFamily(family: TerminalFontFamily) {
        _fontFamily.value = family
        prefs.edit().putString("font_family", family.name).apply()
    }

    fun setCursorStyle(style: CursorStyle) {
        _cursorStyle.value = style
        prefs.edit().putString("cursor_style", style.name).apply()
    }

    fun toggleExtraKeyEnabled(label: String) {
        val current = _extraKeys.value
        val exists = current.any { it.label == label }
        _extraKeys.value = if (exists) {
            current.filterNot { it.label == label }
        } else {
            val item = ExtraKeysConfig.defaultKeys.firstOrNull { it.label == label } ?: return
            current + item
        }
    }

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

    fun openInEditor(editor: String, file: File) {
        val session = activeSession() ?: return
        val pathForShell = if (file.absolutePath.startsWith(envManager.homeDir.absolutePath)) {
            "/home/termuxlite" + file.absolutePath.removePrefix(envManager.homeDir.absolutePath)
        } else if (file.absolutePath.startsWith(envManager.rootfsDir.absolutePath)) {
            file.absolutePath.removePrefix(envManager.rootfsDir.absolutePath).ifEmpty { "/" }
        } else {
            file.absolutePath
        }
        val escaped = pathForShell.replace("'", "'\\''")
        session.write("$editor '$escaped'\n")
        _destination.value = AppDestination.TERMINAL
    }
}
