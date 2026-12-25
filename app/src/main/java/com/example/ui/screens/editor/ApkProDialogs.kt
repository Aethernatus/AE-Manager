package com.example.ui.screens.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.editor.AbiStats
import com.example.core.editor.ApkDiffReport
import com.example.core.editor.ApkGlobalSearchHit
import com.example.core.editor.ApkManifestSummary
import com.example.core.editor.DiffStatus
import com.example.ui.components.FormatHelper
import com.example.ui.components.StudioBadge
import com.example.ui.components.studioTextFieldColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors

@Composable
fun GlobalApkSearchDialog(
    isSearching: Boolean,
    hits: List<ApkGlobalSearchHit>,
    onSearch: (String) -> Unit,
    onOpenHit: (ApkGlobalSearchHit) -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cari Global di Isi APK") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Pindai AXML, resources.arsc, string DEX, dan file kode sekaligus.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Kata kunci") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.weight(1f).testTag("global_search_input")
                    )
                    Button(
                        onClick = { onSearch(query) },
                        enabled = !isSearching && query.isNotBlank(),
                        modifier = Modifier.testTag("global_search_go")
                    ) { Text("Cari") }
                }
                if (isSearching) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        Text("Memindai isi APK…", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (hits.isNotEmpty()) {
                    Text(
                        text = "${hits.size} kecocokan ditemukan (ketuk untuk membuka):",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(hits) { hit ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = cs.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenHit(hit) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        StudioBadge(hit.kind.label, cs.primaryContainer, cs.onPrimaryContainer)
                                        Text(
                                            text = hit.location,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = hit.entryPath,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = hit.snippet,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}

@Composable
fun ApkCloneDialog(
    summary: ApkManifestSummary,
    onApplyClone: (newPkg: String, newAppName: String?, newVerName: String?, newVerCode: Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var pkg by remember(summary) {
        mutableStateOf(
            if (summary.packageName.isNotBlank()) "${summary.packageName}.clone" else ""
        )
    }
    var appName by remember(summary) {
        mutableStateOf(summary.appName?.let { "$it Clone" }.orEmpty())
    }
    var verName by remember(summary) { mutableStateOf(summary.versionName) }
    var verCode by remember(summary) { mutableStateOf(summary.versionCode?.toString().orEmpty()) }
    var err by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clone / Ubah Identitas APK") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Ubah nama paket, label aplikasi, dan versi untuk instalasi berdampingan (coexistence) tanpa edit XML manual.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pkg,
                    onValueChange = { pkg = it; err = null },
                    label = { Text("Nama Paket Baru") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("clone_package_input")
                )
                OutlinedTextField(
                    value = appName,
                    onValueChange = { appName = it },
                    label = { Text("Nama Aplikasi (app_name, opsional)") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("clone_appname_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = verName,
                        onValueChange = { verName = it },
                        label = { Text("versionName") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = verCode,
                        onValueChange = { verCode = it.filter(Char::isDigit) },
                        label = { Text("versionCode") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (err != null) Text(err!!, color = cs.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleaned = pkg.trim()
                    if (!Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$""").matches(cleaned)) {
                        err = "Format nama paket tidak valid (mis. com.contoh.app.clone)."
                    } else {
                        onApplyClone(
                            cleaned,
                            appName.takeIf { it.isNotBlank() },
                            verName.takeIf { it.isNotBlank() },
                            verCode.toIntOrNull()
                        )
                    }
                },
                modifier = Modifier.testTag("clone_apply_button")
            ) { Text("Terapkan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}

@Composable
fun AbiOptimizerDialog(
    abis: List<AbiStats>,
    onApplyCleanup: (abisToRemove: Set<String>, stripOldMetaInf: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val keepMap = remember(abis) {
        mutableStateMapOf<String, Boolean>().apply {
            abis.forEach { put(it.abiName, true) }
        }
    }
    var stripMetaInf by remember { mutableStateOf(true) }
    val estimatedSaved = abis.filter { keepMap[it.abiName] == false }.sumOf { it.totalBytes }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Optimasi & Pembersih ABI") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Pilih arsitektur native (.so) yang ingin dipertahankan agar ukuran APK lebih ramping.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                if (abis.isEmpty()) {
                    Text(
                        text = "APK ini tidak memiliki library native (lib/*.so).",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                } else {
                    abis.forEach { abi ->
                        val checked = keepMap[abi.abiName] ?: true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { keepMap[abi.abiName] = !checked }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { keepMap[abi.abiName] = it }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(abi.abiName, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${abi.fileCount} file • ${FormatHelper.formatBytes(abi.totalBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { stripMetaInf = !stripMetaInf },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = stripMetaInf, onCheckedChange = { stripMetaInf = it })
                    Text("Bersihkan sisa signature lama (META-INF)", style = MaterialTheme.typography.bodySmall)
                }
                if (estimatedSaved > 0L) {
                    Text(
                        text = "Perkiraan penghematan: ${FormatHelper.formatBytes(estimatedSaved)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.primary
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val removeSet = keepMap.filterValues { !it }.keys
                onApplyCleanup(removeSet, stripMetaInf)
            }) { Text("Terapkan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}

@Composable
fun ApkDiffDialog(
    report: ApkDiffReport,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Perbandingan APK") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${report.baseName} → ${report.targetName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioBadge("+${report.addedCount}", studio.verifiedContainer, studio.verifiedOnContainer)
                    StudioBadge("~${report.changedCount}", studio.warningContainer, studio.warningOnContainer)
                    StudioBadge("-${report.removedCount}", cs.errorContainer, cs.onErrorContainer)
                }
                val sign = if (report.totalSizeDeltaBytes >= 0) "+" else ""
                Text(
                    text = "Selisih ukuran: $sign${FormatHelper.formatBytes(report.totalSizeDeltaBytes)} • Sama: ${report.unchangedCount} file",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                if (report.entries.isEmpty()) {
                    Text("Tidak ada perbedaan isi antara kedua APK.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(report.entries, key = { "${it.status}_${it.path}" }) { item ->
                            val (bg, fg) = when (item.status) {
                                DiffStatus.ADDED -> studio.verifiedContainer to studio.verifiedOnContainer
                                DiffStatus.CHANGED -> studio.warningContainer to studio.warningOnContainer
                                DiffStatus.REMOVED -> cs.errorContainer to cs.onErrorContainer
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(cs.surfaceContainerHigh, MaterialTheme.shapes.small)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StudioBadge(item.status.label, bg, fg)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = item.path,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}
