package com.termuxlite.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.termuxlite.app.MainActivity
import com.termuxlite.app.terminal.SessionManager
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service that keeps terminal sessions alive and hosts a small
 * loopback HTTP bridge so Linux-side scripts can talk to Android.
 *
 * Bridge endpoints (127.0.0.1:[BRIDGE_PORT]):
 *   POST /clip          body = text to place on the clipboard
 *   POST /openurl       body = URL to open in the default browser
 *   POST /toast         form message=<text>
 *   POST /vibrate       form ms=<duration>
 *   POST /notify        form title=<title>&body=<body>
 *   POST /share         form text=<text>
 *   POST /setup-storage launch "all files access" settings
 *   GET  /battery       battery level / charging state
 *   GET  /storage-status "granted" or "denied"
 */
class TerminalService : Service() {

    companion object {
        private const val CHANNEL_ID = "termuxlite_session_channel"
        private const val ALERT_CHANNEL_ID = "termuxlite_alerts"
        private const val NOTIFICATION_ID = 1001
        const val BRIDGE_PORT = 8765
        const val ACTION_STOP = "com.termuxlite.app.ACTION_STOP"
        const val ACTION_ACQUIRE_WAKELOCK = "com.termuxlite.app.ACTION_ACQUIRE_WAKELOCK"
        const val ACTION_RELEASE_WAKELOCK = "com.termuxlite.app.ACTION_RELEASE_WAKELOCK"
        const val ACTION_TOGGLE_WAKELOCK = "com.termuxlite.app.ACTION_TOGGLE_WAKELOCK"
        const val ACTION_REFRESH_NOTIFICATION = "com.termuxlite.app.ACTION_REFRESH_NOTIFICATION"
        const val ACTION_SETUP_STORAGE = "com.termuxlite.app.action.SETUP_STORAGE"
        const val ACTION_NEW_SESSION_FROM_NOTIFICATION = "com.termuxlite.app.ACTION_NEW_SESSION_FROM_NOTIFICATION"
        const val EXTRA_CREATE_SESSION = "extra_create_session"
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var bridgeServer: ServerSocket? = null
    private val bridgeRunning = AtomicBoolean(false)
    private var bridgeThread: Thread? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bridgeExecutor = Executors.newFixedThreadPool(4)

    override fun onCreate() {
        super.onCreate()
        SessionManager.init(applicationContext)
        createNotificationChannels()
        startForegroundSafe()
        startBridge()
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    private fun startForegroundSafe() {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: SecurityException) {
            android.util.Log.w("TermuxLiteService", "startForeground denied: ${e.message}")
        } catch (e: IllegalStateException) {
            android.util.Log.w("TermuxLiteService", "startForeground failed: ${e.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseWakeLock()
                stopBridge()
                SessionManager.closeAll()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_WAKELOCK -> toggleWakeLock()
            ACTION_ACQUIRE_WAKELOCK -> acquireWakeLock()
            ACTION_RELEASE_WAKELOCK -> releaseWakeLock()
            ACTION_SETUP_STORAGE -> launchStorageSettings()
            ACTION_REFRESH_NOTIFICATION -> refreshNotification()
            else -> refreshNotification()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopBridge()
        releaseWakeLock()
        super.onDestroy()
    }

    // ---- Wake lock --------------------------------------------------------

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) {
            // Renew timeout on repeated acquire/toggle.
            runCatching { wakeLock?.release() }
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TermuxLite::SessionWakeLock").apply {
            setReferenceCounted(false)
            acquire(2 * 60 * 60 * 1000L) // 2h safety timeout, renewable
        }
        refreshNotification()
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
        refreshNotification()
    }

    private fun toggleWakeLock() {
        if (wakeLock?.isHeld == true) releaseWakeLock() else acquireWakeLock()
    }

    private fun isWakeLockHeld(): Boolean = wakeLock?.isHeld == true

    // ---- Notifications ----------------------------------------------------

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "KaliRootless Terminal Sessions",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps active Linux terminal sessions running in background"
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "KaliRootless bridge alerts",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
    }

