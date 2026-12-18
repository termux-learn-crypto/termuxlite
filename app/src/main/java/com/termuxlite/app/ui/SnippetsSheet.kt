package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termuxlite.app.terminal.TerminalTheme
import com.termuxlite.app.viewmodel.TerminalViewModel

@Composable
fun SnippetsSheet(
    viewModel: TerminalViewModel,
    theme: TerminalTheme,
    onDismiss: () -> Unit
) {
    val snippets by viewModel.snippets.collectAsState()
    var search by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var showEditor by remember { mutableStateOf(false) }

    val filtered = remember(snippets, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) snippets else snippets.filter {
            it.title.lowercase().contains(q) || it.command.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E242B),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Quick Commands", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    editingId = null; title = ""; command = ""; showEditor = true
                }) { Text("+ Add", color = theme.accent) }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    singleLine = true,
                    placeholder = { Text("Search snippets...", color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = theme.accent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                        cursorColor = theme.accent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        Surface(color = Color(0xFF11161D), shape = RoundedCornerShape(10.dp)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                Text(item.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    item.command,
                                    color = Color(0xFF9CDCFE),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    maxLines = 3
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = { viewModel.pasteSnippet(item.command); onDismiss() },
                                        colors = ButtonDefaults.buttonColors(containerColor = theme.accent),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) { Text("Paste", color = theme.background, fontSize = 11.sp) }
                                    OutlinedButton(
                                        onClick = { viewModel.runSnippet(item.command); onDismiss() },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) { Text("Run", color = Color.White, fontSize = 11.sp) }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = {
                                        editingId = item.id; title = item.title; command = item.command; showEditor = true
                                    }) { Text("Edit", color = theme.accent, fontSize = 11.sp) }
                                    TextButton(onClick = { viewModel.deleteSnippet(item.id) }) { Text("Delete", color = Color(0xFFFF8A80), fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        item { Text("No snippets found.", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = Color.White) }
        }
    )

    if (showEditor) {
        AlertDialog(
            onDismissRequest = { showEditor = false },
            containerColor = Color(0xFF1E242B),
            title = { Text(if (editingId == null) "Add Snippet" else "Edit Snippet", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        label = { Text("Title") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                            focusedBorderColor = theme.accent, unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                            cursorColor = theme.accent, focusedLabelColor = theme.accent, unfocusedLabelColor = Color.White.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it },
                        label = { Text("Command") },
                        minLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                            focusedBorderColor = theme.accent, unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                            cursorColor = theme.accent, focusedLabelColor = theme.accent, unfocusedLabelColor = Color.White.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.addOrUpdateSnippet(editingId, title, command)
                    showEditor = false
                }) { Text("Save", color = theme.accent) }
            },
            dismissButton = {
                TextButton(onClick = { showEditor = false }) { Text("Cancel", color = Color.White) }
            }
        )
    }
}
