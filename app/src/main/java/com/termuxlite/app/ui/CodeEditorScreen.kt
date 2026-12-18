package com.termuxlite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.TerminalViewModel
import java.io.File

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
@Composable
fun CodeEditorScreen(viewModel: TerminalViewModel) {
    val theme by viewModel.theme.collectAsState()
    val editorFile by viewModel.editorFile.collectAsState()
    val initialText by viewModel.editorInitialContent.collectAsState()
    val customFontPath by viewModel.customFontPath.collectAsState()

    val codeFont = remember(customFontPath) {
        val f = customFontPath?.let { File(it) }
        if (f != null && f.exists()) runCatching { FontFamily(Font(f)) }.getOrDefault(FontFamily.Monospace)
        else FontFamily.Monospace
    }

    var tfv by remember(editorFile, initialText) { mutableStateOf(TextFieldValue(initialText)) }
    var savedText by remember(editorFile, initialText) { mutableStateOf(initialText) }
    val undoStack = remember(editorFile) { mutableStateListOf<TextFieldValue>() }
    val redoStack = remember(editorFile) { mutableStateListOf<TextFieldValue>() }

    var wordWrap by remember { mutableStateOf(false) }
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }

    val isDirty = tfv.text != savedText
    val ext = editorFile?.extension?.lowercase().orEmpty()
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    var showDiscardDialog by remember { mutableStateOf(false) }

    fun requestExit() {
        if (isDirty) showDiscardDialog = true else viewModel.navigate(AppDestination.FILES)
    }

    BackHandler { requestExit() }

    val highlighter = remember(ext, theme) {
        VisualTransformation { text ->
            TransformedText(highlightCode(text.text, ext, theme.accent, theme.foreground), OffsetMapping.Identity)
        }
    }

    val codingSymbols = listOf(
        "    " to "TAB", "{" to "{", "}" to "}", "(" to "(", ")" to ")",
        "[" to "[", "]" to "]", ";" to ";", "=" to "=", "\"" to "\"",
        "'" to "'", "->" to "->", "=>" to "=>", "::" to "::", "#" to "#"
    )

    fun updateValue(next: TextFieldValue) {
        if (next.text != tfv.text) {
            undoStack.add(tfv)
            if (undoStack.size > 60) undoStack.removeAt(0)
            redoStack.clear()
        }
        tfv = next
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Surface(color = theme.surface) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { requestExit() }) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = theme.foreground)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = (if (isDirty) "● " else "") + (editorFile?.name ?: "Untitled"),
                        color = if (isDirty) theme.accent else theme.foreground,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1
                    )
                    Text(
                        text = "${tfv.text.count { it == '\n' } + 1} lines • ${ext.ifEmpty { "txt" }}",
                        color = theme.foreground.copy(alpha = 0.65f),
                        fontSize = 11.sp
                    )
                }
                IconButton(
                    enabled = undoStack.isNotEmpty(),
                    onClick = {
                        if (undoStack.isNotEmpty()) {
                            redoStack.add(tfv)
                            tfv = undoStack.removeAt(undoStack.lastIndex)
                        }
                    }
                ) {
                    Icon(Icons.Default.Undo, contentDescription = "Undo", tint = theme.foreground)
                }
                IconButton(
                    enabled = redoStack.isNotEmpty(),
                    onClick = {
                        if (redoStack.isNotEmpty()) {
                            undoStack.add(tfv)
                            tfv = redoStack.removeAt(redoStack.lastIndex)
                        }
                    }
                ) {
                    Icon(Icons.Default.Redo, contentDescription = "Redo", tint = theme.foreground)
                }
                IconButton(onClick = { showFindBar = !showFindBar }) {
                    Icon(Icons.Default.Search, contentDescription = "Find", tint = if (showFindBar) theme.accent else theme.foreground)
                }
                IconButton(onClick = { wordWrap = !wordWrap }) {
                    Icon(Icons.Default.WrapText, contentDescription = "Wrap", tint = if (wordWrap) theme.accent else theme.foreground)
                }
                IconButton(onClick = {
                    if (viewModel.saveEditorContent(tfv.text)) savedText = tfv.text
                }) {
                    Icon(Icons.Default.Save, contentDescription = "Save", tint = theme.accent)
                }
                IconButton(onClick = {
                    val f = editorFile
                    if (f != null) {
                        if (viewModel.saveEditorContent(tfv.text)) savedText = tfv.text
                        viewModel.runCodeFile(f)
                    }
                }) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Run", tint = Color(0xFF4ADE80))
                }
            }
        }

        if (showFindBar) {
            Surface(color = theme.surface.copy(alpha = 0.95f)) {
                Column(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = findQuery,
                            onValueChange = { findQuery = it },
                            placeholder = { Text("Find", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            if (findQuery.isNotEmpty()) {
                                val start = tfv.selection.end.coerceIn(0, tfv.text.length)
                                val idx = tfv.text.indexOf(findQuery, start, ignoreCase = true)
                                    .let { if (it < 0) tfv.text.indexOf(findQuery, 0, ignoreCase = true) else it }
                                if (idx >= 0) {
                                    tfv = tfv.copy(selection = androidx.compose.ui.text.TextRange(idx, idx + findQuery.length))
                                }
                            }
                        }) { Text("Next") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            placeholder = { Text("Replace", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            if (findQuery.isNotEmpty()) {
                                updateValue(tfv.copy(text = tfv.text.replace(findQuery, replaceQuery, ignoreCase = true)))
                            }
                        }) { Text("Replace All") }
                    }
                }
            }
        }

        val lineCount = remember(tfv.text) { (tfv.text.count { it == '\n' } + 1).coerceAtLeast(1) }
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(vScroll)
        ) {
            Column(
                modifier = Modifier
                    .background(theme.surface.copy(alpha = 0.65f))
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.End
            ) {
                for (i in 1..lineCount) {
                    Text(
                        text = i.toString(),
                        color = theme.foreground.copy(alpha = 0.45f),
                        fontFamily = codeFont,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .then(if (wordWrap) Modifier else Modifier.horizontalScroll(hScroll))
                    .padding(10.dp)
            ) {
                BasicTextField(
                    value = tfv,
                    onValueChange = { updateValue(it) },
                    textStyle = TextStyle(
                        color = theme.foreground,
                        fontFamily = codeFont,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    ),
                    cursorBrush = SolidColor(theme.cursor),
                    visualTransformation = highlighter,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 420.dp)
                )
            }
        }

        Surface(color = theme.surface) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                codingSymbols.forEach { (insert, label) ->
                    Surface(
                        color = theme.background,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable {
                            val start = tfv.selection.min
                            val end = tfv.selection.max
                            val next = tfv.text.replaceRange(start, end, insert)
                            val pos = start + insert.length
                            updateValue(TextFieldValue(next, androidx.compose.ui.text.TextRange(pos)))
                        }
                    ) {
                        Text(
                            text = label,
                            color = theme.foreground,
                            fontFamily = codeFont,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Surface(
                    color = theme.accent.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable {
                        editorFile?.let { f ->
                            if (viewModel.saveEditorContent(tfv.text)) savedText = tfv.text
                            viewModel.openInTerminalEditor(f)
                        }
                    }
                ) {
                    Text(
                        text = "Nano",
                        color = theme.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = theme.surface,
            title = { Text("Discard changes?", color = theme.foreground) },
            text = { Text("You have unsaved changes in ${editorFile?.name ?: "this file"}.", color = theme.foreground.copy(alpha = 0.8f)) },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    viewModel.navigate(AppDestination.FILES)
                }) { Text("Discard", color = Color(0xFFFF8A80)) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) { Text("Keep editing", color = theme.accent) }
            }
        )
    }
}

