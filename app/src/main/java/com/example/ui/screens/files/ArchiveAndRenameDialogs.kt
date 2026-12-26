package com.example.ui.screens.files

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.tools.ArchiveCreateOptions
import com.example.core.tools.ArchiveFormat
import com.example.core.tools.BatchRenameEngine
import com.example.core.tools.RenameCaseMode
import com.example.core.tools.RenameItemStatus
import com.example.core.tools.RenamePreviewItem
import com.example.core.tools.RenameRule
import com.example.core.tools.ZipCryptoMode
import com.example.ui.components.StudioBadge
import com.example.ui.components.StudioPasswordField
import com.example.ui.components.studioTextFieldColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors
import java.io.File

/**
 * Total Commander–style Multi-Rename dialog with live collision-checked preview.
 */
@Composable
fun BatchRenameDialog(
    files: List<File>,
    onApply: (List<RenamePreviewItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var nameTemplate by remember { mutableStateOf("[N]") }
    var extTemplate by remember { mutableStateOf("[E]") }
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var useRegex by remember { mutableStateOf(false) }
    var caseSensitive by remember { mutableStateOf(false) }
    var counterStartText by remember { mutableStateOf("1") }
    var counterStepText by remember { mutableStateOf("1") }
    var counterDigitsText by remember { mutableStateOf("2") }
    var caseMode by remember { mutableStateOf(RenameCaseMode.UNCHANGED) }

    val rule = RenameRule(
        nameTemplate = nameTemplate,
        extTemplate = extTemplate,
        findText = findText,
        replaceText = replaceText,
        useRegex = useRegex,
        caseSensitive = caseSensitive,
        counterStart = counterStartText.toIntOrNull() ?: 1,
        counterStep = counterStepText.toIntOrNull()?.coerceAtLeast(1) ?: 1,
        counterDigits = counterDigitsText.toIntOrNull()?.coerceIn(1, 8) ?: 2,
        caseMode = caseMode
    )

    val previews = remember(files, rule) {
        BatchRenameEngine.preview(files, rule)
    }
    val blockedCount = previews.count { it.status == RenameItemStatus.CONFLICT || it.status == RenameItemStatus.INVALID }
    val changedCount = previews.count { it.status == RenameItemStatus.OK }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(color = cs.background, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Multi-Rename Massal", style = MaterialTheme.typography.titleSmall)
                            Text("${files.size} item • $changedCount berubah • $blockedCount bentrok", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
                HorizontalDivider(color = studio.border)

                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = nameTemplate,
                            onValueChange = { nameTemplate = it },
                            label = { Text("Mask Nama") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier.weight(2f).testTag("rename_name_mask")
                        )
                        OutlinedTextField(
                            value = extTemplate,
                            onValueChange = { extTemplate = it },
                            label = { Text("Ekstensi") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("[N]" to "Nama", "[C]" to "Urut", "[E]" to "Eks").forEach { (token, desc) ->
                            FilterChip(
                                selected = false,
                                onClick = { nameTemplate += token },
                                label = { Text("$token $desc") }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = findText,
                            onValueChange = { findText = it },
                            label = { Text("Cari") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = replaceText,
                            onValueChange = { replaceText = it },
                            label = { Text("Ganti") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = useRegex, onClick = { useRegex = !useRegex }, label = { Text("Regex") })
                        FilterChip(selected = caseSensitive, onClick = { caseSensitive = !caseSensitive }, label = { Text("PeKa Huruf") })
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = counterStartText,
                            onValueChange = { counterStartText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Mulai [C]") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = studioTextFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = counterStepText,
                            onValueChange = { counterStepText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Langkah") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = studioTextFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = counterDigitsText,
                            onValueChange = { counterDigitsText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Digit") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = studioTextFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(RenameCaseMode.entries) { mode ->
                            FilterChip(
                                selected = caseMode == mode,
                                onClick = { caseMode = mode },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }

                HorizontalDivider(color = studio.border)
                Text(
                    text = "Pratinjau Langsung",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(previews, key = { it.source.absolutePath }) { item ->
                        val (badgeLabel, badgeBg, badgeFg) = when (item.status) {
                            RenameItemStatus.OK -> Triple("OK", studio.verifiedContainer, studio.verifiedOnContainer)
                            RenameItemStatus.UNCHANGED -> Triple("Sama", cs.surfaceContainerHigh, cs.onSurfaceVariant)
                            RenameItemStatus.CONFLICT -> Triple("Bentrok", cs.errorContainer, cs.onErrorContainer)
                            RenameItemStatus.INVALID -> Triple("Invalid", cs.errorContainer, cs.onErrorContainer)
                        }
                        Surface(
                            color = cs.surfaceContainerLow,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, studio.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.oldName,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "→ ${item.newName}",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (item.status == RenameItemStatus.CONFLICT || item.status == RenameItemStatus.INVALID) cs.error else cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.note.isNotEmpty()) {
                                        Text(item.note, style = MaterialTheme.typography.labelSmall, color = cs.error)
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                StudioBadge(badgeLabel, badgeBg, badgeFg)
                            }
                        }
                    }
                }

                HorizontalDivider(color = studio.border)
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Button(
                        enabled = blockedCount == 0 && changedCount > 0,
                        onClick = { onDismiss(); onApply(previews) },
                        modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("rename_apply_button")
                    ) {
                        Text(if (blockedCount > 0) "Perbaiki $blockedCount Nama Bentrok" else "Terapkan $changedCount Perubahan")
                    }
                }
            }
        }
    }
}

/**
 * Advanced Archive Compression dialog supporting ZIP (AES-256/ZipCrypto + password + split MB),
 * TAR, TAR.GZ, TAR.BZ2, and TAR.XZ.
 */
@Composable
fun ArchiveCreateDialog(
    defaultBaseName: String,
    sourceCount: Int,
    onConfirm: (fileName: String, options: ArchiveCreateOptions) -> Unit,
    onDismiss: () -> Unit
) {
    var baseName by remember { mutableStateOf(defaultBaseName) }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var level by remember { mutableIntStateOf(6) }
    var password by remember { mutableStateOf("") }
    var cryptoMode by remember { mutableStateOf(ZipCryptoMode.AES_256) }
    var splitMbText by remember { mutableStateOf("0") }

    val fullName = "${baseName.trim()}.${format.extension}"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalStudioColors.current.dialogSurface,
        title = { Text("Kompres $sourceCount Item", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = baseName,
                    onValueChange = { baseName = it },
                    label = { Text("Nama arsip") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    supportingText = { Text("Output: $fullName") },
                    modifier = Modifier.fillMaxWidth().testTag("archive_name_input")
                )

                Text("Format", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ArchiveFormat.entries) { fmt ->
                        FilterChip(
                            selected = format == fmt,
                            onClick = { format = fmt },
                            label = { Text(fmt.label) }
                        )
                    }
                }

                if (format == ArchiveFormat.ZIP) {
                    Text("Tingkat Kompresi", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(0 to "Store", 3 to "Cepat", 6 to "Normal", 9 to "Maks")) { (lv, lbl) ->
                            FilterChip(
                                selected = level == lv,
                                onClick = { level = lv },
                                label = { Text(lbl) }
                            )
                        }
                    }

                    StudioPasswordField(
                        value = password,
                        onValueChange = { password = it },
                        label = "Password ZIP (opsional)",
                        testTag = "archive_password_input"
                    )

                    if (password.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ZipCryptoMode.entries.forEach { m ->
                                FilterChip(
                                    selected = cryptoMode == m,
                                    onClick = { cryptoMode = m },
                                    label = { Text(m.label) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = splitMbText,
                        onValueChange = { splitMbText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Split per volume (MB, 0 = tanpa split)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
        confirmButton = {
            Button(
                enabled = baseName.isNotBlank(),
                onClick = {
                    val splitMb = if (format == ArchiveFormat.ZIP) (splitMbText.toIntOrNull() ?: 0) else 0
                    val pwdChars = if (format == ArchiveFormat.ZIP && password.isNotEmpty()) password.toCharArray() else null
                    val opts = ArchiveCreateOptions(
                        format = format,
                        compressionLevel = level,
                        password = pwdChars,
                        zipCryptoMode = cryptoMode,
                        splitVolumeMb = splitMb
                    )
                    onDismiss()
                    onConfirm(fullName, opts)
                },
                modifier = Modifier.testTag("archive_create_confirm")
            ) {
                Text("Kompres")
            }
        }
    )
}

@Composable
fun ArchivePasswordDialog(
    archiveName: String,
    purposeLabel: String = "Ekstrak",
    onConfirm: (CharArray) -> Unit,
    onDismiss: () -> Unit
) {
    var pwd by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalStudioColors.current.dialogSurface,
        title = { Text("Arsip Berpassword", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Masukkan kata sandi untuk membuka \"$archiveName\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                StudioPasswordField(
                    value = pwd,
                    onValueChange = { pwd = it },
                    label = "Password arsip",
                    testTag = "archive_unlock_password"
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
        confirmButton = {
            Button(
                enabled = pwd.isNotEmpty(),
                onClick = {
                    val chars = pwd.toCharArray()
                    onDismiss()
                    onConfirm(chars)
                }
            ) { Text(purposeLabel) }
        }
    )
}
