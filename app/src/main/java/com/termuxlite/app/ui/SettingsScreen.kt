package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import com.termuxlite.app.terminal.CursorStyle
import com.termuxlite.app.terminal.TerminalFontFamily
import com.termuxlite.app.terminal.TerminalThemes
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.ExtraKeysConfig
import com.termuxlite.app.viewmodel.TerminalViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(viewModel: TerminalViewModel) {
    val theme by viewModel.theme.collectAsState()
    val fontSize by viewModel.fontSizeSp.collectAsState()
    val fontFamily by viewModel.fontFamily.collectAsState()
    val cursorStyle by viewModel.cursorStyle.collectAsState()
    val activeExtraKeys by viewModel.extraKeys.collectAsState()
    val envStatus = viewModel.getEnvironmentStatus()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .verticalScroll(rememberScrollState())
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
            Text("Settings", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }

        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Theme", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalThemes.all.forEach { t ->
                    FilterChip(
                        selected = t.name == theme.name,
                        onClick = { viewModel.setTheme(t) },
                        label = { Text(t.name) }
                    )
                }
            }

            Text("Font Size: ${fontSize.toInt()} sp", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Slider(
                value = fontSize,
                onValueChange = { viewModel.setFontSize(it) },
                valueRange = 9f..24f
            )

            Text("Font Family", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalFontFamily.entries.forEach { f ->
                    FilterChip(
                        selected = f == fontFamily,
                        onClick = { viewModel.setFontFamily(f) },
                        label = { Text(f.displayName) }
                    )
                }
            }

            Text("Cursor Style", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CursorStyle.entries.forEach { c ->
                    FilterChip(
                        selected = c == cursorStyle,
                        onClick = { viewModel.setCursorStyle(c) },
                        label = { Text(c.name) }
                    )
                }
            }

            Text("Extra Keys Toolbar", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ExtraKeysConfig.defaultKeys.forEach { spec ->
                    val enabled = activeExtraKeys.any { it.label == spec.label }
                    Surface(
                        color = if (enabled) theme.accent.copy(alpha = 0.25f) else theme.surface,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable { viewModel.toggleExtraKeyEnabled(spec.label) }
                    ) {
                        Text(
                            text = spec.label,
                            color = theme.foreground,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Text("Linux Environment Status", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Surface(color = theme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Bootstrapped: ${envStatus.isBootstrapped}", color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text("PRoot available: ${envStatus.hasProot}", color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text("Architecture: ${envStatus.architecture}", color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text("Rootfs: ${envStatus.rootfsPath}", color = theme.foreground.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }

            Button(
                onClick = { viewModel.navigate(AppDestination.BOOTSTRAP) },
                colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
            ) {
                Text("Open Linux Bootstrap / Repair", color = theme.background, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
