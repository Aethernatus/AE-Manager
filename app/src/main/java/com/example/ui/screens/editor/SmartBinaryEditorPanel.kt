package com.example.ui.screens.editor

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Transform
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.editor.BinaryEditorMode
import com.example.core.editor.BinaryInspectionResult
import com.example.core.editor.BinaryIntelEngine
import com.example.core.editor.CodeTextEngine
import com.example.core.editor.ExtractedStringItem
import com.example.core.editor.PatchResult
import com.example.core.editor.TransformEncoding
import com.example.ui.components.StudioBadge
import com.example.ui.components.StudioCard
import com.example.ui.components.studioTextFieldColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors

private const val HEX_PAGE_SIZE = 512 // bytes per page (64 rows of 8 bytes)

/**
 * Multi-mode Smart Binary, Hex & ELF (.so) studio solving raw "Qwksos..." files.
 * Modes:
 * - Smart Banner (auto magic detection & explanation)
 * - ELF .so Inspector (ABI, 32/64-bit, DT_NEEDED, safe patch notice)
 * - Strings Extractor (safe in-place patching with exact offsets & null-padding)
 * - Hex + ASCII Editor + Live Data Inspector (Int/UInt/Float/Double LE/BE)
 * - Decode / Transform (GZIP, Zlib, Base64 round-trip inside cursor-safe CodeEditorPanel)
 */
