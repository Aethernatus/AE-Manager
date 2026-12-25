package com.example.ui.screens.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.KeyboardReturn
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.FindReplace

import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.editor.CodeLanguage
import com.example.core.editor.CodeTextEngine
import com.example.core.editor.SyntaxHighlightTransformation
import com.example.core.editor.SyntaxPalette
import com.example.ui.components.StudioBadge
import com.example.ui.components.studioTextFieldColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors

private val QUICK_CODE_SYMBOLS = listOf(
    "    " to "Tab",
    ":" to ":",
    ";" to ";",
    "{" to "{",
    "}" to "}",
    "(" to "(",
    ")" to ")",
    "[" to "[",
    "]" to "]",
    "\"" to "\"",
    "'" to "'",
    "=" to "=",
    "<" to "<",
    ">" to ">",
    "/" to "/",
    "," to ",",
    "_" to "_",
    "#" to "#",
    "$" to "$",
    "." to "."
)

/**
 * High-precision Compose code editor designed so the cursor NEVER freezes or jumps:
 * - Always binds [TextFieldValue] (preserving selection and IME composition).
 * - Uses [SyntaxHighlightTransformation] with [androidx.compose.ui.text.input.OffsetMapping.Identity] (strict 1:1 length).
 * - Smart auto-indent on Enter after `:`, `{`, `(`, `[`, or `<tag>`.
 * - Dedicated cursor-arrow (`←`/`→`), Return (`↵`), Undo/Redo, and symbol accessory bar above keyboard.
 */
