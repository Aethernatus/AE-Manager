package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.crypto.VerificationStatus
import com.example.ui.components.FingerprintCopyRow
import com.example.ui.components.SafFileHelper
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioBadge
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioPasswordField
import com.example.ui.components.studioTextFieldColors
import com.example.ui.state.SignViewModel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors

@Composable
fun SignScreen(
    viewModel: SignViewModel,
    onNavigateToKeystore: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val savedKeystores by viewModel.savedKeystores.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current

    val pickApkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.pickApk(context, uri)
    }
    val pickExternalKsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.pickExternalKeystore(context, uri)
    }
    val saveSignedApkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        if (uri != null) viewModel.saveSignedApkToUri(context, uri)
    }
    val saveIdSigLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) viewModel.saveIdSigToUri(context, uri)
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let {
            onShowMessage(it)
            viewModel.clearFeedback()
        }
    }
    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let {
            onShowMessage(it)
            viewModel.clearFeedback()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(cs.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Penandatangan APK",
                subtitle = "Dukungan lengkap V1, V2, V3 & V4 (.idsig) dengan alignment 4K/16K otomatis."
            )
        }

        // 1. Source APK card
        item {
            StudioCard {
                Text("1. Pilih APK Sumber", style = MaterialTheme.typography.titleMedium)
                if (state.selectedApkName != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.CheckCircle, null, tint = studio.verified, modifier = Modifier.size(20.dp))
                        Text(
                            text = state.selectedApkName ?: "",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Text(
                        text = "Belum ada APK dipilih. Anda juga bisa mengirim APK hasil edit dari tab Editor.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = { pickApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")) },
                    modifier = Modifier.fillMaxWidth().testTag("sign_pick_apk_button")
                ) {
                    Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.selectedApkName == null) "Pilih File APK" else "Ganti File APK")
                }
                if (state.selectedApkName != null) {
                    Button(
                        onClick = { viewModel.quickSignWithAutoKey() },
                        enabled = !state.isSigning,
                        modifier = Modifier.fillMaxWidth().testTag("sign_quick_auto_button")
                    ) {
                        Icon(Icons.Outlined.FlashOn, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Quick Sign Tanpa Config (Dev Key)")
                    }
                    Text(
                        text = "Otomatis memakai kunci debug bawaan & preset skema terakhir Anda tanpa input password.",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Keystore selector card
        item {
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("2. Pilih Keystore (JKS / PKCS12)", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { pickExternalKsLauncher.launch(arrayOf("*/*")) }) {
                        Text("Impor")
                    }
                }

                if (state.externalKeystoreName != null) {
                    Surface(
                        color = cs.primaryContainer.copy(alpha = 0.45f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Key, null, tint = cs.primary, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Eksternal: ${state.externalKeystoreName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (savedKeystores.isEmpty() && state.externalKeystoreName == null) {
                    Text(
                        text = "Vault keystore masih kosong. Buat keystore baru atau impor file .jks / .p12 Anda.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onNavigateToKeystore,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Buka Pembuat Keystore")
                    }
                } else {
                    savedKeystores.forEach { ks ->
                        val selected = state.selectedVaultKeystore?.id == ks.id && state.externalKeystoreName == null
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) cs.primaryContainer.copy(alpha = 0.35f) else cs.surfaceContainerLowest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.selectVaultKeystore(ks) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { viewModel.selectVaultKeystore(ks) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ks.displayName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${ks.format} • alias: ${ks.defaultAlias}",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                                StudioBadge(
                                    label = ks.format,
                                    containerColor = cs.surfaceContainerHigh,
                                    contentColor = cs.primary
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = state.alias,
                    onValueChange = viewModel::updateAlias,
                    label = { Text("Alias Kunci (opsional jika hanya 1)") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("sign_alias_input")
                )

                StudioPasswordField(
                    value = state.storePassword,
                    onValueChange = viewModel::updateStorePassword,
                    label = "Kata Sandi Keystore",
                    testTag = "sign_store_password"
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = state.sameKeyPassword,
                        onCheckedChange = viewModel::updateSameKeyPassword
                    )
                    Text("Kata sandi kunci sama dengan keystore", style = MaterialTheme.typography.bodySmall)
                }

                AnimatedVisibility(visible = !state.sameKeyPassword) {
                    StudioPasswordField(
                        value = state.keyPassword,
                        onValueChange = viewModel::updateKeyPassword,
                        label = "Kata Sandi Alias Kunci",
                        testTag = "sign_key_password"
                    )
                }
            }
        }

        // 3. Signing scheme toggles card
        item {
            StudioCard {
                Text("3. Skema Tanda Tangan & Alignment", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.options.enableV1,
                        onClick = { viewModel.updateOptions { it.copy(enableV1 = !it.enableV1) } },
                        label = { Text("V1 JAR") },
                        modifier = Modifier.testTag("sign_toggle_v1")
                    )
                    FilterChip(
                        selected = state.options.enableV2,
                        onClick = { viewModel.updateOptions { it.copy(enableV2 = !it.enableV2) } },
                        label = { Text("V2") },
                        modifier = Modifier.testTag("sign_toggle_v2")
                    )
                    FilterChip(
                        selected = state.options.enableV3,
                        onClick = { viewModel.updateOptions { it.copy(enableV3 = !it.enableV3) } },
                        label = { Text("V3") },
                        modifier = Modifier.testTag("sign_toggle_v3")
                    )
                    FilterChip(
                        selected = state.options.enableV4,
                        onClick = { viewModel.updateOptions { it.copy(enableV4 = !it.enableV4) } },
                        label = { Text("V4") },
                        modifier = Modifier.testTag("sign_toggle_v4")
                    )
                }
                Text(
                    text = if (state.options.enableV4) "V4 aktif: akan menghasilkan file tambahan .idsig untuk instalasi inkremental Android 11+ (membutuhkan V2 atau V3)."
                    else "Rekomendasi modern: V1 + V2 + V3 aktif untuk kompatibilitas semua versi Android.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Page Alignment 16KB untuk .so", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Kepatuhan perangkat Android 15/16+ (mematikan akan memakai 4KB).",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.options.alignSoPage16Kb,
                        onCheckedChange = { checked -> viewModel.updateOptions { it.copy(alignSoPage16Kb = checked) } }
                    )
                }
            }
        }

        // Progress or primary action
        item {
            if (state.isSigning && state.currentStage != null) {
                StudioCard {
                    Text(state.currentStage?.label ?: "Memproses…", style = MaterialTheme.typography.titleSmall)
                    LinearProgressIndicator(
                        progress = { state.currentStage?.fraction ?: 0.2f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Button(
                    onClick = viewModel::signNow,
                    modifier = Modifier.fillMaxWidth().testTag("sign_execute_button")
                ) {
                    Icon(Icons.Outlined.Draw, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sign APK (${state.options.summary()})")
                }
            }
        }

        // Signing result card
        state.result?.let { result ->
            item {
                val isOk = result.verificationReport.status == VerificationStatus.VERIFIED
                StudioCard(
                    containerColor = if (isOk) studio.verifiedContainer.copy(alpha = 0.55f) else studio.warningContainer.copy(alpha = 0.55f),
                    borderColor = if (isOk) studio.verified else studio.warning
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = if (isOk) studio.verified else studio.warning
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isOk) "APK Ditandatangani & Terverifikasi" else "Ditandatangani dengan Peringatan",
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface
                            )
                            Text(
                                text = "Skema aktif: ${result.verificationReport.schemesSummary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }

                    FingerprintCopyRow(
                        label = "SHA-256 OUTPUT APK",
                        value = result.outputSha256,
                        onCopy = {
                            clipboard.setText(AnnotatedString(result.outputSha256))
                            onShowMessage("SHA-256 disalin.")
                        }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { saveSignedApkLauncher.launch(result.outputApk.name) },
                            modifier = Modifier.weight(1f).testTag("sign_save_output_button")
                        ) {
                            Icon(Icons.Outlined.Save, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Simpan APK")
                        }
                        OutlinedButton(
                            onClick = {
                                SafFileHelper.shareFile(
                                    context,
                                    result.outputApk,
                                    "application/vnd.android.package-archive"
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Share, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Bagikan")
                        }
                    }

                    result.outputIdSig?.let { idSig ->
                        OutlinedButton(
                            onClick = { saveIdSigLauncher.launch(idSig.name) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Save, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Simpan File V4 (.idsig)")
                        }
                    }
                }
            }
        }
    }
}
