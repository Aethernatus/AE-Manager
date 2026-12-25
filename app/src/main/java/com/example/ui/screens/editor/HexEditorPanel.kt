package com.example.ui.screens.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.LocationSearching
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.editor.BinaryIntelEngine
import com.example.core.editor.InspectorValueType
import com.example.core.editor.PatchResult
import com.example.core.editor.TextSearchEncoding
import com.example.ui.components.studioTextFieldColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors

private const val HEX_PAGE_SIZE = 512 // 64 rows x 8 bytes

private enum class HexSearchMode(val label: String) {
    HEX("Hex"),
    UTF8("UTF-8"),
    UTF16LE("UTF-16LE")
}

private enum class MultiEditFormat(val label: String) {
    HEX("Hex"),
    UTF8("UTF-8"),
    UTF16LE("UTF-16LE")
}

/**
 * Full-featured Hex Editor for `.bin`, `.so`, and raw binary files:
 * - Undo / Redo history (passed from parent so state persists across tab switches)
 * - Go To Offset (hex `0x...` or decimal)
 * - Hex / UTF-8 / UTF-16LE search with Find Next & wrap-around highlight
 * - Batch Replace All Hex (safe same-length default, optional resize)
 * - Multi-byte Overwrite / Insert (Hex, UTF-8, UTF-16LE)
 * - Fill/Insert range & Delete byte range
 * - Live editable Data Inspector (Int8..Int64, UInt8..UInt32, Float32, Double64, LE/BE)
 */
