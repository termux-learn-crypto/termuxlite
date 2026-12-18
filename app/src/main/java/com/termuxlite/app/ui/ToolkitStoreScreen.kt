package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.TerminalViewModel

private data class StorePack(val id: String, val title: String, val desc: String, val pkgs: String)

@Composable
fun ToolkitStoreScreen(viewModel: TerminalViewModel) {
    val theme by viewModel.theme.collectAsState()
    val installing by viewModel.storeInstalling.collectAsState()
    val logs by viewModel.storeLogs.collectAsState()
    val activePack by viewModel.storeActivePack.collectAsState()
    val distro by viewModel.selectedDistro().collectAsState()

    val packs = listOf(
        StorePack("dev", "Dev Pack", "Python, Node.js, Git, build tools for coding.", "python3 python3-pip nodejs npm git curl build-essential"),
        StorePack("security", "Security / Pentest Pack", "Common CLI security tools.", "nmap netcat-openbsd sqlmap hydra nikto john binwalk"),
        StorePack(
            "metasploit",
            "Metasploit Framework",
            if (distro.key == "kali_rolling") "Installs metasploit-framework via apt (Kali)." else "Installs Metasploit using Rapid7's official msfinstall script (Debian).",
            if (distro.key == "kali_rolling") "apt-get install metasploit-framework" else "Rapid7 msfinstall (official script)"
        ),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().background(theme.surface).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { viewModel.navigate(AppDestination.TERMINAL) }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = theme.foreground)
            }
            Text("Linux App Store", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("1-tap toolkits for ${distro.displayName}. Installs run inside PRoot with live logs.", color = theme.foreground.copy(alpha = 0.8f), fontSize = 12.sp)

            packs.forEach { pack ->
                val isActive = installing && activePack == pack.id
                Surface(color = theme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(pack.title, color = theme.foreground, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(pack.desc, color = theme.foreground.copy(alpha = 0.78f), fontSize = 12.sp)
                        Text(pack.pkgs, color = theme.foreground.copy(alpha = 0.65f), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { viewModel.installStorePack(pack.id) },
                                enabled = !installing,
                                colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                            ) {
                                Text(if (isActive) "Installing..." else "Install", color = theme.background, fontWeight = FontWeight.Bold)
                            }
                            if (isActive) {
                                CircularProgressIndicator(strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }

            Surface(color = theme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    val clipboard = LocalClipboardManager.current
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Live install log", color = theme.accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { clipboard.setText(AnnotatedString(logs)) }) { Text("Copy Logs", color = theme.accent) }
                        TextButton(onClick = { viewModel.clearStoreLogs() }, enabled = !installing) { Text("Clear", color = theme.accent) }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .background(theme.background, RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                    ) {
                        SelectionContainer {
                            Text(
                                text = logs.ifBlank { "No installs yet. Tap a pack to install." },
                                color = theme.foreground,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
