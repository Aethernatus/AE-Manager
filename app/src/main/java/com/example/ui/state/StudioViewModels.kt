package com.example.ui.state

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.crypto.ApkSigningEngine
import com.example.core.crypto.KeyAlgorithmOption
import com.example.core.crypto.KeystoreFormat
import com.example.core.crypto.KeystoreGenerationRequest
import com.example.core.crypto.KeystoreManager
import com.example.core.crypto.SigningOptions
import com.example.core.crypto.SigningResult
import com.example.core.crypto.SigningStage
import com.example.core.crypto.VerificationReport
import com.example.core.crypto.VerificationStatus
import com.example.data.KeyForgeRepository
import com.example.data.local.KeystoreRecord
import com.example.data.local.OperationLog
import com.example.ui.components.SafFileHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SignUiState(
    val selectedApkFile: File? = null,
    val selectedApkName: String? = null,
    val selectedVaultKeystore: KeystoreRecord? = null,
    val externalKeystoreBytes: ByteArray? = null,
    val externalKeystoreName: String? = null,
    val alias: String = "",
    val storePassword: String = "",
    val keyPassword: String = "",
    val sameKeyPassword: Boolean = true,
    val options: SigningOptions = SigningOptions(),
    val isSigning: Boolean = false,
    val currentStage: SigningStage? = null,
    val result: SigningResult? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class SignViewModel(private val repository: KeyForgeRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(SignUiState())
    val uiState: StateFlow<SignUiState> = _uiState.asStateFlow()

    val savedKeystores: StateFlow<List<KeystoreRecord>> = repository.keystores
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        val preset = repository.loadSigningPreset()
        _uiState.update { it.copy(options = preset.toSigningOptions()) }
        viewModelScope.launch {
            savedKeystores.collect { list ->
                if (_uiState.value.selectedVaultKeystore == null && _uiState.value.externalKeystoreBytes == null && list.isNotEmpty()) {
                    val lastId = repository.loadSigningPreset().lastKeystoreId
                    val match = list.firstOrNull { it.id == lastId }
                    if (match != null) {
                        _uiState.update { it.copy(selectedVaultKeystore = match, alias = match.defaultAlias) }
                    }
                }
            }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun setApkFromRebuiltFile(file: File, displayName: String) {
        _uiState.update {
            it.copy(
                selectedApkFile = file,
                selectedApkName = displayName,
                result = null,
                statusMessage = "APK hasil rebuild siap ditandatangani."
            )
        }
    }

    fun pickApk(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val name = SafFileHelper.getDisplayName(context, uri)
                val cached = File(repository.outputsCacheDir, "src_${System.currentTimeMillis()}_${repository.sanitizeFileName(name)}")
                withContext(Dispatchers.IO) { SafFileHelper.copyUriToFile(context, uri, cached) }
                _uiState.update {
                    it.copy(
                        selectedApkFile = cached,
                        selectedApkName = name,
                        result = null,
                        errorMessage = null,
                        statusMessage = "APK dipilih: $name"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Gagal memuat APK: ${e.message}") }
            }
        }
    }

    fun selectVaultKeystore(record: KeystoreRecord) {
        repository.saveLastKeystoreId(record.id)
        _uiState.update {
            it.copy(
                selectedVaultKeystore = record,
                externalKeystoreBytes = null,
                externalKeystoreName = null,
                alias = record.defaultAlias,
                errorMessage = null
            )
        }
    }

    fun pickExternalKeystore(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val name = SafFileHelper.getDisplayName(context, uri)
                val bytes = withContext(Dispatchers.IO) { SafFileHelper.readBytesFromUri(context, uri, 8 * 1024 * 1024) }
                _uiState.update {
                    it.copy(
                        selectedVaultKeystore = null,
                        externalKeystoreBytes = bytes,
                        externalKeystoreName = name,
                        errorMessage = null,
                        statusMessage = "Keystore eksternal dimuat: $name"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Gagal membaca keystore: ${e.message}") }
            }
        }
    }

    fun updateAlias(value: String) = _uiState.update { it.copy(alias = value) }
    fun updateStorePassword(value: String) = _uiState.update { it.copy(storePassword = value) }
    fun updateKeyPassword(value: String) = _uiState.update { it.copy(keyPassword = value) }
    fun updateSameKeyPassword(same: Boolean) = _uiState.update { it.copy(sameKeyPassword = same) }
    fun updateOptions(transform: (SigningOptions) -> SigningOptions) {
        _uiState.update {
            val next = transform(it.options)
            repository.saveSigningOptions(next)
            it.copy(options = next)
        }
    }

    /**
     * Zero-config 1-tap signing using the auto-provisioned Quick Debug Key
     * (password wrapped in AndroidKeyStore AES-256-GCM) and saved scheme preset.
     */
    fun quickSignWithAutoKey(apkFileOverride: File? = null, displayNameOverride: String? = null) {
        val state = _uiState.value
        val apkFile = apkFileOverride ?: state.selectedApkFile
        val apkName = displayNameOverride ?: state.selectedApkName ?: apkFile?.name ?: "app.apk"
        if (apkFile == null || !apkFile.exists()) {
            _uiState.update { it.copy(errorMessage = "Pilih atau rebuild file APK terlebih dahulu.") }
            return
        }

        if (apkFileOverride != null) {
            _uiState.update {
                it.copy(selectedApkFile = apkFileOverride, selectedApkName = apkName, result = null)
            }
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(isSigning = true, currentStage = SigningStage.VALIDATING, errorMessage = null, result = null)
            }
            var debugPass: CharArray? = null
            try {
                val (record, pass) = repository.ensureQuickDebugKeystore()
                debugPass = pass
                val ksBytes = withContext(Dispatchers.IO) { repository.readKeystoreBytes(record) }
                val keyMaterial = withContext(Dispatchers.Default) {
                    KeystoreManager.loadKeyMaterial(ksBytes, pass.copyOf(), record.defaultAlias, pass.copyOf())
                }
                val presetOptions = repository.loadSigningPreset().toSigningOptions()
                val outBase = apkName.removeSuffix(".apk")
                val outApk = File(repository.outputsCacheDir, "${repository.sanitizeFileName(outBase)}_signed.apk")
                val outIdSig = if (presetOptions.enableV4) {
                    File(repository.outputsCacheDir, "${outApk.name}.idsig")
                } else null

                val result = withContext(Dispatchers.IO) {
                    ApkSigningEngine.signApk(
                        inputApk = apkFile,
                        outputApk = outApk,
                        keyMaterial = keyMaterial,
                        options = presetOptions,
                        v4OutputFile = outIdSig,
                        onProgress = { stage -> _uiState.update { it.copy(currentStage = stage) } }
                    )
                }

                repository.logOperation(
                    type = "QUICK_SIGN",
                    targetFileName = outApk.name,
                    keystoreName = record.displayName,
                    alias = keyMaterial.alias,
                    schemesSummary = result.verificationReport.schemesSummary,
                    status = if (result.verificationReport.status == VerificationStatus.VERIFIED) "SUCCESS" else "WARNING",
                    message = "Quick Build & Sign tanpa config selesai (${result.verificationReport.schemesSummary}).",
                    outputSha256 = result.outputSha256
                )

                _uiState.update {
                    it.copy(
                        selectedVaultKeystore = record,
                        alias = record.defaultAlias,
                        options = presetOptions,
                        isSigning = false,
                        currentStage = SigningStage.DONE,
                        result = result,
                        statusMessage = "Quick Build & Sign selesai & terverifikasi!"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSigning = false,
                        currentStage = null,
                        errorMessage = "Gagal Quick Sign: ${e.message}"
                    )
                }
            } finally {
                debugPass?.fill('\u0000')
            }
        }
    }

    fun signNow() {
        val state = _uiState.value
        val apkFile = state.selectedApkFile
        if (apkFile == null || !apkFile.exists()) {
            _uiState.update { it.copy(errorMessage = "Pilih file APK terlebih dahulu.") }
            return
        }
        if (state.selectedVaultKeystore == null && state.externalKeystoreBytes == null) {
            _uiState.update { it.copy(errorMessage = "Pilih keystore dari Vault atau impor file keystore.") }
            return
        }
        if (state.storePassword.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Masukkan kata sandi keystore.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSigning = true, currentStage = SigningStage.VALIDATING, errorMessage = null, result = null) }
            val storePassChars = state.storePassword.toCharArray()
            val keyPassChars = (if (state.sameKeyPassword) state.storePassword else state.keyPassword).toCharArray()
            try {
                val ksBytes = withContext(Dispatchers.IO) {
                    state.externalKeystoreBytes ?: repository.readKeystoreBytes(state.selectedVaultKeystore!!)
                }
                val ksLabel = state.selectedVaultKeystore?.displayName ?: state.externalKeystoreName ?: "keystore"

                val keyMaterial = withContext(Dispatchers.Default) {
                    val effectiveAlias = state.alias.trim().ifEmpty {
                        KeystoreManager.inspectKeystore(ksBytes, storePassChars).aliases.firstOrNull()
                            ?: throw IllegalArgumentException("Tidak ada alias kunci di dalam keystore.")
                    }
                    KeystoreManager.loadKeyMaterial(ksBytes, storePassChars, effectiveAlias, keyPassChars)
                }

                val outBase = (state.selectedApkName ?: "app.apk").removeSuffix(".apk")
                val outApk = File(repository.outputsCacheDir, "${repository.sanitizeFileName(outBase)}_signed.apk")
                val outIdSig = if (state.options.enableV4) {
                    File(repository.outputsCacheDir, "${outApk.name}.idsig")
                } else null

                val result = withContext(Dispatchers.IO) {
                    ApkSigningEngine.signApk(
                        inputApk = apkFile,
                        outputApk = outApk,
                        keyMaterial = keyMaterial,
                        options = state.options,
                        v4OutputFile = outIdSig,
                        onProgress = { stage ->
                            _uiState.update { it.copy(currentStage = stage) }
                        }
                    )
                }

                val verifiedStatus = if (result.verificationReport.status == VerificationStatus.VERIFIED) "SUCCESS" else "WARNING"
                repository.logOperation(
                    type = "SIGN",
                    targetFileName = outApk.name,
                    keystoreName = ksLabel,
                    alias = keyMaterial.alias,
                    schemesSummary = result.verificationReport.schemesSummary,
                    status = verifiedStatus,
                    message = "APK ditandatangani & diverifikasi (${result.verificationReport.schemesSummary}).",
                    outputSha256 = result.outputSha256
                )

                _uiState.update {
                    it.copy(
                        isSigning = false,
                        currentStage = SigningStage.DONE,
                        alias = keyMaterial.alias,
                        result = result,
                        statusMessage = "APK berhasil ditandatangani & terverifikasi!"
                    )
                }
            } catch (e: Exception) {
                repository.logOperation(
                    type = "SIGN",
                    targetFileName = state.selectedApkName ?: "apk",
                    keystoreName = state.selectedVaultKeystore?.displayName ?: state.externalKeystoreName ?: "",
                    alias = state.alias,
                    schemesSummary = state.options.summary(),
                    status = "FAILED",
                    message = e.message ?: "Gagal menandatangani APK."
                )
                _uiState.update {
                    it.copy(
                        isSigning = false,
                        currentStage = null,
                        errorMessage = e.message ?: "Gagal menandatangani APK."
                    )
                }
            } finally {
                storePassChars.fill('\u0000')
                keyPassChars.fill('\u0000')
            }
        }
    }

    fun saveSignedApkToUri(context: Context, uri: Uri) {
        val outApk = _uiState.value.result?.outputApk ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { SafFileHelper.copyFileToUri(context, outApk, uri) }
            }.onSuccess {
                _uiState.update { it.copy(statusMessage = "APK bertanda tangan disimpan.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = "Gagal menyimpan APK: ${err.message}") }
            }
        }
    }

    fun saveIdSigToUri(context: Context, uri: Uri) {
        val idSig = _uiState.value.result?.outputIdSig ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { SafFileHelper.copyFileToUri(context, idSig, uri) }
            }.onSuccess {
                _uiState.update { it.copy(statusMessage = "File V4 .idsig disimpan.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = "Gagal menyimpan .idsig: ${err.message}") }
            }
        }
    }
}

