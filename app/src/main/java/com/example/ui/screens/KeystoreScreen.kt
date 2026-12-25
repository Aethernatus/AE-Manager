package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.crypto.KeyAlgorithmOption
import com.example.core.crypto.KeystoreFormat
import com.example.core.crypto.KeystoreManager
import com.example.data.local.KeystoreRecord
import com.example.ui.components.FingerprintCopyRow
import com.example.ui.components.FormatHelper
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioBadge
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioPasswordField
import com.example.ui.components.studioTextFieldColors
import com.example.ui.state.KeystoreViewModel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors

@Composable
fun KeystoreScreen(
    viewModel: KeystoreViewModel,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val keystores by viewModel.keystores.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current

    var showCreateDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showBackupExportDialog by remember { mutableStateOf(false) }
    var showBackupImportDialog by remember { mutableStateOf(false) }
    var pendingExportRecord by remember { mutableStateOf<KeystoreRecord?>(null) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }

    val exportSingleKsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val rec = pendingExportRecord
        if (uri != null && rec != null) {
            viewModel.exportKeystoreFileToUri(context, rec, uri)
        }
        pendingExportRecord = null
    }
    val importKsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingImportUri = uri
            showImportDialog = true
        }
    }
    val createBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) viewModel.writePendingBackupToUri(context, uri)
    }
    val restoreBackupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingRestoreUri = uri
            showBackupImportDialog = true
        }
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
                title = "Brankas & Pembuat Keystore",
                subtitle = "Buat & kelola keystore JKS / PKCS12 lokal dengan cadangan terenkripsi .kfbak."
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.weight(1f).testTag("ks_create_button")
                ) {
                    Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Buat Baru")
                }
                OutlinedButton(
                    onClick = { importKsPicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f).testTag("ks_import_button")
                ) {
                    Icon(Icons.Outlined.UploadFile, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Impor File")
                }
            }
        }

        item {
            StudioCard {
                Text("Cadangan Terenkripsi (AES-256-GCM)", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Ekspor semua keystore ke satu berkas .kfbak berpelindung kata sandi, atau pulihkan di perangkat lain.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { showBackupExportDialog = true },
                        enabled = keystores.isNotEmpty(),
                        modifier = Modifier.weight(1f).testTag("ks_backup_export_button")
                    ) {
                        Icon(Icons.Outlined.CloudUpload, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ekspor .kfbak")
                    }
                    OutlinedButton(
                        onClick = { restoreBackupPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f).testTag("ks_backup_import_button")
                    ) {
                        Icon(Icons.Outlined.CloudDownload, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pulihkan")
                    }
                }
            }
        }

        if (keystores.isEmpty()) {
            item {
                StudioCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Key, null, tint = cs.primary, modifier = Modifier.size(36.dp))
                        Text("Belum Ada Keystore Tersimpan", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Tekan 'Buat Baru' untuk membuat sertifikat penandatanganan .jks atau .p12 langsung di perangkat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(keystores, key = { it.id }) { ks ->
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(ks.displayName, style = MaterialTheme.typography.titleMedium)
                                StudioBadge(
                                    label = ks.format,
                                    containerColor = cs.primaryContainer,
                                    contentColor = cs.onPrimaryContainer
                                )
                            }
                            Text(
                                text = "${ks.fileName} • ${ks.keyAlgorithm} • Alias: ${ks.defaultAlias}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant
                            )
                            Text(
                                text = "Berlaku s/d ${FormatHelper.formatDate(ks.validUntilMillis)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = studio.verified
                            )
                        }
                        IconButton(onClick = {
                            pendingExportRecord = ks
                            exportSingleKsLauncher.launch(ks.fileName)
                        }) {
                            Icon(Icons.Outlined.FileDownload, contentDescription = "Ekspor keystore", tint = cs.primary)
                        }
                        IconButton(onClick = { viewModel.deleteKeystore(ks) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus keystore", tint = cs.error)
                        }
                    }

                    FingerprintCopyRow(
                        label = "SHA-256",
                        value = ks.sha256Fingerprint,
                        onCopy = {
                            clipboard.setText(AnnotatedString(ks.sha256Fingerprint))
                            onShowMessage("Fingerprint SHA-256 disalin.")
                        }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateKeystoreDialog(
            isBusy = state.isBusy,
            onDismiss = { showCreateDialog = false },
            onCreate = { name, format, alias, storePass, keyPass, alg, years, cn, ou, org, country ->
                viewModel.createKeystore(
                    displayName = name,
                    format = format,
                    alias = alias,
                    storePassword = storePass,
                    keyPassword = keyPass,
                    algorithm = alg,
                    validityYears = years,
                    commonName = cn,
                    orgUnit = ou,
                    organization = org,
                    country = country,
                    onComplete = { showCreateDialog = false }
                )
            }
        )
    }

    if (showImportDialog && pendingImportUri != null) {
        var label by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {
                showImportDialog = false
                pendingImportUri = null
            },
            title = { Text("Impor Keystore yang Ada") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Nama tampilan (opsional)") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    StudioPasswordField(
                        value = password,
                        onValueChange = { password = it },
                        label = "Kata Sandi Keystore",
                        testTag = "import_ks_password"
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    pendingImportUri?.let { uri ->
                        viewModel.importExistingKeystore(context, uri, label, password) {
                            showImportDialog = false
                            pendingImportUri = null
                        }
                    }
                }) { Text("Verifikasi & Impor") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showImportDialog = false
                    pendingImportUri = null
                }) { Text("Batal") }
            }
        )
    }

    if (showBackupExportDialog) {
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBackupExportDialog = false },
            title = { Text("Ekspor Cadangan .kfbak") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Masukkan kata sandi enkripsi (minimal 6 karakter). Simpan kata sandi ini karena diperlukan saat memulihkan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    StudioPasswordField(value = pass, onValueChange = { pass = it }, label = "Kata Sandi Cadangan", testTag = "backup_export_pass")
                }
            },
            confirmButton = {
                Button(
                    enabled = pass.length >= 6,
                    onClick = {
                        viewModel.prepareEncryptedBackup(pass) {
                            showBackupExportDialog = false
                            createBackupLauncher.launch("ae_manager_backup.kfbak")
                        }
                    }
                ) { Text("Enkripsi & Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showBackupExportDialog = false }) { Text("Batal") }
            }
        )
    }

    if (showBackupImportDialog && pendingRestoreUri != null) {
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {
                showBackupImportDialog = false
                pendingRestoreUri = null
            },
            title = { Text("Pulihkan Cadangan .kfbak") },
            text = {
                StudioPasswordField(value = pass, onValueChange = { pass = it }, label = "Kata Sandi Cadangan", testTag = "backup_import_pass")
            },
            confirmButton = {
                Button(
                    enabled = pass.length >= 6,
                    onClick = {
                        pendingRestoreUri?.let { uri ->
                            viewModel.restoreEncryptedBackup(context, uri, pass) {
                                showBackupImportDialog = false
                                pendingRestoreUri = null
                            }
                        }
                    }
                ) { Text("Dekripsi & Pulihkan") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBackupImportDialog = false
                    pendingRestoreUri = null
                }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun CreateKeystoreDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, KeystoreFormat, String, String, String, KeyAlgorithmOption, Int, String, String, String, String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current

    var displayName by remember { mutableStateOf("Release Key") }
    var format by remember { mutableStateOf(KeystoreFormat.PKCS12) }
    var alias by remember { mutableStateOf("release") }
    var algorithm by remember { mutableStateOf(KeyAlgorithmOption.RSA_2048) }
    var validityText by remember { mutableStateOf("25") }
    var storePass by remember { mutableStateOf("") }
    var confirmPass by remember { mutableStateOf("") }
    var commonName by remember { mutableStateOf("Developer Studio") }
    var orgUnit by remember { mutableStateOf("Mobile") }
    var org by remember { mutableStateOf("AE Manager") }
    var country by remember { mutableStateOf("ID") }

    val (strengthScore, strengthLabel) = remember(storePass) {
        KeystoreManager.evaluatePasswordStrength(storePass)
    }
    val isValid = alias.isNotBlank() && storePass.length >= 6 && storePass == confirmPass &&
        commonName.isNotBlank() && (validityText.toIntOrNull() ?: 0) in 1..100

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buat Keystore Baru") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Format File", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KeystoreFormat.entries.forEach { f ->
                        FilterChip(
                            selected = format == f,
                            onClick = { format = f },
                            label = { Text("${f.label} (.${f.extension})") }
                        )
                    }
                }
                Text("Algoritma Kunci", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KeyAlgorithmOption.entries.forEach { alg ->
                        FilterChip(
                            selected = algorithm == alg,
                            onClick = { algorithm = alg },
                            label = { Text(alg.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Nama Keystore") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = alias,
                        onValueChange = { alias = it },
                        label = { Text("Alias") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.weight(1.4f)
                    )
                    OutlinedTextField(
                        value = validityText,
                        onValueChange = { validityText = it.filter(Char::isDigit).take(3) },
                        label = { Text("Tahun") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = studioTextFieldColors(),
                        modifier = Modifier.weight(0.8f)
                    )
                }
                StudioPasswordField(value = storePass, onValueChange = { storePass = it }, label = "Kata Sandi (min. 6)", testTag = "new_ks_pass")
                if (storePass.isNotEmpty()) {
                    LinearProgressIndicator(
                        progress = { strengthScore },
                        color = if (strengthScore >= 0.65f) studio.verified else studio.warning,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Kekuatan sandi: $strengthLabel", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
                StudioPasswordField(
                    value = confirmPass,
                    onValueChange = { confirmPass = it },
                    label = "Ulangi Kata Sandi",
                    isError = confirmPass.isNotEmpty() && confirmPass != storePass,
                    supportingText = if (confirmPass.isNotEmpty() && confirmPass != storePass) "Kata sandi tidak cocok" else null,
                    testTag = "new_ks_confirm"
                )
                OutlinedTextField(
                    value = commonName,
                    onValueChange = { commonName = it },
                    label = { Text("Common Name (CN)") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = org,
                        onValueChange = { org = it },
                        label = { Text("Organisasi (O)") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = country,
                        onValueChange = { country = it.uppercase().take(2) },
                        label = { Text("Kode (C)") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.width(86.dp)
                    )
                }
                OutlinedTextField(
                    value = orgUnit,
                    onValueChange = { orgUnit = it },
                    label = { Text("Unit Organisasi (OU)") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = isValid && !isBusy,
                onClick = {
                    onCreate(
                        displayName,
                        format,
                        alias,
                        storePass,
                        storePass,
                        algorithm,
                        validityText.toIntOrNull() ?: 25,
                        commonName,
                        orgUnit,
                        org,
                        country
                    )
                },
                modifier = Modifier.testTag("confirm_create_ks_button")
            ) {
                Text(if (isBusy) "Membuat…" else "Buat Keystore")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}
