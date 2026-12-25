package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.core.crypto.VerificationStatus
import com.example.ui.components.FingerprintCopyRow
import com.example.ui.components.FormatHelper
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioBadge
import com.example.ui.components.StudioCard
import com.example.ui.state.HistoryViewModel
import com.example.ui.state.VerifyViewModel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors

@Composable
fun VerifyScreen(
    viewModel: VerifyViewModel,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current

    val pickApkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.pickAndVerifyApk(context, uri)
    }
    val pickIdSigLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.pickOptionalIdSig(context, uri)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(cs.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Verifikasi Signature APK",
                subtitle = "Periksa keaslian skema V1, V2, V3, V4 (.idsig) dan detail sertifikat dengan apksig."
            )
        }

        item {
            StudioCard {
                Button(
                    onClick = { pickApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")) },
                    modifier = Modifier.fillMaxWidth().testTag("verify_pick_apk_button")
                ) {
                    Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(state.selectedApkName?.let { "Periksa Ulang: $it" } ?: "Pilih APK untuk Diverifikasi")
                }
                OutlinedButton(
                    onClick = { pickIdSigLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth().testTag("verify_pick_idsig_button")
                ) {
                    Text(state.selectedIdSigName?.let { "File V4: $it" } ?: "Opsional: Lampirkan File V4 (.idsig)")
                }
            }
        }

        if (state.isVerifying) {
            item {
                StudioCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        Text("Memverifikasi tanda tangan dengan apksig…")
                    }
                }
            }
        }

        state.errorMessage?.let { err ->
            item {
                StudioCard(containerColor = cs.errorContainer, borderColor = cs.error) {
                    Text(err, color = cs.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        state.report?.let { report ->
            val (statusLabel, statusBg, statusFg, icon) = when (report.status) {
                VerificationStatus.VERIFIED -> Quad("TERVERIFIKASI", studio.verifiedContainer, studio.verifiedOnContainer, Icons.Outlined.VerifiedUser)
                VerificationStatus.UNSIGNED -> Quad("TIDAK BERTANDA TANGAN", studio.warningContainer, studio.warningOnContainer, Icons.Outlined.WarningAmber)
                VerificationStatus.INVALID -> Quad("GAGAL / RUSAK", cs.errorContainer, cs.onErrorContainer, Icons.Outlined.ErrorOutline)
            }
            item {
                StudioCard(containerColor = statusBg.copy(alpha = 0.65f), borderColor = statusFg.copy(alpha = 0.6f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(icon, contentDescription = null, tint = statusFg, modifier = Modifier.size(28.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(statusLabel, style = MaterialTheme.typography.titleMedium, color = statusFg)
                            Text(report.fileName, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall, color = cs.onSurface)
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SchemeStatusChip("V1", report.v1Verified)
                        SchemeStatusChip("V2", report.v2Verified)
                        SchemeStatusChip("V3", report.v3Verified)
                        SchemeStatusChip("V3.1", report.v31Verified)
                        SchemeStatusChip("V4", report.v4Verified)
                    }
                    if (report.apkSha256.isNotEmpty()) {
                        FingerprintCopyRow(
                            label = "SHA-256 FILE APK",
                            value = report.apkSha256,
                            onCopy = {
                                clipboard.setText(AnnotatedString(report.apkSha256))
                                onShowMessage("SHA-256 APK disalin.")
                            }
                        )
                    }
                }
            }

            items(report.signers) { cert ->
                StudioCard {
                    Text("Sertifikat Penandatangan", style = MaterialTheme.typography.titleSmall, color = cs.primary)
                    Text(cert.subjectDn, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = "${cert.algorithm} • Serial: ${cert.serialHex}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                    Text(
                        text = "Berlaku: ${FormatHelper.formatDate(cert.validFromMillis)} — ${FormatHelper.formatDate(cert.validUntilMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    FingerprintCopyRow("MD5", cert.md5Fingerprint, {
                        clipboard.setText(AnnotatedString(cert.md5Fingerprint))
                        onShowMessage("MD5 disalin.")
                    })
                    FingerprintCopyRow("SHA-1", cert.sha1Fingerprint, {
                        clipboard.setText(AnnotatedString(cert.sha1Fingerprint))
                        onShowMessage("SHA-1 disalin.")
                    })
                    FingerprintCopyRow("SHA-256", cert.sha256Fingerprint, {
                        clipboard.setText(AnnotatedString(cert.sha256Fingerprint))
                        onShowMessage("SHA-256 disalin.")
                    })
                }
            }

            if (report.errors.isNotEmpty()) {
                item {
                    StudioCard(containerColor = cs.errorContainer.copy(alpha = 0.45f), borderColor = cs.error.copy(alpha = 0.5f)) {
                        Text("Kesalahan (${report.errors.size})", style = MaterialTheme.typography.titleSmall, color = cs.error)
                        report.errors.forEach { msg ->
                            Text("• $msg", style = MaterialTheme.typography.bodySmall, color = cs.onErrorContainer)
                        }
                    }
                }
            }

            if (report.warnings.isNotEmpty()) {
                item {
                    StudioCard(containerColor = studio.warningContainer.copy(alpha = 0.45f), borderColor = studio.warning.copy(alpha = 0.5f)) {
                        Text("Peringatan (${report.warnings.size})", style = MaterialTheme.typography.titleSmall, color = studio.warning)
                        report.warnings.forEach { msg ->
                            Text("• $msg", style = MaterialTheme.typography.bodySmall, color = studio.warningOnContainer)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SchemeStatusChip(label: String, verified: Boolean) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    StudioBadge(
        label = if (verified) "$label ✓" else "$label –",
        containerColor = if (verified) studio.verifiedContainer else cs.surfaceContainerHigh,
        contentColor = if (verified) studio.verifiedOnContainer else cs.onSurfaceVariant,
        icon = if (verified) Icons.Outlined.CheckCircle else null
    )
}

@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel
) {
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current

    val filtered = remember(logs, filter) {
        when (filter) {
            "SIGN" -> logs.filter { it.type == "SIGN" }
            "VERIFY" -> logs.filter { it.type == "VERIFY" }
            "EDIT" -> logs.filter { it.type == "EDIT_REBUILD" || it.type == "STANDALONE_EDIT" }
            "FAILED" -> logs.filter { it.status == "FAILED" }
            else -> logs
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(cs.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Riwayat & Info Build",
                subtitle = "Audit aktivitas penandatanganan, verifikasi, edit & cadangan.",
                trailing = if (logs.isNotEmpty()) {
                    {
                        TextButton(onClick = viewModel::clearAll) {
                            Text("Bersihkan", color = cs.error)
                        }
                    }
                } else null
            )
        }

        // Auto-increment build info card
        item {
            StudioCard(containerColor = cs.primaryContainer.copy(alpha = 0.25f), borderColor = cs.primary.copy(alpha = 0.4f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Info, null, tint = cs.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("KeyForge Studio • Auto-Version Build", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} (versionCode: ${BuildConfig.VERSION_CODE})",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.primary
                        )
                        Text(
                            text = "Dikelola otomatis via version.properties — bertambah pada setiap assemble/bundle build.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("ALL" to "Semua", "SIGN" to "Sign", "VERIFY" to "Verify", "EDIT" to "Edit", "FAILED" to "Gagal").forEach { (key, label) ->
                    FilterChip(
                        selected = filter == key,
                        onClick = { viewModel.setFilter(key) },
                        label = { Text(label) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                StudioCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.History, null, tint = cs.primary, modifier = Modifier.size(34.dp))
                        Text("Belum Ada Catatan Aktivitas", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Setiap operasi sign, verify, edit file, dan cadangan akan tercatat di sini secara lokal.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { log ->
                val (bg, fg) = when (log.status) {
                    "SUCCESS" -> studio.verifiedContainer to studio.verifiedOnContainer
                    "WARNING" -> studio.warningContainer to studio.warningOnContainer
                    else -> cs.errorContainer to cs.onErrorContainer
                }
                StudioCard {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                StudioBadge(log.type, cs.surfaceContainerHigh, cs.primary)
                                StudioBadge(log.status, bg, fg)
                            }
                            Text(
                                text = log.targetFileName,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(log.message, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            Text(
                                text = FormatHelper.formatDateTime(log.timestampMillis),
                                style = MaterialTheme.typography.labelSmall,
                                color = studio.textMuted
                            )
                        }
                        IconButton(onClick = { viewModel.deleteLog(log.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus log", tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