@Composable
fun SmartBinaryEditorPanel(
    bytes: ByteArray,
    fileName: String,
    inspection: BinaryInspectionResult,
    onBytesUpdated: (ByteArray, String) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var activeMode by remember(fileName, inspection.format) {
        mutableStateOf(inspection.recommendedMode)
    }
    var selectedOffset by remember { mutableIntStateOf(0) }
    var littleEndian by remember { mutableStateOf(true) }
    var hexPage by remember { mutableIntStateOf(0) }
    var hexSearchQuery by remember { mutableStateOf("") }
    var stringFilter by remember { mutableStateOf("") }

    var editingString by remember { mutableStateOf<ExtractedStringItem?>(null) }
    var editingByteOffset by remember { mutableStateOf<Int?>(null) }
    var decodedBuffer by remember(fileName, inspection.decodedPreviewText) {
        mutableStateOf(inspection.decodedPreviewText ?: "")
    }

    val availableModes = remember(inspection) {
        buildList {
            if (inspection.elfMetadata != null) add(BinaryEditorMode.ELF)
            add(BinaryEditorMode.STRINGS)
            add(BinaryEditorMode.HEX)
            if (inspection.transformEncoding != TransformEncoding.NONE || inspection.decodedPreviewText != null) {
                add(BinaryEditorMode.DECODE)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
    ) {
        // Smart Format Detection Banner
        Surface(
            color = cs.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = inspection.format.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    StudioBadge(
                        label = "${bytes.size} B",
                        containerColor = cs.surfaceContainerHigh,
                        contentColor = cs.onSurfaceVariant
                    )
                }
                Text(
                    text = inspection.explanation,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (mode in availableModes) {
                        FilterChip(
                            selected = activeMode == mode,
                            onClick = { activeMode = mode },
                            label = { Text(mode.label) },
                            leadingIcon = {
                                val icon = when (mode) {
                                    BinaryEditorMode.ELF -> Icons.Outlined.Build
                                    BinaryEditorMode.STRINGS -> Icons.Outlined.TextFields
                                    BinaryEditorMode.HEX -> Icons.Outlined.Memory
                                    BinaryEditorMode.DECODE -> Icons.Outlined.Transform
                                }
                                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("bin_mode_${mode.name.lowercase()}")
                        )
                    }
                }
            }
        }

        // Mode content
        when (activeMode) {
            BinaryEditorMode.ELF -> {
                val elf = inspection.elfMetadata
                if (elf == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Header ELF tidak ditemukan.", color = cs.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item {
                            StudioCard {
                                Text("Metadata Native Library (.so)", style = MaterialTheme.typography.titleMedium)
                                ElfRow("Arsitektur ABI", elf.machineAbi)
                                ElfRow("Tipe ELF", elf.elfType)
                                ElfRow("Bitness / Endian", "${if (elf.is64Bit) "64-bit" else "32-bit"} • ${if (elf.isLittleEndian) "Little Endian" else "Big Endian"}")
                                ElfRow("Entry Point", elf.entryPointHex)
                                ElfRow("Jumlah Section", elf.sectionCount.toString())
                                if (elf.soName != null) ElfRow("Kandidat SONAME", elf.soName)
                            }
                        }
                        item {
                            StudioCard(
                                containerColor = studio.warningContainer.copy(alpha = 0.65f),
                                borderColor = studio.warning.copy(alpha = 0.45f)
                            ) {
                                Text(
                                    text = "Catatan Kompilasi .so",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = studio.warningOnContainer
                                )
                                Text(
                                    text = "File .so adalah kode mesin C/C++ jadi (tidak dapat di-compile ulang dari sumber tanpa NDK/LLVM eksternal). Gunakan tab Strings/Hex untuk patch aman in-place, atau ganti dengan file .so hasil compile baru — KeyForge otomatis menjaga alignment 4KB/16KB saat rebuild APK.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = studio.warningOnContainer
                                )
                            }
                        }
                        item {
                            StudioCard {
                                Text(
                                    text = "Library Terdeteksi (${elf.neededLibraries.size})",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                if (elf.neededLibraries.isEmpty()) {
                                    Text("Tidak ada referensi lib*.so terdeteksi pada 512 KB awal.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                } else {
                                    elf.neededLibraries.forEach { libName ->
                                        Text(
                                            text = "• $libName",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            BinaryEditorMode.STRINGS -> {
                val filteredStrings = remember(inspection.strings, stringFilter) {
                    val q = stringFilter.trim().lowercase()
                    if (q.isEmpty()) inspection.strings
                    else inspection.strings.filter { it.value.lowercase().contains(q) }
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = stringFilter,
                        onValueChange = { stringFilter = it },
                        label = { Text("Cari string terbaca (${filteredStrings.size})") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("bin_strings_search")
                    )
                    if (filteredStrings.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "Tidak ada string terbaca yang cocok.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(filteredStrings, key = { "${it.offset}_${it.encoding}" }) { item ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = cs.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { editingString = item }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                StudioBadge(
                                                    label = "0x%X".format(item.offset),
                                                    containerColor = cs.primaryContainer,
                                                    contentColor = cs.onPrimaryContainer
                                                )
                                                StudioBadge(
                                                    label = "${item.encoding} • ${item.byteLength}B",
                                                    containerColor = cs.surfaceContainerHigh,
                                                    contentColor = cs.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                text = item.value,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = cs.onSurface,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { editingString = item }) {
                                            Icon(
                                                imageVector = Icons.Outlined.Edit,
                                                contentDescription = "Edit string",
                                                tint = cs.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            BinaryEditorMode.HEX -> {
                val totalPages = ((bytes.size + HEX_PAGE_SIZE - 1) / HEX_PAGE_SIZE).coerceAtLeast(1)
                val safePage = hexPage.coerceIn(0, totalPages - 1)
                val pageStart = safePage * HEX_PAGE_SIZE
                val pageEnd = minOf(bytes.size, pageStart + HEX_PAGE_SIZE)
                val rowOffsets = remember(pageStart, pageEnd) {
                    (pageStart until pageEnd step 8).toList()
                }
                val inspector = remember(bytes, selectedOffset, littleEndian) {
                    BinaryIntelEngine.inspectDataAtOffset(bytes, selectedOffset, littleEndian)
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    // Hex search + pagination strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = hexSearchQuery,
                            onValueChange = { hexSearchQuery = it },
                            placeholder = { Text("Cari Hex (mis. 7F 45 4C 46)") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("hex_search_input")
                        )
                        Button(onClick = {
                            val idx = BinaryIntelEngine.findHexPattern(bytes, hexSearchQuery)
                            if (idx >= 0) {
                                selectedOffset = idx
                                hexPage = idx / HEX_PAGE_SIZE
                                onMessage("Ditemukan di offset 0x%X".format(idx))
                            } else {
                                onMessage("Pola hex tidak ditemukan.")
                            }
                        }) {
                            Text("Cari")
                        }
                    }

                    // Hex table header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(cs.surface)
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("OFFSET", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = cs.primary, modifier = Modifier.width(62.dp))
                        Text("HEX (8 BYTE)", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = cs.primary, modifier = Modifier.weight(1f))
                        Text("ASCII", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = cs.primary, modifier = Modifier.width(72.dp))
                    }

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
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    for (c in 0 until 8) {
                                        val off = rowOff + c
                                        if (off < bytes.size) {
                                            val isSelected = off == selectedOffset
                                            val b = bytes[off].toInt() and 0xFF
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(if (isSelected) cs.primary else androidx.compose.ui.graphics.Color.Transparent)
                                                    .clickable {
                                                        if (selectedOffset == off) editingByteOffset = off
                                                        else selectedOffset = off
                                                    }
                                                    .padding(horizontal = 3.dp, vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = "%02X".format(b),
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontSize = 11.sp,
                                                    color = if (isSelected) cs.onPrimary else cs.onSurface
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

                    // Page navigation + Edit Byte button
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
                        Text(
                            text = "Hal ${safePage + 1}/$totalPages",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                        TextButton(onClick = { if (safePage < totalPages - 1) hexPage = safePage + 1 }, enabled = safePage < totalPages - 1) {
                            Text("Next")
                        }
                        OutlinedButton(
                            onClick = { editingByteOffset = selectedOffset },
                            enabled = bytes.isNotEmpty()
                        ) {
                            Text("Edit Byte")
                        }
                    }

                    // Live Data Inspector Strip
                    Surface(
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Data Inspector • 0x%06X".format(inspector.offset),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.primary
                                )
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
                            Text(
                                text = "Int8: ${inspector.int8 ?: "-"}  UInt8: ${inspector.uint8 ?: "-"}  Int16: ${inspector.int16 ?: "-"}  Int32: ${inspector.int32 ?: "-"}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = cs.onSurface
                            )
                            Text(
                                text = "Float: ${inspector.float32?.let { "%.4f".format(it) } ?: "-"}  Text: \"${inspector.utf8Preview}\"",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            BinaryEditorMode.DECODE -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(cs.surface)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StudioBadge(
                            label = "Encoding: ${inspection.transformEncoding.label}",
                            containerColor = studio.verifiedContainer,
                            contentColor = studio.verifiedOnContainer
                        )
                        Button(onClick = {
                            runCatching {
                                BinaryIntelEngine.reencodeTransform(decodedBuffer, inspection.transformEncoding)
                            }.onSuccess { reencoded ->
                                onBytesUpdated(
                                    reencoded,
                                    "Berhasil mengodekan ulang (${inspection.transformEncoding.label}, ${reencoded.size} B)."
                                )
                            }.onFailure { err ->
                                onMessage("Gagal mengodekan ulang: ${err.message}")
                            }
                        }) {
                            Text("Terapkan & Encode")
                        }
                    }
                    CodeEditorPanel(
                        initialText = decodedBuffer,
                        language = CodeTextEngine.detectLanguage(fileName, decodedBuffer),
                        onTextChanged = { decodedBuffer = it },
                        resetKey = "${fileName}_${inspection.transformEncoding.name}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    // Safe in-place string patch dialog
    editingString?.let { item ->
        var replacement by remember(item) { mutableStateOf(item.value) }
        var allowResize by remember(item) { mutableStateOf(false) }
        var dialogError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { editingString = null },
            title = { Text("Edit String (0x%X)".format(item.offset)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Slot asli: ${item.byteLength} byte (${item.encoding}). Teks lebih pendek akan diisi null-byte otomatis agar struktur tetap aman.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = replacement,
                        onValueChange = {
                            replacement = it
                            dialogError = null
                        },
                        label = { Text("Nilai baru") },
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = allowResize, onCheckedChange = { allowResize = it })
                        Text(
                            text = "Izinkan ubah ukuran (hati-hati untuk .so!)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (dialogError != null) {
                        Text(dialogError ?: "", style = MaterialTheme.typography.bodySmall, color = cs.error)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    when (val res = BinaryIntelEngine.patchString(bytes, item, replacement, allowResize)) {
                        is PatchResult.Success -> {
                            onBytesUpdated(res.updatedBytes, res.note)
                            editingString = null
                        }
                        is PatchResult.Error -> dialogError = res.message
                    }
                }) {
                    Text("Terapkan")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingString = null }) { Text("Batal") }
            }
        )
    }

    // Single-byte Hex edit dialog
    editingByteOffset?.let { off ->
        var hexInput by remember(off) { mutableStateOf("%02X".format(bytes[off].toInt() and 0xFF)) }
        var hexErr by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { editingByteOffset = null },
            title = { Text("Edit Byte di 0x%06X".format(off)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = {
                            hexInput = it.uppercase().filter { ch -> ch in "0123456789ABCDEF" }.take(2)
                            hexErr = null
                        },
                        label = { Text("Nilai Hex (00–FF)") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (hexErr != null) {
                        Text(hexErr ?: "", color = cs.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsed = hexInput.toIntOrNull(16)
                    if (parsed == null || parsed !in 0..255) {
                        hexErr = "Masukkan nilai hex 2 digit (00 sampai FF)."
                    } else {
                        val updated = BinaryIntelEngine.editByte(bytes, off, parsed)
                        onBytesUpdated(updated, "Byte 0x%06X diubah ke 0x%02X.".format(off, parsed))
                        editingByteOffset = null
                    }
                }) {
                    Text("Simpan Byte")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingByteOffset = null }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun ElfRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
