package com.example.ui.screens.files

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.core.editor.DexPropertyInfo
import com.example.core.tools.ArchiveProEngine
import com.example.core.tools.FileManagerEngine
import com.example.core.tools.ManagedFileEntry
import com.example.core.tools.ManagedFileKind
import com.example.core.tools.formatCompactBytes
import com.example.core.tools.formatCompactDate
import com.example.ui.components.StudioPasswordField
import com.example.ui.components.studioTextFieldColors
import com.example.ui.state.FilePropertiesInfo
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors

/**
 * MT Manager–inspired flat 2-column context menu dialog (long-press).
 */
@Composable
fun MtTwoColumnMenuDialog(
    title: String,
    selectionCount: Int,
    entry: ManagedFileEntry,
    onDismiss: () -> Unit,
    onCopyOpposite: () -> Unit,
    onMoveOpposite: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onTools: () -> Unit,
    onCompress: () -> Unit,
    onProperties: () -> Unit,
    onShare: () -> Unit,
    onExtract: () -> Unit,
    onSign: () -> Unit,
    onOpenWith: () -> Unit,
    onAddBookmark: () -> Unit
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    val isArchive = (FileManagerEngine.isArchiveFile(entry.name) || ArchiveProEngine.isExtendedArchive(entry.name)) && !entry.isDirectory
    val isApkOrSplit = entry.kind == ManagedFileKind.APK || entry.kind == ManagedFileKind.SPLIT_BUNDLE
    val canDeleteInPlaceZip = entry.isInsideArchive && entry.archiveFilePath != null &&
        ArchiveProEngine.isZipArchive(entry.archiveFilePath)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = studio.dialogSurface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, studio.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (selectionCount > 1) "$selectionCount item dipilih" else title,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
                HorizontalDivider(color = studio.border)
                MenuPairRow(
                    leftIcon = Icons.Outlined.ContentCopy,
                    leftLabel = "Copy →",
                    leftEnabled = true,
                    onLeft = { onDismiss(); onCopyOpposite() },
                    rightIcon = Icons.Outlined.ContentCut,
                    rightLabel = "Move →",
                    rightEnabled = !entry.isInsideArchive && entry.safDocumentUri == null,
                    onRight = { onDismiss(); onMoveOpposite() }
                )
                MenuPairRow(
                    leftIcon = Icons.Outlined.Delete,
                    leftLabel = "Delete",
                    leftEnabled = (!entry.isInsideArchive || canDeleteInPlaceZip) && entry.safDocumentUri == null,
                    onLeft = { onDismiss(); onDelete() },
                    rightIcon = Icons.Outlined.DriveFileRenameOutline,
                    rightLabel = "Rename",
                    rightEnabled = selectionCount <= 1 && !entry.isInsideArchive && entry.safDocumentUri == null,
                    onRight = { onDismiss(); onRename() }
                )
                MenuPairRow(
                    leftIcon = Icons.Outlined.Build,
                    leftLabel = "Tools",
                    leftEnabled = !entry.isInsideArchive && entry.safDocumentUri == null,
                    onLeft = { onDismiss(); onTools() },
                    rightIcon = Icons.Outlined.Archive,
                    rightLabel = "Compress",
                    rightEnabled = !entry.isInsideArchive && entry.safDocumentUri == null,
                    onRight = { onDismiss(); onCompress() }
                )
                MenuPairRow(
                    leftIcon = Icons.Outlined.Info,
                    leftLabel = "Properties",
                    leftEnabled = true,
                    onLeft = { onDismiss(); onProperties() },
                    rightIcon = Icons.Outlined.Share,
                    rightLabel = "Share",
                    rightEnabled = !entry.isDirectory,
                    onRight = { onDismiss(); onShare() }
                )
                MenuPairRow(
                    leftIcon = Icons.Outlined.Unarchive,
                    leftLabel = "Extract to…",
                    leftEnabled = isArchive && !entry.isInsideArchive,
                    onLeft = { onDismiss(); onExtract() },
                    rightIcon = Icons.Outlined.Draw,
                    rightLabel = "Sign file",
                    rightEnabled = isApkOrSplit || entry.kind == ManagedFileKind.ARCHIVE,
                    onRight = { onDismiss(); onSign() }
                )
                MenuPairRow(
                    leftIcon = Icons.AutoMirrored.Outlined.OpenInNew,
                    leftLabel = "Open with…",
                    leftEnabled = !entry.isDirectory,
                    onLeft = { onDismiss(); onOpenWith() },
                    rightIcon = Icons.Outlined.BookmarkAdd,
                    rightLabel = "Add bookmark",
                    rightEnabled = !entry.isInsideArchive && entry.safDocumentUri == null,
                    onRight = { onDismiss(); onAddBookmark() }
                )
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun MenuPairRow(
    leftIcon: ImageVector,
    leftLabel: String,
    leftEnabled: Boolean,
    onLeft: () -> Unit,
    rightIcon: ImageVector,
    rightLabel: String,
    rightEnabled: Boolean,
    onRight: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        MenuGridCell(leftIcon, leftLabel, leftEnabled, onLeft, Modifier.weight(1f))
        MenuGridCell(rightIcon, rightLabel, rightEnabled, onRight, Modifier.weight(1f))
    }
}

