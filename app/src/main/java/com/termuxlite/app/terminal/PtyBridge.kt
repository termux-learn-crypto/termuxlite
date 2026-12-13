package com.termuxlite.app.terminal

object PtyBridge {
    init {
        System.loadLibrary("termuxlite_pty")
    }

    external fun createSubprocess(
        execPath: String,
        args: Array<String>,
        cwd: String,
        envVars: Array<String>,
        rows: Int,
        cols: Int
    ): IntArray?

    external fun readFromFd(fd: Int, maxBytes: Int): ByteArray?

    external fun writeToFd(fd: Int, data: ByteArray): Int

    external fun setPtyWindowSize(fd: Int, rows: Int, cols: Int)

    external fun sendSignal(pid: Int, signal: Int): Int

    external fun waitForProcess(pid: Int): Int

    external fun closeAndWait(fd: Int, pid: Int)
}
