package com.termuxlite.app.terminal

import android.content.Context
import com.termuxlite.app.linux.LinuxEnvironmentManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Process-scoped session manager so terminal sessions survive Activity recreation
 * and continue running while the foreground TerminalService is active.
 */
object SessionManager {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _sessions = MutableStateFlow<List<TerminalSession>>(emptyList())
    val sessions: StateFlow<List<TerminalSession>> = _sessions.asStateFlow()

    private val _activeIndex = MutableStateFlow(0)
    val activeIndex: StateFlow<Int> = _activeIndex.asStateFlow()

    private var counter = 1
    private var envManager: LinuxEnvironmentManager? = null

    /** When enabled, sessions are removed automatically as soon as their shell exits. */
    var autoCloseExitedEnabled: Boolean = false

    /** Optional command written into every freshly created shell. */
    var startupCommand: String? = null

    fun init(context: Context) {
        if (envManager == null) {
            envManager = LinuxEnvironmentManager(context.applicationContext)
        }
        if (_sessions.value.isEmpty()) {
            createNewSession(context.applicationContext)
        }
    }

    fun createNewSession(context: Context): TerminalSession {
        val manager = envManager ?: LinuxEnvironmentManager(context.applicationContext).also { envManager = it }
        val session = TerminalSession(
            id = UUID.randomUUID().toString(),
            initialTitle = "bash ${counter++}",
            envManager = manager
        )
        session.start(serviceScope)
        val updated = _sessions.value + session
        _sessions.value = updated
        _activeIndex.value = updated.lastIndex

        startupCommand?.takeIf { it.isNotBlank() }?.let { cmd ->
            serviceScope.launch {
                delay(1200)
                if (session.isRunning.value) session.write("$cmd\n")
            }
        }

        if (autoCloseExitedEnabled) {
            serviceScope.launch {
                // Wait until the shell has started, then for it to exit.
                session.isRunning.first { it }
                session.isRunning.first { !it }
                if (autoCloseExitedEnabled) {
                    val current = _sessions.value.indexOf(session)
                    if (current >= 0) closeSession(current, context.applicationContext)
                }
            }
        }
        return session
    }

    fun selectSession(index: Int) {
        if (index in _sessions.value.indices) {
            _activeIndex.value = index
        }
    }

    fun renameSession(index: Int, newTitle: String) {
        _sessions.value.getOrNull(index)?.rename(newTitle)
    }

    fun closeSession(index: Int, context: Context) {
        val list = _sessions.value.toMutableList()
        if (index !in list.indices) return
        list[index].close()
        list.removeAt(index)
        if (list.isEmpty()) {
            _sessions.value = emptyList()
            createNewSession(context)
        } else {
            _sessions.value = list
            _activeIndex.value = _activeIndex.value.coerceIn(0, list.lastIndex)
        }
    }

    /**
     * Restarts the session at [index] in place: the old shell is closed and a fresh
     * one is started, preserving the position in the tab bar.
     */
    fun restartSession(index: Int, context: Context) {
        val list = _sessions.value.toMutableList()
        if (index !in list.indices) return
        val old = list[index]
        val manager = envManager ?: old.let { LinuxEnvironmentManager(context.applicationContext).also { m -> envManager = m } }
        old.close()

        val session = TerminalSession(
            id = UUID.randomUUID().toString(),
            initialTitle = "bash ${counter++}",
            envManager = manager
        )
        session.start(serviceScope)
        list[index] = session
        _sessions.value = list
        _activeIndex.value = index

        startupCommand?.takeIf { it.isNotBlank() }?.let { cmd ->
            serviceScope.launch {
                delay(1200)
                if (session.isRunning.value) session.write("$cmd\n")
            }
        }
    }

    fun activeSession(): TerminalSession? = _sessions.value.getOrNull(_activeIndex.value)

    /** True when the indexed session exists and its shell process has exited. */
    fun isSessionExited(index: Int): Boolean = _sessions.value.getOrNull(index)?.isRunning?.value == false

    /**
     * Returns an existing session whose title matches [title], or creates a new one with it.
     * The returned session is selected as active.
     */
    fun getOrCreateNamedSession(title: String, context: Context): TerminalSession {
        val existingIndex = _sessions.value.indexOfFirst { it.title.value == title }
        if (existingIndex >= 0) {
            _activeIndex.value = existingIndex
            return _sessions.value[existingIndex]
        }
        val manager = envManager ?: LinuxEnvironmentManager(context.applicationContext).also { envManager = it }
        val session = TerminalSession(
            id = UUID.randomUUID().toString(),
            initialTitle = title,
            envManager = manager
        )
        session.start(serviceScope)
        val updated = _sessions.value + session
        _sessions.value = updated
        _activeIndex.value = updated.lastIndex

        startupCommand?.takeIf { it.isNotBlank() }?.let { cmd ->
            serviceScope.launch {
                delay(1200)
                if (session.isRunning.value) session.write("$cmd\n")
            }
        }
        return session
    }

    fun closeAll() {
        _sessions.value.forEach { it.close() }
        _sessions.value = emptyList()
    }
}
