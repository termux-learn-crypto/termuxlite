package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.TerminalViewModel

@Composable
fun AboutScreen(viewModel: TerminalViewModel) {
    val theme by viewModel.theme.collectAsState()
    val status = viewModel.getEnvironmentStatus()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.surface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { viewModel.navigate(AppDestination.TERMINAL) }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = theme.foreground)
            }
            Text("About KaliRootless", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }

        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("KaliRootless v2.0.0", color = theme.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            Text(
                "A Kotlin + Jetpack Compose + Native C++ PTY (forkpty) Android terminal emulator with PRoot-based Debian ARM64 userspace.",
                color = theme.foreground,
                fontSize = 14.sp
            )
            Text(
                "Note: PRoot provides userspace filesystem and syscall translation without root access; it runs on top of the device's Android Linux kernel and does not replace or virtualize a separate kernel.",
                color = theme.foreground.copy(alpha = 0.8f),
                fontSize = 13.sp
            )
            Text("Home: ${status.homePath}", color = theme.foreground.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            Text("Usr: ${status.usrPath}", color = theme.foreground.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            Text("Tmp: ${status.tmpPath}", color = theme.foreground.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            Text("Var: ${status.varPath}", color = theme.foreground.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
    }
}