data class KeystoreUiState(
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val pendingExportBytes: ByteArray? = null,
    val pendingImportBytes: ByteArray? = null
)

class KeystoreViewModel(private val repository: KeyForgeRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(KeystoreUiState())
    val uiState: StateFlow<KeystoreUiState> = _uiState.asStateFlow()

    val keystores: StateFlow<List<KeystoreRecord>> = repository.keystores
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun clearFeedback() = _uiState.update { it.copy(statusMessage = null, errorMessage = null) }

    fun createKeystore(
        displayName: String,
        format: KeystoreFormat,
        alias: String,
        storePassword: String,
        keyPassword: String,
        algorithm: KeyAlgorithmOption,
        validityYears: Int,
        commonName: String,
        orgUnit: String,
        organization: String,
        country: String,
        onComplete: () -> Unit
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val sPass = storePassword.toCharArray()
            val kPass = keyPassword.toCharArray()
            try {
                val generated = withContext(Dispatchers.Default) {
                    KeystoreManager.generateKeystore(
                        KeystoreGenerationRequest(
                            displayName = displayName,
                            format = format,
                            alias = alias,
                            storePassword = sPass,
                            keyPassword = kPass,
                            algorithm = algorithm,
                            validityYears = validityYears,
                            commonName = commonName,
                            orgUnit = orgUnit,
                            organization = organization,
                            country = country
                        )
                    )
                }
                val file = repository.saveKeystoreFile(generated.fileName, generated.bytes)
                repository.insertKeystoreRecord(
                    KeystoreRecord(
                        displayName = displayName.trim().ifBlank { generated.alias },
                        fileName = generated.fileName,
                        internalPath = file.absolutePath,
                        format = generated.format.name,
                        defaultAlias = generated.alias,
                        keyAlgorithm = generated.keyAlgorithmLabel,
                        subjectDn = generated.subjectDn,
                        sha256Fingerprint = generated.sha256Fingerprint,
                        validFromMillis = generated.validFromMillis,
                        validUntilMillis = generated.validUntilMillis
                    )
                )
                repository.logOperation(
                    type = "CREATE_KEYSTORE",
                    targetFileName = generated.fileName,
                    keystoreName = displayName,
                    alias = generated.alias,
                    status = "SUCCESS",
                    message = "Keystore ${generated.format.label} (${generated.keyAlgorithmLabel}) dibuat.",
                    outputSha256 = generated.sha256Fingerprint
                )
                _uiState.update { it.copy(isBusy = false, statusMessage = "Keystore ${generated.fileName} berhasil dibuat.") }
                onComplete()
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Gagal membuat keystore.") }
            } finally {
                sPass.fill('\u0000')
                kPass.fill('\u0000')
            }
        }
    }

    fun importExistingKeystore(
        context: Context,
        uri: Uri,
        displayName: String,
        storePassword: String,
        onComplete: () -> Unit
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val passChars = storePassword.toCharArray()
            try {
                val fileName = SafFileHelper.getDisplayName(context, uri)
                val bytes = withContext(Dispatchers.IO) { SafFileHelper.readBytesFromUri(context, uri, 8 * 1024 * 1024) }
                val inspection = withContext(Dispatchers.Default) {
                    KeystoreManager.inspectKeystore(bytes, passChars)
                }
                val firstAlias = inspection.aliases.firstOrNull()
                    ?: throw IllegalArgumentException("Tidak ada entri kunci privat di dalam keystore.")
                val cert = inspection.aliasCertificates[firstAlias]
                val savedFile = repository.saveKeystoreFile(fileName, bytes)
                repository.insertKeystoreRecord(
                    KeystoreRecord(
                        displayName = displayName.trim().ifBlank { fileName.substringBeforeLast('.') },
                        fileName = fileName,
                        internalPath = savedFile.absolutePath,
                        format = inspection.format.name,
                        defaultAlias = firstAlias,
                        keyAlgorithm = cert?.algorithm ?: "Unknown",
                        subjectDn = cert?.subjectDn ?: "",
                        sha256Fingerprint = cert?.sha256Fingerprint ?: "",
                        validFromMillis = cert?.validFromMillis ?: 0L,
                        validUntilMillis = cert?.validUntilMillis ?: 0L
                    )
                )
                repository.logOperation(
                    type = "CREATE_KEYSTORE",
                    targetFileName = fileName,
                    keystoreName = displayName,
                    alias = firstAlias,
                    status = "SUCCESS",
                    message = "Keystore ${inspection.format.label} diimpor (${inspection.aliases.size} alias).",
                    outputSha256 = cert?.sha256Fingerprint ?: ""
                )
                _uiState.update { it.copy(isBusy = false, statusMessage = "Keystore diimpor: $fileName") }
                onComplete()
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Gagal mengimpor keystore.") }
            } finally {
                passChars.fill('\u0000')
            }
        }
    }

    fun deleteKeystore(record: KeystoreRecord) {
        viewModelScope.launch {
            repository.deleteKeystore(record)
            _uiState.update { it.copy(statusMessage = "Keystore dihapus: ${record.displayName}") }
        }
    }

    fun exportKeystoreFileToUri(context: Context, record: KeystoreRecord, destUri: Uri) {
        viewModelScope.launch {
            runCatching {
                val bytes = repository.readKeystoreBytes(record)
                withContext(Dispatchers.IO) { SafFileHelper.writeBytesToUri(context, destUri, bytes) }
            }.onSuccess {
                _uiState.update { it.copy(statusMessage = "File ${record.fileName} berhasil diekspor.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = "Gagal ekspor: ${err.message}") }
            }
        }
    }

    fun prepareEncryptedBackup(password: String, onReady: (ByteArray) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val passChars = password.toCharArray()
            try {
                val bytes = repository.exportEncryptedBackup(passChars)
                repository.logOperation(
                    type = "BACKUP_EXPORT",
                    targetFileName = "ae_manager_backup.kfbak",
                    status = "SUCCESS",
                    message = "Cadangan terenkripsi AES-256-GCM dibuat (${bytes.size} byte)."
                )
                _uiState.update { it.copy(isBusy = false, pendingExportBytes = bytes) }
                onReady(bytes)
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Gagal membuat cadangan.") }
            } finally {
                passChars.fill('\u0000')
            }
        }
    }

    fun writePendingBackupToUri(context: Context, destUri: Uri) {
        val bytes = _uiState.value.pendingExportBytes ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { SafFileHelper.writeBytesToUri(context, destUri, bytes) }
            }.onSuccess {
                _uiState.update { it.copy(pendingExportBytes = null, statusMessage = "Cadangan .kfbak berhasil disimpan.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = "Gagal menyimpan cadangan: ${err.message}") }
            }
        }
    }

    fun restoreEncryptedBackup(context: Context, uri: Uri, password: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val passChars = password.toCharArray()
            try {
                val encBytes = withContext(Dispatchers.IO) { SafFileHelper.readBytesFromUri(context, uri, 32 * 1024 * 1024) }
                val count = repository.importEncryptedBackup(encBytes, passChars)
                repository.logOperation(
                    type = "BACKUP_IMPORT",
                    targetFileName = SafFileHelper.getDisplayName(context, uri),
                    status = "SUCCESS",
                    message = "$count keystore dipulihkan dari cadangan .kfbak."
                )
                _uiState.update { it.copy(isBusy = false, statusMessage = "$count keystore berhasil dipulihkan!") }
                onDone()
            } catch (e: Exception) {
                repository.logOperation(
                    type = "BACKUP_IMPORT",
                    targetFileName = "backup.kfbak",
                    status = "FAILED",
                    message = e.message ?: "Gagal memulihkan cadangan."
                )
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Kata sandi salah atau file rusak.") }
            } finally {
                passChars.fill('\u0000')
            }
        }
    }
}

