package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termuxlite.app.linux.BootstrapStage
import com.termuxlite.app.viewmodel.TerminalViewModel

@Composable
fun BootstrapScreen(viewModel: TerminalViewModel) {
    val state by viewModel.bootstrapState.collectAsState()
    val theme by viewModel.theme.collectAsState()
    val status = viewModel.getEnvironmentStatus()

    val isBusy = state.stage in listOf(
        BootstrapStage.FETCHING_METADATA,
        BootstrapStage.DOWNLOADING,
        BootstrapStage.VERIFYING,
        BootstrapStage.EXTRACTING,
        BootstrapStage.CONFIGURING
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "TermuxLite Linux Setup",
            color = theme.accent,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Debian Bookworm (ARM64) userspace via PRoot • No root required",
            color = theme.foreground.copy(alpha = 0.8f),
            fontSize = 13.sp
        )
        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "Stage: ${state.stage.name}",
            color = theme.foreground,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { state.progress },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = theme.accent,
            trackColor = theme.surface
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = state.statusMessage,
            color = theme.foreground.copy(alpha = 0.9f),
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace
        )

        if (!status.hasProot) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Note: PRoot binary (libproot.so) not found in nativeLibraryDir. Fallback Android shell will be used until PRoot is bundled.",
                color = Color(0xFFD29922),
                fontSize = 12.sp
            )
        }

        state.errorMessage?.let { err ->
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Error: $err",
                color = Color(0xFFFF7B72),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { viewModel.startBootstrap(forceReinstall = state.stage == BootstrapStage.FAILED) },
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
            ) {
                Text(
                    text = if (state.stage == BootstrapStage.FAILED) "Retry / Resume" else "Install Debian Linux",
                    color = theme.background,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = { viewModel.skipBootstrapToShell() },
                enabled = !isBusy
            ) {
                Text("Open Shell Now", color = theme.foreground)
            }
        }
    }
}
