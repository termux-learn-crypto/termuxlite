package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.TerminalViewModel

private data class PackageItem(
    val id: String,
    val aptPackages: String = id,
    val title: String = id,
    val description: String,
    val category: String,
    val note: String
)

private val curatedPackages = listOf(
    // Essential
    PackageItem("curl", description = "Transfer data from URLs (HTTP, FTP, etc.)", category = "Essential", note = "~small"),
    PackageItem("wget", description = "Non-interactive file downloader", category = "Essential", note = "~small"),
    PackageItem("git", description = "Distributed version control system", category = "Essential", note = "~medium"),
    PackageItem("vim", description = "Powerful terminal text editor", category = "Essential", note = "~medium"),
    PackageItem("nano", description = "Simple terminal text editor", category = "Essential", note = "~small"),
    PackageItem("tmux", description = "Terminal multiplexer for sessions/panes", category = "Essential", note = "~small"),
    PackageItem("htop", description = "Interactive process viewer", category = "Essential", note = "~small"),
    PackageItem("unzip", description = "Extract .zip archives", category = "Essential", note = "~small"),
    PackageItem("zip", description = "Create .zip archives", category = "Essential", note = "~small"),
    PackageItem("openssh-client", description = "SSH client for remote access", category = "Essential", note = "~small"),

    // Dev
    PackageItem(
        id = "python3",
        aptPackages = "python3 python3-pip python3-venv",
        title = "python3",
        description = "Python 3 runtime, pip, and venv",
        category = "Dev",
        note = "~large"
    ),
    PackageItem(
        id = "nodejs",
        aptPackages = "nodejs npm",
        title = "nodejs",
        description = "Node.js runtime and npm package manager",
        category = "Dev",
        note = "~large"
    ),
    PackageItem(
        id = "build-essential",
        aptPackages = "build-essential gcc make",
        title = "build-essential",
        description = "GCC, make, and core build tools",
        category = "Dev",
        note = "~large"
    ),
    PackageItem("clang", description = "LLVM C/C++ compiler", category = "Dev", note = "~large"),
    PackageItem("golang", description = "Go programming language toolchain", category = "Dev", note = "~large"),
    PackageItem(
        id = "rustc",
        aptPackages = "rustc cargo",
        title = "rust",
        description = "Rust compiler and Cargo package manager",
        category = "Dev",
        note = "~large"
    ),
    PackageItem("sqlite3", description = "SQLite command-line database tool", category = "Dev", note = "~small"),
    PackageItem("jq", description = "Command-line JSON processor", category = "Dev", note = "~small"),

    // Kali Tools (security & networking)
    PackageItem("nmap", description = "Network scanner and host/service discovery", category = "Kali Tools", note = "~medium"),
    PackageItem("netcat-traditional", description = "TCP/UDP networking Swiss army knife", category = "Kali Tools", note = "~small"),
    PackageItem("dnsutils", description = "DNS lookup tools (dig, nslookup)", category = "Kali Tools", note = "~small"),
    PackageItem("whois", description = "Domain/IP registration lookup", category = "Kali Tools", note = "~small"),
    PackageItem("tcpdump", description = "Packet capture and network analyzer", category = "Kali Tools", note = "~small"),
    PackageItem("hydra", description = "Fast network login/password auditor", category = "Kali Tools", note = "~medium"),
    PackageItem("sqlmap", description = "Automated SQL injection testing tool", category = "Kali Tools", note = "~medium"),
    PackageItem("nikto", description = "Web server vulnerability scanner", category = "Kali Tools", note = "~medium"),
    PackageItem("gobuster", description = "Directory/DNS brute-force scanner", category = "Kali Tools", note = "~medium"),
    PackageItem("john", description = "John the Ripper password cracker", category = "Kali Tools", note = "~medium"),
    PackageItem("metasploit-framework", description = "Penetration testing framework", category = "Kali Tools", note = "very large")
)