@Composable
fun HexEditorPanel(
    bytes: ByteArray,
    isElfSo: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onBytesUpdated: (ByteArray, String) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var selectedOffset by remember { mutableIntStateOf(0) }
    var littleEndian by remember { mutableStateOf(true) }
    var hexPage by remember { mutableIntStateOf(0) }
    var searchMode by remember { mutableStateOf(HexSearchMode.HEX) }
    var searchQuery by remember { mutableStateOf("") }
    var lastMatchStart by remember { mutableIntStateOf(-1) }
    var lastMatchLen by remember { mutableIntStateOf(0) }

    // Dialog states
    var showGoToDialog by remember { mutableStateOf(false) }
    var showMultiEditDialog by remember { mutableStateOf(false) }
    var showReplaceAllDialog by remember { mutableStateOf(false) }
    var showFillInsertDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var editingInspectorType by remember { mutableStateOf<InspectorValueType?>(null) }

    val safeSelectedOffset = selectedOffset.coerceIn(0, (bytes.size - 1).coerceAtLeast(0))
    val totalPages = ((bytes.size + HEX_PAGE_SIZE - 1) / HEX_PAGE_SIZE).coerceAtLeast(1)
    val safePage = hexPage.coerceIn(0, totalPages - 1)
    val pageStart = safePage * HEX_PAGE_SIZE
    val pageEnd = minOf(bytes.size, pageStart + HEX_PAGE_SIZE)
    val rowOffsets = remember(pageStart, pageEnd) {
        (pageStart until pageEnd step 8).toList()
    }
    val inspector = remember(bytes, safeSelectedOffset, littleEndian) {
        BinaryIntelEngine.inspectDataAtOffset(bytes, safeSelectedOffset, littleEndian)
    }

    fun jumpToOffset(target: Int) {
        if (bytes.isEmpty()) return
        val clamped = target.coerceIn(0, bytes.size - 1)
        selectedOffset = clamped
        hexPage = clamped / HEX_PAGE_SIZE
    }

    fun performSearch(fromNext: Boolean) {
        if (bytes.isEmpty() || searchQuery.isBlank()) {
            onMessage("Masukkan pola pencarian terlebih dahulu.")
            return
        }
        val start = if (fromNext && lastMatchStart >= 0) {
            (lastMatchStart + 1) % bytes.size
        } else {
            0
        }
        when (searchMode) {
            HexSearchMode.HEX -> {
                val pattern = BinaryIntelEngine.parseHexBytes(searchQuery)
                if (pattern == null) {
                    onMessage("Format hex tidak valid. Gunakan pasangan 00–FF (mis. 7F 45 4C 46).")
                    return
                }
                val idx = BinaryIntelEngine.findHexPattern(bytes, searchQuery, startOffset = start, wrapAround = true)
                if (idx >= 0) {
                    lastMatchStart = idx
                    lastMatchLen = pattern.size
                    jumpToOffset(idx)
                    onMessage("Ditemukan di 0x%06X (%d byte).".format(idx, pattern.size))
                } else {
                    lastMatchStart = -1
                    lastMatchLen = 0
                    onMessage("Pola hex tidak ditemukan.")
                }
            }
            HexSearchMode.UTF8, HexSearchMode.UTF16LE -> {
                val enc = if (searchMode == HexSearchMode.UTF16LE) TextSearchEncoding.UTF16LE else TextSearchEncoding.UTF8
                val (idx, len) = BinaryIntelEngine.findTextPattern(
                    bytes = bytes,
                    query = searchQuery,
                    encoding = enc,
                    startOffset = start,
                    wrapAround = true,
                    caseSensitive = false
                )
                if (idx >= 0) {
                    lastMatchStart = idx
                    lastMatchLen = len
                    jumpToOffset(idx)
                    onMessage("Teks (${enc.label}) ditemukan di 0x%06X.".format(idx))
                } else {
                    lastMatchStart = -1
                    lastMatchLen = 0
                    onMessage("Teks tidak ditemukan.")
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Pro Action Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surfaceContainer)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(
                onClick = onUndo,
                enabled = canUndo,
                modifier = Modifier.testTag("hex_undo_button")
            ) {
                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo perubahan hex")
            }
            IconButton(
                onClick = onRedo,
                enabled = canRedo,
                modifier = Modifier.testTag("hex_redo_button")
            ) {
                Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo perubahan hex")
            }
            HexToolChip(
                icon = Icons.Outlined.LocationSearching,
                label = "Go To",
                onClick = { showGoToDialog = true },
                testTag = "hex_goto_button"
            )
            HexToolChip(
                icon = Icons.Outlined.Edit,
                label = "Edit",
                enabled = bytes.isNotEmpty(),
                onClick = { showMultiEditDialog = true },
                testTag = "hex_edit_multi_button"
            )
            HexToolChip(
                icon = Icons.Outlined.FindReplace,
                label = "Replace",
                enabled = bytes.isNotEmpty(),
                onClick = { showReplaceAllDialog = true },
                testTag = "hex_replace_all_button"
            )
            HexToolChip(
                icon = Icons.Outlined.AddBox,
                label = "Fill/Sisip",
                onClick = { showFillInsertDialog = true },
                testTag = "hex_fill_insert_button"
            )
            HexToolChip(
                icon = Icons.Outlined.DeleteOutline,
                label = "Hapus",
                enabled = bytes.isNotEmpty(),
                onClick = { showDeleteDialog = true },
                testTag = "hex_delete_button"
            )
        }

        // Search Bar with Hex / UTF-8 / UTF-16LE modes + Find Next
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surface)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                for (mode in HexSearchMode.entries) {
                    FilterChip(
                        selected = searchMode == mode,
                        onClick = {
                            searchMode = mode
                            lastMatchStart = -1
                            lastMatchLen = 0
                        },
                        label = { Text(mode.label, fontSize = 11.sp) },
                        modifier = Modifier.testTag("hex_search_mode_${mode.name.lowercase()}")
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        lastMatchStart = -1
                        lastMatchLen = 0
                    },
                    placeholder = {
                        Text(
                            if (searchMode == HexSearchMode.HEX) "Cari Hex (7F 45 4C 46)" else "Cari teks (${searchMode.label})",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hex_search_input")
                )
                Button(
                    onClick = { performSearch(fromNext = lastMatchStart >= 0) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.testTag("hex_search_button")
                ) {
                    Text(if (lastMatchStart >= 0) "Lanjut" else "Cari")
                }
            }
        }

        // Hex table header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surfaceContainerLow)
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text("OFFSET", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = cs.primary, modifier = Modifier.width(56.dp))
            Text("HEX (8 BYTE)", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = cs.primary, modifier = Modifier.weight(1f))
            Text("ASCII", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = cs.primary, modifier = Modifier.width(68.dp))
        }

        if (bytes.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(studio.codeSurface),
                contentAlignment = Alignment.Center
            ) {
                Text("File kosong (0 byte). Gunakan tombol Fill/Sisip untuk menambah data.", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .background(studio.codeSurface),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(rowOffsets, key = { it }) { rowOff ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "%06X".format(rowOff),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = studio.textMuted,
                            modifier = Modifier.width(56.dp)
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            for (c in 0 until 8) {
                                val off = rowOff + c
                                if (off < bytes.size) {
                                    val isSelected = off == safeSelectedOffset
                                    val isMatch = lastMatchStart >= 0 && off >= lastMatchStart && off < lastMatchStart + lastMatchLen
                                    val bg = when {
                                        isSelected -> cs.primary
                                        isMatch -> studio.warningContainer
                                        else -> Color.Transparent
                                    }
                                    val fg = when {
                                        isSelected -> cs.onPrimary
                                        isMatch -> studio.warningOnContainer
                                        else -> cs.onSurface
                                    }
                                    val b = bytes[off].toInt() and 0xFF
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(bg)
                                            .clickable {
                                                if (safeSelectedOffset == off) showMultiEditDialog = true
                                                else selectedOffset = off
                                            }
                                            .padding(horizontal = 3.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "%02X".format(b),
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 11.sp,
                                            color = fg
                                        )
                                    }
                                }
                            }
                        }
                        val ascii = buildString {
                            for (c in 0 until 8) {
                                val off = rowOff + c
                                if (off < bytes.size) {
                                    val b = bytes[off].toInt() and 0xFF
                                    append(if (b in 32..126) b.toChar() else '.')
                                }
                            }
                        }
                        Text(
                            text = ascii,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = studio.verified,
                            modifier = Modifier.width(68.dp)
                        )
                    }
                }
            }
        }

        // Pagination strip (tapping page label opens Go To Offset)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surface)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = { if (safePage > 0) hexPage = safePage - 1 }, enabled = safePage > 0) {
                Text("Prev")
            }
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { showGoToDialog = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Hal ${safePage + 1}/$totalPages • 0x%X–0x%X".format(
                        pageStart,
                        (pageEnd - 1).coerceAtLeast(0)
                    ),
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
            TextButton(onClick = { if (safePage < totalPages - 1) hexPage = safePage + 1 }, enabled = safePage < totalPages - 1) {
                Text("Next")
            }
        }

        // Live Editable Data Inspector
        Surface(
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Data Inspector • 0x%06X (ketuk untuk edit)".format(inspector.offset),
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(6.dp))
                            .background(cs.primaryContainer)
                            .clickable { littleEndian = !littleEndian }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (littleEndian) "Little Endian" else "Big Endian",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onPrimaryContainer
                        )
                    }
                }
                val uint32Val = inspector.int32?.let { it.toLong() and 0xFFFFFFFFL }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    InspectorChip("Int8", inspector.int8?.toString()) { editingInspectorType = InspectorValueType.INT8 }
                    InspectorChip("UInt8", inspector.uint8?.toString()) { editingInspectorType = InspectorValueType.UINT8 }
                    InspectorChip("Int16", inspector.int16?.toString()) { editingInspectorType = InspectorValueType.INT16 }
                    InspectorChip("UInt16", inspector.uint16?.toString()) { editingInspectorType = InspectorValueType.UINT16 }
                    InspectorChip("Int32", inspector.int32?.toString()) { editingInspectorType = InspectorValueType.INT32 }
                    InspectorChip("UInt32", uint32Val?.toString()) { editingInspectorType = InspectorValueType.UINT32 }
                    InspectorChip("Int64", inspector.int64?.toString()) { editingInspectorType = InspectorValueType.INT64 }
                    InspectorChip("Float32", inspector.float32?.let { "%.4g".format(it) }) { editingInspectorType = InspectorValueType.FLOAT32 }
                    InspectorChip("Double64", inspector.double64?.let { "%.6g".format(it) }) { editingInspectorType = InspectorValueType.DOUBLE64 }
                }
                Text(
                    text = "Text: \"${inspector.utf8Preview}\"",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    // 1. Go To Offset Dialog
    if (showGoToDialog) {
        var offsetInput by remember { mutableStateOf("0x%X".format(safeSelectedOffset)) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showGoToDialog = false },
            title = { Text("Lompat ke Offset") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Rentang file: 0x0 s.d. 0x%X (%d byte). Bisa pakai hex (mis. 0x1A0) atau desimal.".format(
                            (bytes.size - 1).coerceAtLeast(0),
                            bytes.size
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = offsetInput,
                        onValueChange = { offsetInput = it; err = null },
                        label = { Text("Offset tujuan") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("hex_goto_input")
                    )
                    if (err != null) Text(err!!, color = cs.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsed = BinaryIntelEngine.parseOffsetInput(offsetInput, bytes.size)
                    if (parsed == null) {
                        err = "Offset tidak valid atau di luar ukuran file."
                    } else {
                        jumpToOffset(parsed)
                        showGoToDialog = false
                    }
                }) { Text("Lompat") }
            },
            dismissButton = { TextButton(onClick = { showGoToDialog = false }) { Text("Batal") } }
        )
    }

    // 2. Multi-Byte Overwrite / Insert Dialog (Hex, UTF-8, UTF-16LE)
    if (showMultiEditDialog && bytes.isNotEmpty()) {
        val defaultHex = remember(safeSelectedOffset, bytes) {
            val end = minOf(bytes.size, safeSelectedOffset + 4)
            BinaryIntelEngine.formatBytesHex(bytes.copyOfRange(safeSelectedOffset, end))
        }
        var format by remember { mutableStateOf(MultiEditFormat.HEX) }
        var input by remember { mutableStateOf(defaultHex) }
        var insertMode by remember { mutableStateOf(false) }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showMultiEditDialog = false },
            title = { Text("Edit Byte di 0x%06X".format(safeSelectedOffset)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (fmt in MultiEditFormat.entries) {
                            FilterChip(
                                selected = format == fmt,
                                onClick = {
                                    format = fmt
                                    err = null
                                    if (fmt == MultiEditFormat.HEX && input.isEmpty()) input = defaultHex
                                },
                                label = { Text(fmt.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it; err = null },
                        label = {
                            Text(
                                if (format == MultiEditFormat.HEX) "Byte Hex (mis. DE AD BE EF)"
                                else "Teks (${format.label})"
                            )
                        },
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("hex_multi_edit_input")
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = insertMode, onCheckedChange = { insertMode = it })
                        Text(
                            text = if (isElfSo) "Sisipkan byte (hati-hati merusak offset .so!)" else "Sisipkan byte baru (bukan timpa)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (err != null) Text(err!!, color = cs.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val newBytes = when (format) {
                        MultiEditFormat.HEX -> BinaryIntelEngine.parseHexBytes(input)
                        MultiEditFormat.UTF8 -> input.toByteArray(Charsets.UTF_8)
                        MultiEditFormat.UTF16LE -> input.toByteArray(Charsets.UTF_16LE)
                    }
                    if (newBytes == null || newBytes.isEmpty()) {
                        err = if (format == MultiEditFormat.HEX) "Masukkan pasangan hex valid (00–FF)." else "Input teks tidak boleh kosong."
                    } else {
                        when (val res = BinaryIntelEngine.patchBytes(bytes, safeSelectedOffset, newBytes, insertMode)) {
                            is PatchResult.Success -> {
                                onBytesUpdated(res.updatedBytes, res.note)
                                showMultiEditDialog = false
                            }
                            is PatchResult.Error -> err = res.message
                        }
                    }
                }) { Text("Terapkan") }
            },
            dismissButton = { TextButton(onClick = { showMultiEditDialog = false }) { Text("Batal") } }
        )
    }

    // 3. Batch Replace All Hex Dialog
    if (showReplaceAllDialog) {
        var findHex by remember { mutableStateOf(if (searchMode == HexSearchMode.HEX) searchQuery else "") }
        var replaceHex by remember { mutableStateOf("") }
        var allowResize by remember { mutableStateOf(false) }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showReplaceAllDialog = false },
            title = { Text("Replace All Hex") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = findHex,
                        onValueChange = { findHex = it; err = null },
                        label = { Text("Cari Hex (mis. 01 00 00 00)") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("hex_replace_find_input")
                    )
                    OutlinedTextField(
                        value = replaceHex,
                        onValueChange = { replaceHex = it; err = null },
                        label = { Text("Ganti dengan Hex") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("hex_replace_with_input")
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = allowResize, onCheckedChange = { allowResize = it })
                        Text(
                            text = "Izinkan beda panjang byte (ubah ukuran file)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (err != null) Text(err!!, color = cs.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    when (val res = BinaryIntelEngine.replaceAllHex(bytes, findHex, replaceHex, allowResize)) {
                        is PatchResult.Success -> {
                            onBytesUpdated(res.updatedBytes, res.note)
                            showReplaceAllDialog = false
                        }
                        is PatchResult.Error -> err = res.message
                    }
                }) { Text("Ganti Semua") }
            },
            dismissButton = { TextButton(onClick = { showReplaceAllDialog = false }) { Text("Batal") } }
        )
    }

    // 4. Fill / Insert Range Dialog
    if (showFillInsertDialog) {
        var countText by remember { mutableStateOf("4") }
        var byteHex by remember { mutableStateOf("00") }
        var insertMode by remember { mutableStateOf(bytes.isEmpty()) }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showFillInsertDialog = false },
            title = { Text("Fill / Sisip Byte di 0x%06X".format(safeSelectedOffset)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = countText,
                        onValueChange = { countText = it.filter(Char::isDigit); err = null },
                        label = { Text("Jumlah byte") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = byteHex,
                        onValueChange = { byteHex = it.uppercase().filter { ch -> ch in "0123456789ABCDEF" }.take(2); err = null },
                        label = { Text("Nilai isi Hex (00–FF, mis. 00 / 90)") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = insertMode, onCheckedChange = { insertMode = it })
                        Text("Sisipkan (tambah ukuran file)", style = MaterialTheme.typography.bodySmall)
                    }
                    if (err != null) Text(err!!, color = cs.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val count = countText.toIntOrNull() ?: 0
                    val value = byteHex.toIntOrNull(16)
                    if (value == null || value !in 0..255) {
                        err = "Masukkan nilai hex 00–FF."
                    } else {
                        val targetOff = if (bytes.isEmpty()) 0 else safeSelectedOffset
                        when (val res = BinaryIntelEngine.fillRange(bytes, targetOff, count, value, insertMode)) {
                            is PatchResult.Success -> {
                                onBytesUpdated(res.updatedBytes, res.note)
                                showFillInsertDialog = false
                            }
                            is PatchResult.Error -> err = res.message
                        }
                    }
                }) { Text("Terapkan") }
            },
            dismissButton = { TextButton(onClick = { showFillInsertDialog = false }) { Text("Batal") } }
        )
    }

    // 5. Delete Bytes Dialog
    if (showDeleteDialog && bytes.isNotEmpty()) {
        var countText by remember { mutableStateOf("1") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Hapus Byte di 0x%06X".format(safeSelectedOffset)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isElfSo) {
                        Text(
                            text = "Peringatan: menghapus byte pada .so mengubah seluruh offset dan dapat membuat library crash.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.error
                        )
                    }
                    OutlinedTextField(
                        value = countText,
                        onValueChange = { countText = it.filter(Char::isDigit); err = null },
                        label = { Text("Jumlah byte yang dihapus") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (err != null) Text(err!!, color = cs.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val count = countText.toIntOrNull() ?: 0
                    when (val res = BinaryIntelEngine.deleteBytes(bytes, safeSelectedOffset, count)) {
                        is PatchResult.Success -> {
                            onBytesUpdated(res.updatedBytes, res.note)
                            if (res.updatedBytes.isNotEmpty() && selectedOffset >= res.updatedBytes.size) {
                                jumpToOffset(res.updatedBytes.size - 1)
                            }
                            showDeleteDialog = false
                        }
                        is PatchResult.Error -> err = res.message
                    }
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { showDeleteDialog = false }) { Text("Batal") } }
        )
    }

    // 6. Direct Data Inspector Value Editor
    editingInspectorType?.let { type ->
        val currentText = remember(inspector, type) {
            when (type) {
                InspectorValueType.INT8 -> inspector.int8?.toString()
                InspectorValueType.UINT8 -> inspector.uint8?.toString()
                InspectorValueType.INT16 -> inspector.int16?.toString()
                InspectorValueType.UINT16 -> inspector.uint16?.toString()
                InspectorValueType.INT32 -> inspector.int32?.toString()
                InspectorValueType.UINT32 -> inspector.int32?.let { (it.toLong() and 0xFFFFFFFFL).toString() }
                InspectorValueType.INT64 -> inspector.int64?.toString()
                InspectorValueType.FLOAT32 -> inspector.float32?.toString()
                InspectorValueType.DOUBLE64 -> inspector.double64?.toString()
            } ?: ""
        }
        var valueInput by remember(type, safeSelectedOffset) { mutableStateOf(currentText) }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { editingInspectorType = null },
            title = { Text("Edit ${type.label} (${if (littleEndian) "LE" else "BE"})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Offset 0x%06X • Menimpa ${type.byteWidth} byte • ${type.hint}".format(safeSelectedOffset),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = valueInput,
                        onValueChange = { valueInput = it; err = null },
                        label = { Text("Nilai ${type.label} baru") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("hex_inspector_edit_input")
                    )
                    if (err != null) Text(err!!, color = cs.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val encoded = BinaryIntelEngine.encodeInspectorValue(valueInput, type, littleEndian)
                    if (encoded == null) {
                        err = "Nilai tidak valid untuk tipe ${type.label} (${type.hint})."
                    } else {
                        when (val res = BinaryIntelEngine.patchBytes(bytes, safeSelectedOffset, encoded, insertMode = false)) {
                            is PatchResult.Success -> {
                                onBytesUpdated(
                                    res.updatedBytes,
                                    "${type.label} diubah ke $valueInput di 0x%06X.".format(safeSelectedOffset)
                                )
                                editingInspectorType = null
                            }
                            is PatchResult.Error -> err = res.message
                        }
                    }
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { editingInspectorType = null }) { Text("Batal") } }
        )
    }
}

@Composable
private fun HexToolChip(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    testTag: String
) {
    val cs = MaterialTheme.colorScheme
    val contentColor = if (enabled) cs.onSurface else cs.onSurface.copy(alpha = 0.38f)
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = contentColor, modifier = Modifier.size(16.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = contentColor)
    }
}

@Composable
private fun InspectorChip(
    label: String,
    value: String?,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val enabled = value != null
    Column(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(8.dp))
            .background(cs.surfaceContainer)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            color = cs.primary
        )
        Text(
            text = value ?: "-",
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) cs.onSurface else cs.onSurfaceVariant,
            maxLines = 1
        )
    }
}
