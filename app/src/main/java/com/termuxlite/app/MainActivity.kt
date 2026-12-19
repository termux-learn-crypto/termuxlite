package com.termuxlite.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.ImageView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.termuxlite.app.R
import com.termuxlite.app.service.TerminalService
import com.termuxlite.app.ui.AboutScreen
import com.termuxlite.app.ui.BootstrapScreen
import com.termuxlite.app.ui.BrowserScreen
import com.termuxlite.app.ui.CodeEditorScreen
import com.termuxlite.app.ui.FileManagerScreen
import com.termuxlite.app.ui.PackagesScreen
import com.termuxlite.app.ui.SettingsScreen
import com.termuxlite.app.ui.SshManagerScreen
import com.termuxlite.app.ui.TerminalScreen
import com.termuxlite.app.ui.ToolkitStoreScreen
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.TerminalViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: TerminalViewModel by viewModels()
    private var pendingImportDir: File? = null
    private var pendingExportFile: File? = null

    private val importDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importFileToHome(uri, pendingImportDir ?: viewModel.envManager.homeDir)
        }
    }

    private val exportDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val src = pendingExportFile
        if (uri != null && src != null) {
            viewModel.exportFileFromLinux(src, uri)
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        startTerminalService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Let Compose draw edge-to-edge; screens apply status/navigation bar padding.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        ensureServiceStarted()
        // Apply the saved wake-lock preference to the running service.
        if (viewModel.wakeLockEnabled.value) {
            startService(
                Intent(this, TerminalService::class.java)
                    .setAction(TerminalService.ACTION_ACQUIRE_WAKELOCK)
            )
        }
        handleNotificationAction(intent)
        handleShareIntent(intent)

        setContent {
            val destination by viewModel.destination.collectAsState()
            var splashDone by rememberSaveable { mutableStateOf(false) }
            var splashTarget by remember { mutableStateOf(false) }
            val splashScale by animateFloatAsState(
                targetValue = if (splashTarget) 1f else 0.88f,
                animationSpec = tween(durationMillis = 700),
                label = "splashScale"
            )
            val keyboardController = LocalSoftwareKeyboardController.current
            val isSplashVisible = !splashDone

            LaunchedEffect(Unit) {
                if (!splashDone) {
                    splashTarget = true
                    kotlinx.coroutines.delay(1000)
                    splashDone = true
                }
            }

            LaunchedEffect(isSplashVisible) {
                if (isSplashVisible) {
                    keyboardController?.hide()
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                // Terminal/bootstrap loads underneath; splash overlays on cold start only.
                Box(modifier = Modifier.fillMaxSize()) {
                    // System Back Navigation: let EDITOR own back (unsaved-changes prompt).
                    BackHandler(
                        enabled = destination != AppDestination.TERMINAL &&
                            destination != AppDestination.BOOTSTRAP &&
                            destination != AppDestination.EDITOR
                    ) {
                        when (destination) {
                            AppDestination.STORE,
                            AppDestination.BROWSER,
                            AppDestination.FILES,
                            AppDestination.SETTINGS,
                            AppDestination.ABOUT,
                            AppDestination.PACKAGES,
                            AppDestination.SSH_MANAGER -> viewModel.navigate(AppDestination.TERMINAL)
                            else -> Unit
                        }
                    }

                    when (destination) {
                        AppDestination.BOOTSTRAP -> BootstrapScreen(viewModel)
                        AppDestination.TERMINAL -> TerminalScreen(viewModel, isSplashVisible = isSplashVisible)
                        AppDestination.FILES -> FileManagerScreen(
                            viewModel = viewModel,
                            onRequestImportFile = { dir ->
                                pendingImportDir = dir
                                importDocumentLauncher.launch(arrayOf("*/*"))
                            },
                            onRequestExportFile = { file ->
                                pendingExportFile = file
                                exportDocumentLauncher.launch(file.name)
                            }
                        )
                        AppDestination.SETTINGS -> SettingsScreen(viewModel)
                        AppDestination.ABOUT -> AboutScreen(viewModel)
                        AppDestination.EDITOR -> CodeEditorScreen(viewModel)
                        AppDestination.STORE -> ToolkitStoreScreen(viewModel)
                        AppDestination.BROWSER -> BrowserScreen(viewModel)
                        AppDestination.PACKAGES -> PackagesScreen(viewModel)
                        AppDestination.SSH_MANAGER -> SshManagerScreen(viewModel)
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = !splashDone,
                    exit = fadeOut(animationSpec = tween(350))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF090E17)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(108.dp)
                                    .scale(splashScale)
                                    .clip(RoundedCornerShape(28.dp))
                                    .background(Color(0xFF122033)),
                                contentAlignment = Alignment.Center
                            ) {
                                AndroidView(
                                    factory = { ctx ->
                                        ImageView(ctx).apply {
                                            setImageResource(R.mipmap.ic_launcher)
                                            scaleType = ImageView.ScaleType.FIT_CENTER
                                        }
                                    },
                                    modifier = Modifier.size(96.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(22.dp))
                            Text(
                                text = "KaliRootless",
                                color = Color.White,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Kali Linux ARM64 • PRoot",
                                color = Color(0xFF94A3B8),
                                fontSize = 13.sp,
                                letterSpacing = 0.5.sp
                            )
                            Spacer(modifier = Modifier.height(28.dp))
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .size(width = 140.dp, height = 2.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = Color(0xFF38BDF8),
                                trackColor = Color(0xFF1E293B)
                            )
                        }
                    }
                }
            }
        }
    }

    private fun ensureServiceStarted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startTerminalService()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationAction(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return

        val type = intent.type ?: "*/*"
        val stream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        val sharedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()

        // Consume immediately so rotation/recreate doesn't re-trigger.
        val consumed = Intent(this.intent).apply {
            action = null
            replaceExtras(Bundle())
        }
        setIntent(consumed)

        when {
            stream != null -> {
                lifecycleScope.launch {
                    val name = withContext(Dispatchers.IO) { copySharedFileToDownloads(stream) }
                    if (name != null) {
                        Toast.makeText(this@MainActivity, "Saved to ~/Downloads/$name", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this@MainActivity, "Could not save shared file", Toast.LENGTH_SHORT).show()
                    }
                    viewModel.navigate(AppDestination.TERMINAL)
                }
            }
            !sharedText.isNullOrEmpty() || type.startsWith("text/") -> {
                val text = sharedText.orEmpty()
                if (text.isNotBlank()) {
                    viewModel.pasteSharedText(text)
                    Toast.makeText(this, "Pasted shared text", Toast.LENGTH_SHORT).show()
                }
                viewModel.navigate(AppDestination.TERMINAL)
            }
        }
    }

    private fun copySharedFileToDownloads(uri: Uri): String? {
        val downloads = File(viewModel.envManager.homeDir, "Downloads")
        if (!downloads.exists()) downloads.mkdirs()

        val rawName = resolveDisplayName(uri) ?: "shared-file"
        val safeName = sanitizeFileName(rawName)
        val target = uniqueFile(File(downloads, safeName))
        return runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            target.name
        }.getOrNull()
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull()
    }

    private fun sanitizeFileName(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = base.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_', '.')
        return cleaned.ifBlank { "shared-file" }
    }

    private fun uniqueFile(initial: File): File {
        if (!initial.exists()) return initial
        val parent = initial.parentFile ?: return initial
        val name = initial.name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (true) {
            val candidate = File(parent, "$base-$i$ext")
            if (!candidate.exists()) return candidate
            i++
        }
    }

    private fun handleNotificationAction(intent: Intent?) {
        if (intent?.action == TerminalService.ACTION_NEW_SESSION_FROM_NOTIFICATION ||
            intent?.getBooleanExtra(TerminalService.EXTRA_CREATE_SESSION, false) == true
        ) {
            viewModel.createNewSession()
            viewModel.navigate(AppDestination.TERMINAL)
            // Clear the action so config changes/recreates don't duplicate sessions.
            this.intent = Intent(this.intent).apply {
                action = null
                removeExtra(TerminalService.EXTRA_CREATE_SESSION)
            }
            // Refresh notification session count.
            startService(Intent(this, TerminalService::class.java).setAction(TerminalService.ACTION_REFRESH_NOTIFICATION))
        }
    }

    private fun startTerminalService() {
        val intent = Intent(this, TerminalService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    /**
     * Volume keys act as Ctrl/Esc while the terminal is visible — only when the
     * user enabled the "Volume keys as Ctrl/Esc" setting.
     */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (!viewModel.volumeKeysEnabled.value || viewModel.destination.value != AppDestination.TERMINAL) {
            return super.onKeyDown(keyCode, event)
        }
        return when (keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> {
                viewModel.toggleCtrl()
                true
            }
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> {
                viewModel.sendSpecialKey("\u001B")
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }
}