data class VerifyUiState(
    val isVerifying: Boolean = false,
    val selectedApkFile: File? = null,
    val selectedApkName: String? = null,
    val selectedIdSigFile: File? = null,
    val selectedIdSigName: String? = null,
    val report: VerificationReport? = null,
    val errorMessage: String? = null
)

class VerifyViewModel(private val repository: KeyForgeRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(VerifyUiState())
    val uiState: StateFlow<VerifyUiState> = _uiState.asStateFlow()

    fun pickAndVerifyApk(context: Context, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isVerifying = true, errorMessage = null) }
            try {
                val name = SafFileHelper.getDisplayName(context, uri)
                val cached = File(repository.outputsCacheDir, "verify_${System.currentTimeMillis()}_${repository.sanitizeFileName(name)}")
                withContext(Dispatchers.IO) { SafFileHelper.copyUriToFile(context, uri, cached) }
                val report = withContext(Dispatchers.IO) {
                    ApkSigningEngine.verifyApk(cached, _uiState.value.selectedIdSigFile)
                }.copy(fileName = name)

                repository.logOperation(
                    type = "VERIFY",
                    targetFileName = name,
                    schemesSummary = report.schemesSummary,
                    status = when (report.status) {
                        VerificationStatus.VERIFIED -> "SUCCESS"
                        VerificationStatus.UNSIGNED -> "WARNING"
                        VerificationStatus.INVALID -> "FAILED"
                    },
                    message = "Status: ${report.status.name} (${report.schemesSummary})",
                    outputSha256 = report.apkSha256
                )
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        selectedApkFile = cached,
                        selectedApkName = name,
                        report = report
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isVerifying = false, errorMessage = "Gagal memverifikasi APK: ${e.message}") }
            }
        }
    }

    fun pickOptionalIdSig(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val name = SafFileHelper.getDisplayName(context, uri)
                val cached = File(repository.outputsCacheDir, "verify_${System.currentTimeMillis()}_${repository.sanitizeFileName(name)}")
                withContext(Dispatchers.IO) { SafFileHelper.copyUriToFile(context, uri, cached) }
                _uiState.update { it.copy(selectedIdSigFile = cached, selectedIdSigName = name) }
                val apk = _uiState.value.selectedApkFile
                if (apk != null) {
                    val report = withContext(Dispatchers.IO) { ApkSigningEngine.verifyApk(apk, cached) }
                        .copy(fileName = _uiState.value.selectedApkName ?: apk.name)
                    _uiState.update { it.copy(report = report) }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Gagal membaca .idsig: ${e.message}") }
            }
        }
    }
}

class HistoryViewModel(private val repository: KeyForgeRepository) : ViewModel() {
    val logs: StateFlow<List<OperationLog>> = repository.logs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _filter = MutableStateFlow("ALL")
    val filter: StateFlow<String> = _filter.asStateFlow()

    fun setFilter(value: String) {
        _filter.value = value
    }

    fun deleteLog(id: Long) {
        viewModelScope.launch { repository.deleteLog(id) }
    }

    fun clearAll() {
        viewModelScope.launch { repository.clearAllLogs() }
    }
}