    private fun refreshNotification() {
        if (!canPostNotifications()) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.notify(NOTIFICATION_ID, buildNotification())
        } catch (e: SecurityException) {
            android.util.Log.w("TermuxLiteService", "notify denied: ${e.message}")
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val newSessionIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).apply {
                action = ACTION_NEW_SESSION_FROM_NOTIFICATION
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_CREATE_SESSION, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val wakeLockIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, TerminalService::class.java).apply { action = ACTION_TOGGLE_WAKELOCK },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TerminalService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val sessionCount = SessionManager.sessions.value.size
        val wakeOn = isWakeLockHeld()
        val sessionLabel = if (sessionCount == 1) "1 session running" else "$sessionCount sessions running"
        val wakeLabel = if (wakeOn) "WakeLock ON" else "WakeLock Off"
        val wakeActionLabel = if (wakeOn) "Release WakeLock" else "Acquire WakeLock"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("KaliRootless")
            .setContentText("$sessionLabel • $wakeLabel")
            .setSmallIcon(if (wakeOn) android.R.drawable.ic_lock_idle_lock else android.R.drawable.ic_menu_manage)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_lock_lock, wakeActionLabel, wakeLockIntent)
            .addAction(android.R.drawable.ic_input_add, "New Session", newSessionIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Exit", stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    // ---- HTTP bridge ------------------------------------------------------

    private fun startBridge() {
        if (!bridgeRunning.compareAndSet(false, true)) return
        bridgeThread = Thread({
            try {
                val server = ServerSocket(BRIDGE_PORT, 8, InetAddress.getByName("127.0.0.1"))
                bridgeServer = server
                while (bridgeRunning.get() && !server.isClosed) {
                    val socket = try {
                        server.accept()
                    } catch (_: Exception) {
                        break
                    }
                    try {
                        socket.soTimeout = 5000
                        bridgeExecutor.execute {
                            try {
                                handleConnection(socket)
                            } catch (_: Exception) {
                            } finally {
                                runCatching { socket.close() }
                            }
                        }
                    } catch (_: Exception) {
                        runCatching { socket.close() }
                    }
                }
            } catch (e: Exception) {
                // Port already in use (e.g. service restarted); keep running without bridge.
                android.util.Log.w("TermuxLiteBridge", "Bridge server unavailable: ${e.message}")
            }
        }, "TermuxLiteBridge").apply { isDaemon = true }
        bridgeThread?.start()
    }

    private fun stopBridge() {
        bridgeRunning.set(false)
        runCatching { bridgeServer?.close() }
        bridgeServer = null
        bridgeThread = null
    }

    private fun handleConnection(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 5000
            val input = s.getInputStream()
            val output = BufferedOutputStream(s.getOutputStream())

            val requestLine = readLine(input) ?: return@use
            val parts = requestLine.split(" ")
            if (parts.size < 2) return@use
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore('?')

            var contentLength = 0
            var headerLine: String?
            do {
                headerLine = readLine(input)
                if (headerLine == null) break
                val lower = headerLine.lowercase()
                if (lower.startsWith("content-length:")) {
                    contentLength = lower.substringAfter(':').trim().toIntOrNull() ?: 0
                }
            } while (headerLine?.isNotEmpty() == true)

            val bodyBytes = ByteArray(contentLength.coerceIn(0, 1_000_000))
            var read = 0
            while (read < bodyBytes.size) {
                val n = input.read(bodyBytes, read, bodyBytes.size - read)
                if (n <= 0) break
                read += n
            }
            val body = String(bodyBytes, 0, read, Charsets.UTF_8)

            val response = try {
                dispatch(method, path, body)
            } catch (e: Exception) {
                "error: ${e.message}"
            }

            val payload = response.toByteArray(Charsets.UTF_8)
            val header = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: text/plain; charset=utf-8\r\n")
                append("Content-Length: ${payload.size}\r\n")
                append("Connection: close\r\n\r\n")
            }.toByteArray(Charsets.UTF_8)
            output.write(header)
            output.write(payload)
            output.flush()
        }
    }

    private fun readLine(input: InputStream): String? {
        val buffer = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (buffer.isEmpty()) null else buffer.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) buffer.append(b.toChar())
            if (buffer.length > 8192) break
        }
        return buffer.toString()
    }

    private fun dispatch(method: String, path: String, body: String): String {
        return when (path) {
            "/clip" -> {
                val text = if (method == "GET") Uri.decode(path) else body
                runOnMain {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("KaliRootless", text))
                }
                "ok"
            }
            "/openurl" -> {
                val url = body.trim()
                require(url.isNotEmpty()) { "missing url" }
                openUrl(url)
                "ok"
            }
            "/toast" -> {
                val params = parseForm(body)
                val message = params["message"] ?: body.ifBlank { "KaliRootless" }
                showToast(message)
                "ok"
            }
            "/vibrate" -> {
                val params = parseForm(body)
                val ms = (params["ms"] ?: body.ifBlank { "120" }).toLongOrNull() ?: 120L
                vibrate(ms)
                "ok"
            }
            "/notify" -> {
                val params = parseForm(body)
                val title = params["title"] ?: "KaliRootless"
                val text = params["body"] ?: params["message"] ?: body
                notify(title, text)
                "ok"
            }
            "/share" -> {
                val params = parseForm(body)
                val text = params["text"] ?: body
                shareText(text)
                "ok"
            }
            "/setup-storage" -> {
                launchStorageSettings()
                "ok"
            }
            "/storage-status" -> if (hasStorageAccess()) "granted" else "denied"
            "/battery" -> batteryStatus()
            else -> "unknown endpoint: $path"
        }
    }

    private fun parseForm(body: String): Map<String, String> {
        if (body.isBlank()) return emptyMap()
        return body.split('&').mapNotNull { pair ->
            if (!pair.contains('=')) return@mapNotNull null
            val key = URLDecoder.decode(pair.substringBefore('='), "UTF-8")
            val value = URLDecoder.decode(pair.substringAfter('='), "UTF-8")
            key to value
        }.toMap()
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private fun showToast(message: String) {
        runOnMain { Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show() }
    }

    private fun openUrl(url: String) {
        runOnMain {
            runCatching {
                val normalized = url.replace("http://0.0.0.0:", "http://127.0.0.1:")
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            }.onFailure {
                Toast.makeText(applicationContext, "Cannot open URL: $url", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun vibrate(ms: Long) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(ms.coerceIn(10, 5000), VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(ms.coerceIn(10, 5000))
        }
    }

    private fun notify(title: String, text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        manager.notify((System.currentTimeMillis() % 100000).toInt(), notification)
    }

    private fun shareText(text: String) {
        runOnMain {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(Intent.createChooser(send, "Share from KaliRootless").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun hasStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { android.os.Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    private fun launchStorageSettings() {
        runOnMain {
            runCatching {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:$packageName")
                    }
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            }
        }
    }

    private fun batteryStatus(): String {
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        return "level=$level% charging=$charging"
    }
}