private val categories = listOf("All", "Essential", "Dev", "Kali Tools", "Installed")
@Composable
fun PackagesScreen(viewModel: TerminalViewModel) {
    val theme by viewModel.theme.collectAsState()
    val installingPackage by viewModel.installingPackage.collectAsState()
    val installLog by viewModel.packageInstallLog.collectAsState()
    val installedPackages by viewModel.installedPackages.collectAsState()
    val clipboard = LocalClipboardManager.current

    var search by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var customPackage by remember { mutableStateOf("") }
    var showOutput by remember { mutableStateOf(false) }
    var confirmUninstall by remember { mutableStateOf<PackageItem?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshInstalledPackages()
    }
    LaunchedEffect(installingPackage, installLog) {
        if (installingPackage != null || installLog.isNotBlank()) showOutput = true
    }

    val filtered = remember(search, selectedCategory, installedPackages) {
        val q = search.trim().lowercase()
        curatedPackages.filter { item ->
            val installed = item.id in installedPackages
            val matchesCategory = when (selectedCategory) {
                "All" -> true
                "Installed" -> installed
                else -> item.category == selectedCategory
            }
            val matchesSearch = q.isEmpty() ||
                item.id.lowercase().contains(q) ||
                item.title.lowercase().contains(q) ||
                item.description.lowercase().contains(q) ||
                item.aptPackages.lowercase().contains(q) ||
                item.category.lowercase().contains(q)
            matchesCategory && matchesSearch
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.surface)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { viewModel.navigate(AppDestination.TERMINAL) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = theme.foreground)
                }
                Text(
                    text = "Packages",
                    color = theme.foreground,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { viewModel.updatePackageRepos() },
                    enabled = installingPackage == null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = theme.accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Update Repos", color = theme.accent, fontSize = 12.sp)
                }
                Spacer(Modifier.width(4.dp))
            }

            // Search
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                singleLine = true,
                placeholder = { Text("Search packages...", color = theme.foreground.copy(alpha = 0.45f)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = theme.foreground.copy(alpha = 0.7f)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = theme.foreground,
                    unfocusedTextColor = theme.foreground,
                    focusedBorderColor = theme.accent,
                    unfocusedBorderColor = theme.foreground.copy(alpha = 0.2f),
                    cursorColor = theme.accent,
                    focusedContainerColor = theme.surface,
                    unfocusedContainerColor = theme.surface
                ),
                shape = RoundedCornerShape(10.dp)
            )

            // Category chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                categories.forEach { cat ->
                    val selected = selectedCategory == cat
                    Surface(
                        color = if (selected) theme.accent.copy(alpha = 0.2f) else theme.surface,
                        shape = RoundedCornerShape(999.dp),
                        onClick = { selectedCategory = cat }
                    ) {
                        Text(
                            text = cat,
                            color = if (selected) theme.accent else theme.foreground.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            // Install custom
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = customPackage,
                    onValueChange = { customPackage = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("Install custom apt package...", color = theme.foreground.copy(alpha = 0.45f), fontSize = 13.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = theme.foreground,
                        unfocusedTextColor = theme.foreground,
                        focusedBorderColor = theme.accent,
                        unfocusedBorderColor = theme.foreground.copy(alpha = 0.2f),
                        cursorColor = theme.accent,
                        focusedContainerColor = theme.surface,
                        unfocusedContainerColor = theme.surface
                    ),
                    shape = RoundedCornerShape(10.dp)
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        viewModel.installCustomPackage(customPackage)
                        customPackage = ""
                    },
                    enabled = installingPackage == null && customPackage.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = theme.accent),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text("Install", color = theme.background, fontWeight = FontWeight.SemiBold)
                }
            }

            // Package list
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = rememberLazyListState(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    val installed = item.id in installedPackages
                    val busy = installingPackage != null
                    val isThisInstalling = installingPackage == item.id || installingPackage == "remove:${item.id}"
                    Surface(
                        color = theme.surface,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = item.title,
                                        color = theme.foreground,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    CategoryTag(text = item.category, accent = theme.accent, fg = theme.foreground)
                                    if (installed) {
                                        Spacer(Modifier.width(6.dp))
                                        CategoryTag(text = "Installed", accent = Color(0xFF7EE787), fg = theme.foreground)
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = item.description,
                                    color = theme.foreground.copy(alpha = 0.72f),
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "${item.aptPackages} • ${item.note}",
                                    color = theme.foreground.copy(alpha = 0.45f),
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            if (isThisInstalling) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = theme.accent,
                                    strokeWidth = 2.dp
                                )
                            } else if (installed) {
                                OutlinedButton(
                                    onClick = { confirmUninstall = item },
                                    enabled = !busy,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Remove", color = Color(0xFFFF8A80), fontSize = 12.sp)
                                }
                            } else {
                                Button(
                                    onClick = { viewModel.installPackage(item.id, item.aptPackages) },
                                    enabled = !busy,
                                    colors = ButtonDefaults.buttonColors(containerColor = theme.accent),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, tint = theme.background, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Install", color = theme.background, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            text = if (selectedCategory == "Installed") "No installed packages found." else "No packages match your search.",
                            color = theme.foreground.copy(alpha = 0.6f),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
                item { Spacer(Modifier.height(if (showOutput) 8.dp else 72.dp)) }
            }

            // Install output panel
            if (showOutput) {
                Surface(
                    color = Color(0xFF0F141A),
                    shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
                    tonalElevation = 2.dp,
                    shadowElevation = 8.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (installingPackage != null) "Install Output — ${installingPackage}" else "Install Output",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            if (installingPackage != null) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = theme.accent,
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            IconButton(onClick = { clipboard.setText(AnnotatedString(installLog)) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
                            }
                            IconButton(onClick = { viewModel.clearPackageInstallLog() }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.Delete, contentDescription = "Clear", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
                            }
                            IconButton(onClick = { showOutput = false }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
                            }
                        }
                        val logScroll = rememberScrollState()
                        LaunchedEffect(installLog) {
                            logScroll.animateScrollTo(logScroll.maxValue)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 90.dp, max = 180.dp)
                                .background(Color(0xFF090D12), RoundedCornerShape(8.dp))
                                .padding(8.dp)
                        ) {
                            Text(
                                text = installLog.ifBlank { "No output yet." },
                                color = Color(0xFFB9F6CA),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                modifier = Modifier.verticalScroll(logScroll)
                            )
                        }
                    }
                }
            }
        }
    }

    confirmUninstall?.let { item ->
        AlertDialog(
            onDismissRequest = { if (installingPackage == null) confirmUninstall = null },
            containerColor = Color(0xFF1E242B),
            title = { Text("Uninstall ${item.title}?", color = Color.White) },
            text = {
                Text(
                    "This will run apt-get remove for:\n${item.aptPackages}",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toRemove = item
                        confirmUninstall = null
                        viewModel.uninstallPackage(toRemove.id, toRemove.aptPackages)
                    },
                    enabled = installingPackage == null
                ) { Text("Uninstall", color = Color(0xFFFF8A80)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUninstall = null }) { Text("Cancel", color = Color.White) }
            }
        )
    }
}

@Composable
private fun CategoryTag(text: String, accent: Color, fg: Color) {
    val color = when (text) {
        "Essential" -> Color(0xFF64B5F6)
        "Dev" -> Color(0xFFFFCC80)
        "Kali Tools" -> Color(0xFFEF9A9A)
        "Installed" -> Color(0xFF7EE787)
        else -> accent
    }
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}
