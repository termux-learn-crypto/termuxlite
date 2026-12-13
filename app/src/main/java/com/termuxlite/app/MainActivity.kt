package com.termuxlite.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.termuxlite.app.service.TerminalService
import com.termuxlite.app.ui.AboutScreen
import com.termuxlite.app.ui.BootstrapScreen
import com.termuxlite.app.ui.FileManagerScreen
import com.termuxlite.app.ui.SettingsScreen
import com.termuxlite.app.ui.TerminalScreen
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.TerminalViewModel
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: TerminalViewModel by viewModels()
    private var pendingImportDir: File? = null
    private var pendingExportFile: File? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        startTerminalService()
    }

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ensureServiceStarted()

        setContent {
            val destination by viewModel.destination.collectAsState()
            when (destination) {
                AppDestination.BOOTSTRAP -> BootstrapScreen(viewModel)
                AppDestination.TERMINAL -> TerminalScreen(viewModel)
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

    private fun startTerminalService() {
        val intent = Intent(this, TerminalService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }
}