private fun highlightCode(text: String, ext: String, accent: Color, base: Color): AnnotatedString {
    val keywords = setOf(
        "def", "class", "import", "from", "return", "if", "elif", "else", "for", "while",
        "try", "except", "with", "as", "async", "await", "function", "const", "let", "var",
        "fun", "val", "package", "public", "private", "void", "int", "float", "double", "struct",
        "include", "true", "false", "null", "None", "True", "False"
    )
    return buildAnnotatedString {
        append(text)
        addStyle(SpanStyle(color = base), 0, text.length)
        Regex("\\b[A-Za-z_][A-Za-z0-9_]*\\b").findAll(text).forEach { m ->
            if (m.value in keywords) {
                addStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
            }
        }
        Regex("(\"[^\"\\n]*\"|'[^'\\n]*')").findAll(text).forEach { m ->
            addStyle(SpanStyle(color = Color(0xFFFACC15)), m.range.first, m.range.last + 1)
        }
        val commentPattern = if (ext in listOf("py", "sh", "yaml", "yml", "toml")) "#[^\\n]*" else "//[^\\n]*"
        Regex(commentPattern).findAll(text).forEach { m ->
            addStyle(SpanStyle(color = Color(0xFF6B7280)), m.range.first, m.range.last + 1)
        }
    }
}
