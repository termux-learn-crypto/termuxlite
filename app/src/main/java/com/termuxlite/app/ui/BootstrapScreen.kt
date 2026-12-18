package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import com.termuxlite.app.linux.DistroType
import com.termuxlite.app.viewmodel.TerminalViewModel

@Composable
fun BootstrapScreen(viewModel: TerminalViewModel) {
    val state by viewModel.bootstrapState.collectAsState()
    val theme by viewModel.theme.collectAsState()
    val selectedDistro by viewModel.selectedDistro().collectAsState()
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
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "KaliRootless Linux Setup",
            color = theme.accent,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Choose a real ARM64 Linux userspace (PRoot) • No root required",
            color = theme.foreground.copy(alpha = 0.8f),
            fontSize = 13.sp
        )
        Spacer(modifier = Modifier.height(16.dp))

        Text("Linux Distribution", color = theme.foreground, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(modifier = Modifier.height(8.dp))
        DistroType.entries.forEach { distro ->
            val selected = distro == selectedDistro
            Surface(
                color = if (selected) theme.accent.copy(alpha = 0.18f) else theme.surface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .border(
                        width = if (selected) 1.dp else 0.dp,
                        color = if (selected) theme.accent else Color.Transparent,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable(enabled = !isBusy) { viewModel.setSelectedDistro(distro) }
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = distro.displayName,
                        color = if (selected) theme.accent else theme.foreground,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = when (distro) {
                            DistroType.DEBIAN_BOOKWORM -> "Stable Debian base. Fast, clean, great for dev/tools."
                            DistroType.KALI_ROLLING -> "Kali NetHunter minimal rootfs (kali-rolling) for security tooling."
                        },
                        color = theme.foreground.copy(alpha = 0.75f),
                        fontSize = 12.sp
                    )
                }
            }
        }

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
                    text = when {
                        state.stage == BootstrapStage.FAILED -> "Retry / Resume"
                        selectedDistro == DistroType.KALI_ROLLING -> "Install Kali Linux"
                        else -> "Install Debian Linux"
                    },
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
