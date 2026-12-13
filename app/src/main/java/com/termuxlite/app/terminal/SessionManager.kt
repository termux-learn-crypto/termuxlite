package com.termuxlite.app.terminal

import android.content.Context
import com.termuxlite.app.linux.LinuxEnvironmentManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    fun activeSession(): TerminalSession? = _sessions.value.getOrNull(_activeIndex.value)

    fun closeAll() {
        _sessions.value.forEach { it.close() }
        _sessions.value = emptyList()
    }
}
