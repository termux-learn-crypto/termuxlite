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
    private val lock = Any()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _sessions = MutableStateFlow<List<TerminalSession>>(emptyList())
    val sessions: StateFlow<List<TerminalSession>> = _sessions.asStateFlow()

    private val _activeIndex = MutableStateFlow(0)
    val activeIndex: StateFlow<Int> = _activeIndex.asStateFlow()

    private var counter = 1
    private var envManager: LinuxEnvironmentManager? = null

    /** When enabled, sessions are removed automatically as soon as their shell exits. */
    @Volatile var autoCloseExitedEnabled: Boolean = false

    /** Optional command written into every freshly created shell. */
    @Volatile var startupCommand: String? = null

    fun init(context: Context) {
        if (envManager == null) {
            envManager = LinuxEnvironmentManager(context.applicationContext)
        }
        if (_sessions.value.isEmpty()) {
            createNewSession(context.applicationContext)
        }
    }

    fun createNewSession(context: Context): TerminalSession {
        val session: TerminalSession
        synchronized(lock) {
            val manager = envManager ?: LinuxEnvironmentManager(context.applicationContext).also { envManager = it }
            session = TerminalSession(
                id = UUID.randomUUID().toString(),
                initialTitle = "bash ${counter++}",
                envManager = manager
            )
            session.onRestartRequested = { restartSessionById(session.id, context) }
            session.start(serviceScope)
            val updated = _sessions.value + session
            _sessions.value = updated
            _activeIndex.value = (updated.lastIndex).coerceAtLeast(0)
        }

        startupCommand?.takeIf { it.isNotBlank() }?.let { cmd ->
            serviceScope.launch {
                delay(1200)
                if (session.isRunning.value) session.write("$cmd\n")
            }
        }

        if (autoCloseExitedEnabled) {
            serviceScope.launch {
                runCatching { session.isRunning.first { it } }
                runCatching { session.isRunning.first { !it } }
                if (autoCloseExitedEnabled) {
                    val current = synchronized(lock) { _sessions.value.indexOfFirst { it.id == session.id } }
                    if (current >= 0) closeSession(current, context.applicationContext)
                }
            }
        }
        return session
    }

    fun selectSession(index: Int) {
        synchronized(lock) {
            if (index in _sessions.value.indices) {
                _activeIndex.value = index
            }
        }
    }

    fun renameSession(index: Int, newTitle: String) {
        val session = synchronized(lock) { _sessions.value.getOrNull(index) }
        session?.rename(newTitle)
    }

    fun closeSession(index: Int, context: Context) {
        var shouldCreateReplacement = false
        val removed: TerminalSession?
        synchronized(lock) {
            val list = _sessions.value.toMutableList()
            if (index !in list.indices) return
            removed = list.removeAt(index)
            if (list.isEmpty()) {
                _sessions.value = emptyList()
                _activeIndex.value = 0
                shouldCreateReplacement = true
            } else {
                _sessions.value = list
                _activeIndex.value = _activeIndex.value.coerceIn(0, list.lastIndex)
            }
        }
        // Blocking cleanup outside lock.
        runCatching { removed?.close() }
        if (shouldCreateReplacement) createNewSession(context)
    }

    /**
     * Restarts the session at [index] in place: the old shell is closed and a fresh
     * one is started, preserving the position in the tab bar.
     */
    fun restartSession(index: Int, context: Context) {
        val session: TerminalSession
        val old: TerminalSession
        synchronized(lock) {
            val list = _sessions.value.toMutableList()
            if (index !in list.indices) return
            old = list[index]
            val manager = envManager ?: LinuxEnvironmentManager(context.applicationContext).also { envManager = it }
            session = TerminalSession(
                id = UUID.randomUUID().toString(),
                initialTitle = "bash ${counter++}",
                envManager = manager
            )
            session.onRestartRequested = { restartSessionById(session.id, context) }
            session.start(serviceScope)
            list[index] = session
            _sessions.value = list
            _activeIndex.value = index.coerceIn(0, list.lastIndex)
        }
        // Blocking cleanup outside lock.
        runCatching { old.close() }

        startupCommand?.takeIf { it.isNotBlank() }?.let { cmd ->
            serviceScope.launch {
                delay(1200)
                if (session.isRunning.value) session.write("$cmd\n")
            }
        }
    }

    fun restartSessionById(id: String, context: Context) {
        val idx = synchronized(lock) { _sessions.value.indexOfFirst { it.id == id } }
        if (idx >= 0) restartSession(idx, context)
    }

    fun activeSession(): TerminalSession? = synchronized(lock) {
        val list = _sessions.value
        val idx = _activeIndex.value.coerceIn(0, (list.lastIndex).coerceAtLeast(0))
        list.getOrNull(idx)
    }

    /** True when the indexed session exists and its shell process has exited. */
    fun isSessionExited(index: Int): Boolean = synchronized(lock) { _sessions.value.getOrNull(index)?.isRunning?.value == false }

    /**
     * Returns an existing session whose title matches [title], or creates a new one with it.
     * The returned session is selected as active.
     */
    fun getOrCreateNamedSession(title: String, context: Context): TerminalSession {
        var existing: TerminalSession? = null
        var created: TerminalSession? = null
        synchronized(lock) {
            val list = _sessions.value
            val existingIndex = list.indexOfFirst { it.title.value == title }
            if (existingIndex >= 0) {
                _activeIndex.value = existingIndex
                existing = list[existingIndex]
            } else {
                val manager = envManager ?: LinuxEnvironmentManager(context.applicationContext).also { envManager = it }
                val session = TerminalSession(
                    id = UUID.randomUUID().toString(),
                    initialTitle = title,
                    envManager = manager
                )
                session.onRestartRequested = { restartSessionById(session.id, context) }
                session.start(serviceScope)
                val updated = list + session
                _sessions.value = updated
                _activeIndex.value = updated.lastIndex
                created = session
            }
        }
        val session = existing ?: created!!
        if (created != null) {
            startupCommand?.takeIf { it.isNotBlank() }?.let { cmd ->
                serviceScope.launch {
                    delay(1200)
                    if (session.isRunning.value) session.write("$cmd\n")
                }
            }
        }
        return session
    }

    fun closeAll() {
        val toClose = synchronized(lock) {
            val list = _sessions.value
            _sessions.value = emptyList()
            _activeIndex.value = 0
            list
        }
        toClose.forEach { runCatching { it.close() } }
    }
}
