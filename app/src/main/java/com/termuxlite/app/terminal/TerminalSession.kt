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

    // Bounded overflow buffer for backpressure when the input channel is full.
    // Guarded by overflowLock. No per-keystroke coroutine creation.
    private val overflowLock = Any()
    private val overflowQueue = ArrayDeque<ByteArray>()
    private var overflowBytes: Int = 0
    private var overflowDrainJob: Job? = null
    private val maxOverflowBytes = 512 * 1024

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
        // New session process: never carry old queued input into a new PTY.
        synchronized(overflowLock) {
            overflowDrainJob?.cancel()
            overflowDrainJob = null
            clearOverflowLocked()
        }
        // Recreate channel in case a previous start cycle closed it.
        if (writeChannel.isClosedForSend || writeChannel.isClosedForReceive) {
            writeChannel = createInputChannel()
        } else {
            // Drain any stale items left from a previous dead session.
            while (writeChannel.tryReceive().isSuccess) { /* discard */ }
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
                var offset = 0
                var failed = false
                while (offset < payload.size) {
                    val chunk = if (offset == 0) payload else payload.copyOfRange(offset, payload.size)
                    val written = try {
                        PtyBridge.writeToFd(fd, chunk)
                    } catch (t: Throwable) {
                        android.util.Log.e("KaliRootlessPty", "writeToFd threw for fd=$fd", t)
                        -1
                    }
                    if (written <= 0) {
                        android.util.Log.w("KaliRootlessPty", "PTY write failed (fd=$fd, wrote=$written, len=${chunk.size}); closing session writer")
                        failed = true
                        break
                    }
                    offset += written
                    if (written < chunk.size) {
                        // Defensive: native write loops, but handle short-write contract safely.
                        android.util.Log.w("KaliRootlessPty", "PTY short write (fd=$fd, wrote=$written/${chunk.size}); continuing remaining bytes")
                    }
                }
                if (failed) {
                    // Broken FD / write error: stop writer to avoid silent input loss.
                    _isRunning.value = false
                    synchronized(overflowLock) {
                        overflowDrainJob?.cancel()
                        overflowDrainJob = null
                        clearOverflowLocked()
                    }
                    runCatching { writeChannel.close() }
                    val staleFd = masterFd.getAndSet(-1)
                    val pid = childPid.getAndSet(-1)
                    // Close FD/pid first; cancel reader to avoid a misleading normal-exit message after manual reap.
                    runCatching { PtyBridge.closeAndWait(staleFd, pid) }
                    readerJob?.cancel()
                    synchronized(emulator) {
                        emulator.processText("\r\n\u001B[31m[PTY write failed; session closed]\u001B[0m\r\n")
                        emulator.processText("\u001B[90mPress Enter to restart session...\u001B[0m\r\n")
                    }
                    _renderRevision.value++
                    break
                }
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
        if (bytes.isEmpty() || !_isRunning.value || closed.get()) return
        val scope = lastScope ?: return

        // Split into safe chunks first.
        val chunks = ArrayList<ByteArray>((bytes.size / 4096) + 1)
        var offset = 0
        while (offset < bytes.size) {
            val end = minOf(offset + 4096, bytes.size)
            chunks.add(bytes.copyOfRange(offset, end))
            offset = end
        }

        synchronized(overflowLock) {
            if (!_isRunning.value || writeChannel.isClosedForSend) return
            val hasPendingOverflow = overflowQueue.isNotEmpty() || (overflowDrainJob?.isActive == true)
            if (!hasPendingOverflow) {
                // Fast path: try non-blocking enqueue directly (no coroutine per key event).
                var i = 0
                while (i < chunks.size) {
                    val result = writeChannel.trySend(chunks[i])
                    if (result.isSuccess) {
                        i++
                        continue
                    }
                    if (result.isClosed) return
                    // Channel full: move remaining chunks to bounded overflow and start one drain coroutine.
                    enqueueOverflowLocked(chunks, i)
                    ensureOverflowDrainLocked(scope)
                    return
                }
                return
            } else {
                // Preserve FIFO behind existing overflow.
                enqueueOverflowLocked(chunks, 0)
                ensureOverflowDrainLocked(scope)
                return
            }
        }
    }

    private fun enqueueOverflowLocked(chunks: List<ByteArray>, startIndex: Int) {
        for (i in startIndex until chunks.size) {
            val c = chunks[i]
            if (overflowBytes + c.size > maxOverflowBytes) {
                // Backpressure: drop newest overflow when bounded limit is exceeded.
                // Prevents unbounded memory growth during extreme paste/flood.
                return
            }
            overflowQueue.addLast(c)
            overflowBytes += c.size
        }
    }

    private fun ensureOverflowDrainLocked(scope: CoroutineScope) {
        if (overflowDrainJob?.isActive == true) return
        overflowDrainJob = scope.launch(Dispatchers.IO) {
            try {
                while (isActive && _isRunning.value && !closed.get()) {
                    val next = synchronized(overflowLock) {
                        if (overflowQueue.isEmpty()) {
                            null
                        } else {
                            val b = overflowQueue.removeFirst()
                            overflowBytes -= b.size
                            if (overflowBytes < 0) overflowBytes = 0
                            b
                        }
                    } ?: break

                    try {
                        writeChannel.send(next) // suspends on bounded channel => backpressure
                    } catch (_: Exception) {
                        break
                    }
                }
            } finally {
                synchronized(overflowLock) {
                    // If more items were added racily, next enqueue will restart drain.
                    if (overflowQueue.isEmpty()) {
                        overflowBytes = 0
                    }
                }
            }
        }
    }

    private fun clearOverflowLocked() {
        overflowQueue.clear()
        overflowBytes = 0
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
        synchronized(overflowLock) {
            overflowDrainJob?.cancel()
            overflowDrainJob = null
            clearOverflowLocked()
        }
        runCatching { writeChannel.close() }
        writerJob?.cancel()
        readerJob?.cancel()
        start(scope, rows, cols)
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        _isRunning.value = false
        synchronized(overflowLock) {
            overflowDrainJob?.cancel()
            overflowDrainJob = null
            clearOverflowLocked()
        }
        runCatching { writeChannel.close() }
        // Close PTY fd before cancelling the blocking native read job so threads never hang.
        val fd = masterFd.getAndSet(-1)
        val pid = childPid.getAndSet(-1)
        runCatching { PtyBridge.closeAndWait(fd, pid) }
        writerJob?.cancel()
        readerJob?.cancel()
    }
}
