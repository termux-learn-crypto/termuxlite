package com.termuxlite.app.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.TerminalViewModel
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SshProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val port: Int = 22,
    val username: String,
    val keyPath: String = ""
)

private object SshProfileStore {
    private const val PREFS = "termuxlite_ssh"
    private const val KEY = "profiles_json"
    private val HOST_RE = Regex("^[A-Za-z0-9._-]+$")
    private val USER_RE = Regex("^[A-Za-z_][A-Za-z0-9._-]*$")
    private val KEY_PATH_RE = Regex("^[A-Za-z0-9._~/:\\\\-]*$")

    fun load(context: Context): List<SshProfile> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val host = o.optString("host")
                    val user = o.optString("username")
                    val port = o.optInt("port", 22)
                    if (host.isBlank() || user.isBlank()) continue
                    add(
                        SshProfile(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            name = o.optString("name", host),
                            host = host,
                            port = port.coerceIn(1, 65535),
                            username = user,
                            keyPath = o.optString("keyPath", "")
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }

    fun save(context: Context, profiles: List<SshProfile>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("host", p.host)
                put("port", p.port)
                put("username", p.username)
                put("keyPath", p.keyPath)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun validate(name: String, host: String, port: String, username: String, keyPath: String): String? {
        if (name.trim().isBlank()) return "Name is required."
        if (!host.trim().matches(HOST_RE)) return "Invalid host (letters/numbers/.-_ only)."
        val p = port.trim().toIntOrNull() ?: return "Port must be a number."
        if (p !in 1..65535) return "Port must be 1..65535."
        if (!username.trim().matches(USER_RE)) return "Invalid username (no spaces/shell metacharacters)."
        val kp = keyPath.trim()
        if (kp.isNotEmpty() && !kp.matches(KEY_PATH_RE)) return "Invalid key path."
        return null
    }

    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun buildCommand(p: SshProfile): String? {
        val host = p.host.trim()
        val user = p.username.trim()
        val keyPath = p.keyPath.trim()
        val port = p.port
        if (!host.matches(HOST_RE) || !user.matches(USER_RE) || port !in 1..65535) return null
        if (keyPath.isNotEmpty() && !keyPath.matches(KEY_PATH_RE)) return null
        val keyArg = if (keyPath.isNotEmpty()) " -i ${shellQuote(keyPath)}" else ""
        return "ssh -p $port$keyArg ${shellQuote("$user@$host")}"
    }
}

@Composable
fun SshManagerScreen(viewModel: TerminalViewModel) {
    val theme by viewModel.theme.collectAsState()
    val context = LocalContext.current
    var profiles by remember { mutableStateOf(SshProfileStore.load(context)) }
    var editing by remember { mutableStateOf<SshProfile?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<SshProfile?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun persist(next: List<SshProfile>) {
        profiles = next
        SshProfileStore.save(context, next)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .statusBarsPadding()
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = { viewModel.navigate(AppDestination.TERMINAL) }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = theme.foreground)
            }
            Text("SSH Manager", color = theme.foreground, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                editing = null
                error = null
                showEditor = true
            }) {
                Icon(Icons.Default.Add, contentDescription = "Add", tint = theme.accent)
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("Saved profiles (passwords never stored). Password prompts stay in the terminal.", color = theme.foreground.copy(alpha = 0.7f), fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))

        if (profiles.isEmpty()) {
            Surface(color = theme.surface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text("No SSH profiles yet. Tap + Add.", color = theme.foreground.copy(alpha = 0.75f), modifier = Modifier.padding(16.dp))
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(profiles, key = { it.id }) { p ->
                    Surface(color = theme.surface, shape = RoundedCornerShape(10.dp)) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(p.name, color = theme.foreground, fontWeight = FontWeight.SemiBold)
                                    Text("${p.username}@${p.host}:${p.port}", color = theme.foreground.copy(alpha = 0.75f), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                                }
                                if (p.keyPath.isNotBlank()) {
                                    Text("KEY", color = theme.accent, fontSize = 10.sp, modifier = Modifier.padding(end = 8.dp))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val cmd = SshProfileStore.buildCommand(p)
                                        if (cmd == null) {
                                            error = "Profile contains invalid characters."
                                        } else {
                                            if (viewModel.activeSession() == null) viewModel.createNewSession()
                                            viewModel.navigate(AppDestination.TERMINAL)
                                            viewModel.sendTextOrControl(cmd + "\n")
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = theme.accent)
                                ) { Text("Connect", color = theme.background) }
                                TextButton(onClick = { editing = p; error = null; showEditor = true }) {
                                    Icon(Icons.Default.Edit, contentDescription = null, tint = theme.accent)
                                    Text(" Edit", color = theme.accent)
                                }
                                TextButton(onClick = { deleteTarget = p }) {
                                    Icon(Icons.Default.Delete, contentDescription = null, tint = androidx.compose.ui.graphics.Color(0xFFFF8A80))
                                    Text(" Delete", color = androidx.compose.ui.graphics.Color(0xFFFF8A80))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        SshProfileEditorDialog(
            theme = theme,
            initial = editing,
            error = error,
            onDismiss = { showEditor = false; error = null },
            onSave = { name, host, port, username, keyPath ->
                val err = SshProfileStore.validate(name, host, port, username, keyPath)
                if (err != null) { error = err; return@SshProfileEditorDialog }
                val profile = SshProfile(
                    id = editing?.id ?: UUID.randomUUID().toString(),
                    name = name.trim(),
                    host = host.trim(),
                    port = port.trim().toInt(),
                    username = username.trim(),
                    keyPath = keyPath.trim()
                )
                val next = profiles.toMutableList()
                val idx = next.indexOfFirst { it.id == profile.id }
                if (idx >= 0) next[idx] = profile else next.add(0, profile)
                persist(next)
                showEditor = false
                error = null
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = theme.surface,
            titleContentColor = theme.foreground,
            textContentColor = theme.foreground,
            title = { Text("Delete SSH Profile") },
            text = { Text("Delete ${target.name} (${target.username}@${target.host})?") },
            confirmButton = {
                TextButton(onClick = {
                    persist(profiles.filterNot { it.id == target.id })
                    deleteTarget = null
                }) { Text("Delete", color = androidx.compose.ui.graphics.Color(0xFFFF8A80)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel", color = theme.foreground) } }
        )
    }
}

@Composable
private fun SshProfileEditorDialog(
    theme: com.termuxlite.app.terminal.TerminalTheme,
    initial: SshProfile?,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (name: String, host: String, port: String, username: String, keyPath: String) -> Unit
) {
    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var host by remember(initial?.id) { mutableStateOf(initial?.host ?: "") }
    var port by remember(initial?.id) { mutableStateOf(initial?.port?.toString() ?: "22") }
    var username by remember(initial?.id) { mutableStateOf(initial?.username ?: "") }
    var keyPath by remember(initial?.id) { mutableStateOf(initial?.keyPath ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = theme.surface,
        titleContentColor = theme.foreground,
        textContentColor = theme.foreground,
        title = { Text(if (initial == null) "Add SSH Profile" else "Edit SSH Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") })
                OutlinedTextField(value = host, onValueChange = { host = it }, singleLine = true, label = { Text("Host") })
                OutlinedTextField(value = port, onValueChange = { port = it }, singleLine = true, label = { Text("Port") })
                OutlinedTextField(value = username, onValueChange = { username = it }, singleLine = true, label = { Text("Username") })
                OutlinedTextField(value = keyPath, onValueChange = { keyPath = it }, singleLine = true, label = { Text("Key path (optional)") })
                if (error != null) Text(error, color = androidx.compose.ui.graphics.Color(0xFFFF8A80), fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, host, port, username, keyPath) }) { Text("Save", color = theme.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = theme.foreground) } }
    )
}