@Composable
fun CodeEditorPanel(
    initialText: String,
    language: CodeLanguage,
    onTextChanged: (String) -> Unit,
    modifier: Modifier = Modifier,
    errorBanner: String? = null,
    resetKey: Any = language
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var value by remember(resetKey) { mutableStateOf(TextFieldValue(initialText)) }
    val undoStack = remember(resetKey) { mutableStateListOf<TextFieldValue>() }
    val redoStack = remember(resetKey) { mutableStateListOf<TextFieldValue>() }
    var showFindReplace by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var useRegex by remember { mutableStateOf(false) }
    var ignoreCase by remember { mutableStateOf(true) }
    var replaceFeedback by remember { mutableStateOf<String?>(null) }
    var wordWrap by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()

    val visualTransformation = remember(language, cs, studio) {
        SyntaxHighlightTransformation(
            language = language,
            palette = SyntaxPalette(
                keyword = cs.primary,
                string = studio.verified,
                comment = studio.textMuted,
                number = studio.warning,
                tag = cs.primary.copy(alpha = 0.9f),
                attribute = cs.onPrimaryContainer,
                directive = studio.directive,
                register = studio.verifiedOnContainer,
                defaultText = cs.onSurface
            )
        )
    }

    LaunchedEffect(initialText, resetKey) {
        if (value.text != initialText && undoStack.isEmpty()) {
            value = TextFieldValue(initialText)
        }
    }

    fun pushUndoAndUpdate(next: TextFieldValue) {
        if (next.text != value.text) {
            undoStack.add(value)
            if (undoStack.size > 60) undoStack.removeAt(0)
            redoStack.clear()
        }
        value = next
        onTextChanged(next.text)
    }

    val lineCount = remember(value.text) {
        var count = 1
        val txt = value.text
        for (i in txt.indices) if (txt[i] == '\n') count++
        count
    }

    val cursorLineCol = remember(value.text, value.selection.start) {
        val pos = value.selection.start.coerceIn(0, value.text.length)
        var line = 1
        var lastNl = -1
        for (i in 0 until pos) {
            if (value.text[i] == '\n') {
                line++
                lastNl = i
            }
        }
        line to (pos - lastNl)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .background(studio.codeSurface)
    ) {
        // Editor status & action strip
        Surface(
            color = cs.surface,
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioBadge(
                    label = language.label,
                    containerColor = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Ln ${cursorLineCol.first}, Col ${cursorLineCol.second}",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.testTag("editor_cursor_indicator")
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = {
                        if (undoStack.isNotEmpty()) {
                            redoStack.add(value)
                            value = undoStack.removeAt(undoStack.lastIndex)
                            onTextChanged(value.text)
                        }
                    },
                    enabled = undoStack.isNotEmpty(),
                    modifier = Modifier.testTag("editor_undo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Undo,
                        contentDescription = "Undo",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = {
                        if (redoStack.isNotEmpty()) {
                            undoStack.add(value)
                            value = redoStack.removeAt(redoStack.lastIndex)
                            onTextChanged(value.text)
                        }
                    },
                    enabled = redoStack.isNotEmpty(),
                    modifier = Modifier.testTag("editor_redo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Redo,
                        contentDescription = "Redo",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = { wordWrap = !wordWrap },
                    modifier = Modifier.testTag("editor_wrap_toggle")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.WrapText,
                        contentDescription = "Toggle Word Wrap",
                        tint = if (wordWrap) cs.primary else cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = { showFindReplace = !showFindReplace },
                    modifier = Modifier.testTag("editor_find_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FindReplace,
                        contentDescription = "Cari dan Ganti",
                        tint = if (showFindReplace) cs.primary else cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Error banner (e.g., XML or Smali syntax error)
        AnimatedVisibility(visible = errorBanner != null) {
            errorBanner?.let { msg ->
                Surface(
                    color = cs.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Find & Replace collapsible bar
        AnimatedVisibility(visible = showFindReplace) {
            Surface(
                color = cs.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = findQuery,
                            onValueChange = { findQuery = it },
                            label = { Text("Cari") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("editor_find_input")
                        )
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            label = { Text("Ganti") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("editor_replace_input")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        androidx.compose.material3.FilterChip(
                            selected = useRegex,
                            onClick = { useRegex = !useRegex },
                            label = { Text("Regex") },
                            modifier = Modifier.testTag("editor_regex_chip")
                        )
                        androidx.compose.material3.FilterChip(
                            selected = !ignoreCase,
                            onClick = { ignoreCase = !ignoreCase },
                            label = { Text("Aa") },
                            modifier = Modifier.testTag("editor_case_chip")
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            if (findQuery.isNotEmpty()) {
                                val opts = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
                                val regex = runCatching {
                                    if (useRegex) Regex(findQuery, opts) else Regex(Regex.escape(findQuery), opts)
                                }.getOrElse {
                                    replaceFeedback = "Regex error: ${it.message}"
                                    return@TextButton
                                }
                                val start = (value.selection.end).coerceIn(0, value.text.length)
                                val match = regex.find(value.text, start) ?: regex.find(value.text, 0)
                                if (match != null) {
                                    value = value.copy(
                                        selection = androidx.compose.ui.text.TextRange(match.range.first, match.range.last + 1)
                                    )
                                    val ln = value.text.take(match.range.first).count { it == '\n' } + 1
                                    replaceFeedback = "Ditemukan di baris $ln"
                                } else {
                                    replaceFeedback = "Tidak ditemukan"
                                }
                            }
                        }) {
                            Text("Berikutnya")
                        }
                        Button(
                            onClick = {
                                if (findQuery.isEmpty()) return@Button
                                if (useRegex) {
                                    val opts = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
                                    val regex = runCatching { Regex(findQuery, opts) }.getOrElse {
                                        replaceFeedback = "Regex error: ${it.message}"
                                        return@Button
                                    }
                                    val matches = regex.findAll(value.text).count()
                                    if (matches > 0) {
                                        val replaced = runCatching { regex.replace(value.text, replaceQuery) }.getOrElse {
                                            replaceFeedback = "Replace error: ${it.message}"
                                            return@Button
                                        }
                                        pushUndoAndUpdate(TextFieldValue(replaced))
                                        replaceFeedback = "$matches diganti (regex)"
                                    } else {
                                        replaceFeedback = "0 cocok"
                                    }
                                } else {
                                    val (updated, count) = CodeTextEngine.replaceAll(value, findQuery, replaceQuery, ignoreCase)
                                    if (count > 0) {
                                        pushUndoAndUpdate(updated)
                                        replaceFeedback = "$count diganti"
                                    } else {
                                        replaceFeedback = "0 cocok"
                                    }
                                }
                            },
                            modifier = Modifier.testTag("editor_replace_all_button")
                        ) {
                            Text("Ganti Semua")
                        }
                    }
                    if (replaceFeedback != null) {
                        Text(
                            text = replaceFeedback ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = studio.verified
                        )
                    }
                }
            }
        }

        // Scrollable code area with line gutter
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(verticalScroll)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                // Line number gutter
                Column(
                    modifier = Modifier
                        .width(44.dp)
                        .background(cs.surface.copy(alpha = 0.65f))
                        .padding(top = 12.dp, bottom = 24.dp, end = 6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    val gutterText = remember(lineCount) {
                        (1..lineCount).joinToString("\n")
                    }
                    Text(
                        text = gutterText,
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            color = studio.textMuted,
                            textAlign = TextAlign.End
                        )
                    )
                }

                // Editable code surface
                val editorHorizontalModifier = if (wordWrap) {
                    Modifier.fillMaxWidth()
                } else {
                    Modifier
                        .horizontalScroll(horizontalScroll)
                        .defaultMinSize(minWidth = 340.dp)
                }

                BasicTextField(
                    value = value,
                    onValueChange = { incoming ->
                        val processed = CodeTextEngine.processImeTextChange(value, incoming)
                        pushUndoAndUpdate(processed)
                    },
                    visualTransformation = visualTransformation,
                    textStyle = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = cs.onSurface
                    ),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii
                    ),
                    modifier = editorHorizontalModifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 320.dp)
                        .padding(start = 10.dp, end = 16.dp, top = 12.dp, bottom = 48.dp)
                        .focusRequester(focusRequester)
                        .testTag("code_editor_textfield")
                )
            }
        }

        // Precision coding accessory toolbar (cursor arrows, smart Return, quick symbols)
        Surface(
            color = cs.surfaceContainerHigh,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = {
                        value = CodeTextEngine.moveCursor(value, -1)
                        focusRequester.requestFocus()
                    },
                    modifier = Modifier.testTag("editor_cursor_left")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = "Geser kursor kiri",
                        tint = cs.primary
                    )
                }
                IconButton(
                    onClick = {
                        value = CodeTextEngine.moveCursor(value, 1)
                        focusRequester.requestFocus()
                    },
                    modifier = Modifier.testTag("editor_cursor_right")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "Geser kursor kanan",
                        tint = cs.primary
                    )
                }
                IconButton(
                    onClick = {
                        pushUndoAndUpdate(CodeTextEngine.applyEnterWithAutoIndent(value))
                        focusRequester.requestFocus()
                    },
                    modifier = Modifier.testTag("editor_smart_enter")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardReturn,
                        contentDescription = "Baris baru otomatis (indent)",
                        tint = studio.verified
                    )
                }
                for ((snippet, label) in QUICK_CODE_SYMBOLS) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(36.dp)
                            .defaultMinSize(minWidth = 38.dp)
                            .background(cs.surface, RoundedCornerShape(8.dp))
                            .clickable {
                                val next = CodeTextEngine.insertAtCursor(value, snippet)
                                pushUndoAndUpdate(next)
                                focusRequester.requestFocus()
                            }
                            .padding(horizontal = 10.dp)
                            .testTag("editor_symbol_$label"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurface
                        )
                    }
                }
            }
        }
    }
}