@Composable
private fun MenuGridCell(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val tint = if (enabled) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.42f)
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Flat vertical radio-style list dialog matching MT Manager's "Tools" and "Open with..." DEX popups.
 */
@Composable
fun MtOptionListDialog(
    title: String,
    options: List<Triple<String, Boolean, () -> Unit>>,
    onDismiss: () -> Unit
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = studio.dialogSurface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, studio.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 12.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onSurface,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                options.forEach { (label, enabled, action) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(enabled = enabled) {
                                onDismiss()
                                action()
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        val tint = if (enabled) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.42f)
                        Icon(
                            imageVector = Icons.Outlined.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (enabled) cs.onSurfaceVariant else cs.onSurfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = tint
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FilePropertiesDialog(
    info: FilePropertiesInfo,
    onCopyText: (String) -> Unit,
    onSendToDiff: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val e = info.entry
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalStudioColors.current.dialogSurface,
        title = { Text("Properties", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PropLine("Nama", e.name)
                PropLine("Jalur", e.absolutePath)
                PropLine("Ukuran", if (e.isDirectory) "Folder" else "${formatCompactBytes(e.sizeBytes)} (${e.sizeBytes} B)")
                PropLine("Diubah", formatCompactDate(e.lastModifiedMillis))
                if (!e.isDirectory) {
                    HorizontalDivider(color = LocalStudioColors.current.border, modifier = Modifier.padding(vertical = 4.dp))
                    if (info.isComputingHash) {
                        Text("Menghitung MD5 / SHA-1 / SHA-256 / CRC32…", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    } else if (info.hashes != null) {
                        PropHash("CRC32", info.hashes.crc32, onCopyText)
                        PropHash("MD5", info.hashes.md5, onCopyText)
                        PropHash("SHA-1", info.hashes.sha1, onCopyText)
                        PropHash("SHA-256", info.hashes.sha256, onCopyText)
                    }
                }
            }
        },
        confirmButton = {
            if (!e.isDirectory) {
                TextButton(onClick = { onDismiss(); onSendToDiff() }) { Text("Buka di Diff/Hash") }
            }
            TextButton(onClick = onDismiss) { Text("Tutup") }
        }
    )
}

@Composable
fun DexPropertyDialog(
    fileName: String,
    prop: DexPropertyInfo,
    onRepair: () -> Unit,
    onDismiss: () -> Unit
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = studio.dialogSurface,
        title = { Text("Dex property", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PropLine("File", fileName)
                PropLine("Magic / Versi", "${prop.magic} (v${prop.version})")
                PropLine("Status Header", if (prop.isHeaderValid) "Valid (Checksum & SHA-1 cocok)" else "Tidak sinkron — perlu Repair!")
                PropLine("File Size", "${prop.actualSizeBytes} B (header: ${prop.headerFileSize} B)")
                PropLine("Adler32", "${prop.storedChecksumHex} (hitung: ${prop.computedChecksumHex})")
                PropLine("SHA-1", prop.storedSignatureHex.take(24) + "…")
                HorizontalDivider(color = studio.border, modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = "Struktur: ${prop.classCount} class • ${prop.methodCount} method • ${prop.fieldCount} field • ${prop.stringCount} string • ${prop.typeCount} type",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        },
        dismissButton = {
            TextButton(onClick = { onDismiss(); onRepair() }) { Text("Repair DEX") }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup") }
        }
    )
}

@Composable
fun SimpleInputDialog(
    title: String,
    label: String,
    initialValue: String = "",
    confirmLabel: String = "OK",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalStudioColors.current.dialogSurface,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                colors = studioTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("fm_input_dialog_field")
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
        confirmButton = {
            Button(
                enabled = text.isNotBlank(),
                onClick = { onDismiss(); onConfirm(text.trim()) },
                modifier = Modifier.testTag("fm_input_dialog_confirm")
            ) { Text(confirmLabel) }
        }
    )
}

@Composable
fun PasswordToolDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalStudioColors.current.dialogSurface,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                StudioPasswordField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Kata sandi",
                    testTag = "fm_crypto_password"
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
        confirmButton = {
            Button(
                enabled = password.isNotEmpty(),
                onClick = { onDismiss(); onConfirm(password) }
            ) { Text(confirmLabel) }
        }
    )
}

@Composable
private fun PropLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "$label: ",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(88.dp)
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PropHash(label: String, value: String, onCopy: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCopy(value) }
            .padding(vertical = 2.dp)
    ) {
        Text(
            text = "$label (ketuk untuk salin)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
