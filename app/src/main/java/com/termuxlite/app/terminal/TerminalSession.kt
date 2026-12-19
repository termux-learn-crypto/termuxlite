@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
package com.termuxlite.app.terminal

import com.termuxlite.app.linux.LinuxEnvironmentManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val INPUT_QUEUE_CAPACITY = 256
private fun createInputChannel(): Channel<ByteArray> =
    Channel(capacity = INPUT_QUEUE_CAPACITY, onBufferOverflow = BufferOverflow.SUSPEND)

class TerminalSession(
    val id: String,
    initialTitle: String,
    private val envManager: LinuxEnvironmentManager
) {
    private val _title = MutableStateFlow(initialTitle)
    val title: StateFlow<String> = _title.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _renderRevision = MutableStateFlow(0L)
    val renderRevision: StateFlow<Long> = _renderRevision.asStateFlow()

    private val _isLinuxProot = MutableStateFlow(false)
    val isLinuxProot: StateFlow<Boolean> = _isLinuxProot.asStateFlow()

    val emulator = Vt100Emulator(
        onTitleChanged = { newTitle ->
            if (newTitle.isNotBlank()) {
                _title.value = newTitle.take(28)
            }
        }
    )

    private val masterFd = AtomicInteger(-1)
    private val childPid = AtomicInteger(-1)
    private val closed = AtomicBoolean(false)

    private var readerJob: Job? = null
    private var writerJob: Job? = null
    private var writeChannel = createInputChannel()
    private var lastScope: CoroutineScope? = null
    private var lastRows: Int = 28
    private var lastCols: Int = 80
    @Volatile var onRestartRequested: (() -> Unit)? = null
    // Single serialized producer lock to preserve strict PTY input ordering.
    private val writeMutex = kotlinx.coroutines.sync.Mutex()

    fun rename(newTitle: String) {
        if (newTitle.isNotBlank()) {
            _title.value = newTitle.trim().take(28)
        }
    }

    fun start(scope: CoroutineScope, rows: Int = 28, cols: Int = 80) {
        if (_isRunning.value || closed.get()) return
        lastScope = scope
        lastRows = rows
        lastCols = cols
        // Recreate channel in case a previous start cycle closed it.
        if (writeChannel.isClosedForSend || writeChannel.isClosedForReceive) {
            writeChannel = createInputChannel()
        }

        val spec = envManager.buildShellLaunchSpec()
        _isLinuxProot.value = spec.isLinuxProot

        val pair = PtyBridge.createSubprocess(
            spec.execPath,
            spec.args,
            spec.cwd,
            spec.env,
            rows,
            cols
        )

        if (pair == null || pair.size < 2) {
            synchronized(emulator) {
                emulator.processText("\u001B[31mFailed to start PTY subprocess (${spec.execPath}).\u001B[0m\r\n")
            }
            _renderRevision.value++
            return
        }

        masterFd.set(pair[0])
        childPid.set(pair[1])
        _isRunning.value = true

        synchronized(emulator) {
            val modeLabel = if (spec.isLinuxProot) {
                val distro = runCatching { envManager.getInstalledDistro() }.getOrNull()
                distro?.bannerName ?: "Debian ARM64 (PRoot)"
            } else {
                "Android Shell Fallback (PRoot/Bootstrap pending)"
            }
            emulator.processText("\u001B[1;36mKaliRootless\u001B[0m — $modeLabel\r\n")
        }
        _renderRevision.value++

        // Non-blocking background writer coroutine
        writerJob = scope.launch(Dispatchers.IO) {
            for (payload in writeChannel) {
                val fd = masterFd.get()
                if (fd < 0 || !isActive) break
                PtyBridge.writeToFd(fd, payload)
            }
        }

        // Background reader coroutine with stateful UTF-8 decoding across partial reads
        readerJob = scope.launch(Dispatchers.IO) {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)

            val pendingBytes = ByteArray(16)
            var pendingLen = 0
            val charBuffer = CharBuffer.allocate(8192)

            while (isActive && _isRunning.value) {
                val fd = masterFd.get()
                if (fd < 0) break
                val chunk = PtyBridge.readFromFd(fd, 4096) ?: break

                val combined = ByteArray(pendingLen + chunk.size)
                if (pendingLen > 0) {
                    System.arraycopy(pendingBytes, 0, combined, 0, pendingLen)
                }
                System.arraycopy(chunk, 0, combined, pendingLen, chunk.size)

                val byteBuf = ByteBuffer.wrap(combined)
                charBuffer.clear()
                decoder.decode(byteBuf, charBuffer, false)
                charBuffer.flip()

                pendingLen = byteBuf.remaining().coerceAtMost(pendingBytes.size)
                if (pendingLen > 0) {
                    byteBuf.get(pendingBytes, 0, pendingLen)
                }

                if (charBuffer.hasRemaining()) {
                    val decoded = charBuffer.toString()
                    synchronized(emulator) {
                        emulator.processText(decoded)
                    }
                    _renderRevision.value++
                }
            }

            // Flush decoder on EOF/exit so trailing incomplete UTF-8 bytes are handled cleanly.
            try {
                val tailBuf = ByteBuffer.wrap(pendingBytes, 0, pendingLen)
                charBuffer.clear()
                decoder.decode(tailBuf, charBuffer, true)
                decoder.flush(charBuffer)
                charBuffer.flip()
                if (charBuffer.hasRemaining()) {
                    val tail = charBuffer.toString()
                    synchronized(emulator) {
                        emulator.processText(tail)
                    }
                    _renderRevision.value++
                }
            } catch (_: Exception) {
                // Never crash session teardown on decoder flush.
            }

            val pid = childPid.getAndSet(-1)
            val exitCode = if (pid > 0) PtyBridge.waitForProcess(pid) else 0
            _isRunning.value = false
            synchronized(emulator) {
                emulator.processText("\r\n\u001B[33m[Process exited with code $exitCode]\u001B[0m\r\n")
                emulator.processText("\u001B[90mPress Enter to restart session...\u001B[0m\r\n")
            }
            _renderRevision.value++
        }
    }

    private fun enqueueWrite(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val scope = lastScope ?: return
        // Serialize all producers to preserve strict input order
        // (prevents large-paste chunks interleaving with keyboard input).
        scope.launch(Dispatchers.IO) {
            writeMutex.lock()
            try {
                if (!_isRunning.value || writeChannel.isClosedForSend) return@launch
                var offset = 0
                val chunkSize = 4096
                while (offset < bytes.size && _isRunning.value && !writeChannel.isClosedForSend) {
                    val end = minOf(offset + chunkSize, bytes.size)
                    val chunk = bytes.copyOfRange(offset, end)
                    try {
                        writeChannel.send(chunk) // bounded channel => backpressure, no unbounded memory
                        offset = end
                    } catch (_: Exception) {
                        // Session closed/restarted mid-write; stop cleanly.
                        break
                    }
                }
            } finally {
                writeMutex.unlock()
            }
        }
    }

    fun write(text: String) {
        if (!_isRunning.value) {
            if (text == "\r" || text == "\n" || text == "\r\n") {
                onRestartRequested?.invoke() ?: restart()
            }
            return
        }
        enqueueWrite(text.toByteArray(StandardCharsets.UTF_8))
    }

    fun writeBytes(bytes: ByteArray) {
        if (!_isRunning.value) {
            if (bytes.size == 1 && (bytes[0] == 13.toByte() || bytes[0] == 10.toByte())) {
                onRestartRequested?.invoke() ?: restart()
            }
            return
        }
        enqueueWrite(bytes)
    }

    fun sendSigInt() {
        val pid = childPid.get()
        if (pid > 0) PtyBridge.sendSignal(pid, 2) // SIGINT
        writeBytes(byteArrayOf(3)) // ^C
    }

    fun sendSigTstp() {
        writeBytes(byteArrayOf(26)) // ^Z
    }

    fun clearScreen() {
        synchronized(emulator) {
            emulator.buffer.clearScreen(3)
            emulator.buffer.cursorRow = 0
            emulator.buffer.cursorCol = 0
        }
        _renderRevision.value++
        write("\u000C")
    }

    fun resize(rows: Int, cols: Int) {
        synchronized(emulator) {
            emulator.buffer.resize(rows, cols)
        }
        _renderRevision.value++
        val fd = masterFd.get()
        if (fd >= 0 && _isRunning.value) {
            PtyBridge.setPtyWindowSize(fd, rows, cols)
        }
    }

    /**
     * Restarts the shell in this same session object after it has exited.
     * Safe to call from UI/VM when the process is no longer running.
     */
    fun restart(rows: Int = lastRows, cols: Int = lastCols) {
        val scope = lastScope ?: return
        if (_isRunning.value || closed.get()) return
        // Clean up any leftover process resources before starting fresh.
        val oldFd = masterFd.getAndSet(-1)
        val oldPid = childPid.getAndSet(-1)
        if (oldFd >= 0 || oldPid > 0) {
            // Close PTY fd first to unblock any native read, then wait.
            runCatching { PtyBridge.closeAndWait(oldFd, oldPid) }
        }
        writerJob?.cancel()
        readerJob?.cancel()
        start(scope, rows, cols)
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        _isRunning.value = false
        runCatching { writeChannel.close() }
        // Close PTY fd before cancelling the blocking native read job so threads never hang.
        val fd = masterFd.getAndSet(-1)
        val pid = childPid.getAndSet(-1)
        runCatching { PtyBridge.closeAndWait(fd, pid) }
        writerJob?.cancel()
        readerJob?.cancel()
    }
}
