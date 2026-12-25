package com.example.data

import android.content.Context
import com.example.core.crypto.BackupCryptoManager
import com.example.core.crypto.BackupKeystoreEntry
import com.example.core.crypto.BackupPayload
import com.example.core.crypto.KeyAlgorithmOption
import com.example.core.crypto.KeystoreFormat
import com.example.core.crypto.KeystoreGenerationRequest
import com.example.core.crypto.KeystoreManager
import com.example.core.crypto.QuickSignPreferences
import com.example.core.crypto.SigningOptions
import com.example.core.crypto.SigningPreset
import com.example.data.local.KeystoreDao
import com.example.data.local.KeystoreRecord
import com.example.data.local.OperationLog
import com.example.data.local.OperationLogDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class KeyForgeRepository(
    private val context: Context,
    private val keystoreDao: KeystoreDao,
    private val logDao: OperationLogDao
) {
    val keystores: Flow<List<KeystoreRecord>> = keystoreDao.getAllKeystores()
    val logs: Flow<List<OperationLog>> = logDao.getAllLogs()

    val keystoreDir: File
        get() = File(context.filesDir, "keystores").apply { if (!exists()) mkdirs() }

    val outputsCacheDir: File
        get() = File(context.cacheDir, "outputs").apply { if (!exists()) mkdirs() }

    val workspaceCacheDir: File
        get() = File(context.cacheDir, "workspace").apply { if (!exists()) mkdirs() }

    val quickSignPrefs: QuickSignPreferences = QuickSignPreferences(context)

    fun loadSigningPreset(): SigningPreset = quickSignPrefs.loadPreset()

    fun saveSigningOptions(options: SigningOptions) = quickSignPrefs.saveSigningOptions(options)

    fun saveLastKeystoreId(id: Long) = quickSignPrefs.saveLastKeystoreId(id)

    /**
     * Ensures a ready-to-use zero-config "Quick Debug Key" (PKCS12 RSA-2048) exists locally.
     * Its randomly generated password is encrypted via AndroidKeyStore AES-256-GCM.
     * Caller MUST zero out the returned CharArray in a `finally` block.
     */
    suspend fun ensureQuickDebugKeystore(): Pair<KeystoreRecord, CharArray> = withContext(Dispatchers.IO) {
        val preset = quickSignPrefs.loadPreset()
        val existingPass = quickSignPrefs.readQuickDebugPassword()
        if (preset.quickDebugKeystoreId > 0L && existingPass != null) {
            val all = keystoreDao.getAllKeystoresOnce()
            val match = all.firstOrNull { it.id == preset.quickDebugKeystoreId }
            if (match != null) {
                val f = File(match.internalPath)
                if (f.exists() && f.canonicalPath.startsWith(keystoreDir.canonicalPath + File.separator)) {
                    return@withContext match to existingPass
                }
            }
            existingPass.fill('\u0000')
        }

        // Provision brand-new Quick Debug keystore with random AndroidKeyStore-protected password
        val randomPass = QuickSignPreferences.generateRandomPassword(24)
        val generated = KeystoreManager.generateKeystore(
            KeystoreGenerationRequest(
                displayName = "Quick Debug Key",
                format = KeystoreFormat.PKCS12,
                alias = "keyforge_debug",
                storePassword = randomPass.copyOf(),
                keyPassword = randomPass.copyOf(),
                algorithm = KeyAlgorithmOption.RSA_2048,
                validityYears = 25,
                commonName = "KeyForge Quick Debug",
                organization = "KeyForge Studio",
                country = "ID"
            )
        )
        val savedFile = saveKeystoreFile(generated.fileName, generated.bytes)
        val record = KeystoreRecord(
            displayName = "Quick Debug Key",
            fileName = generated.fileName,
            internalPath = savedFile.absolutePath,
            format = KeystoreFormat.PKCS12.name,
            defaultAlias = generated.alias,
            keyAlgorithm = generated.keyAlgorithmLabel,
            subjectDn = generated.subjectDn,
            sha256Fingerprint = generated.sha256Fingerprint,
            validFromMillis = generated.validFromMillis,
            validUntilMillis = generated.validUntilMillis
        )
        val newId = keystoreDao.insert(record)
        val storedRecord = record.copy(id = newId)
        quickSignPrefs.saveQuickDebugKeystore(newId, randomPass)
        storedRecord to randomPass
    }

    suspend fun saveKeystoreFile(
        fileName: String,
        bytes: ByteArray
    ): File = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(fileName)
        val target = File(keystoreDir, "${System.currentTimeMillis()}_$safeName")
        target.writeBytes(bytes)
        target
    }

    suspend fun insertKeystoreRecord(record: KeystoreRecord): Long {
        return keystoreDao.insert(record)
    }

    suspend fun readKeystoreBytes(record: KeystoreRecord): ByteArray = withContext(Dispatchers.IO) {
        val file = File(record.internalPath)
        require(file.canonicalPath.startsWith(keystoreDir.canonicalPath + File.separator)) {
            "Akses jalur keystore ditolak."
        }
        require(file.exists()) { "File keystore tidak ditemukan di brankas lokal." }
        file.readBytes()
    }

    suspend fun deleteKeystore(record: KeystoreRecord) = withContext(Dispatchers.IO) {
        val file = File(record.internalPath)
        if (file.exists() && file.canonicalPath.startsWith(keystoreDir.canonicalPath + File.separator)) {
            file.delete()
        }
        keystoreDao.deleteById(record.id)
    }

    suspend fun exportEncryptedBackup(password: CharArray): ByteArray = withContext(Dispatchers.IO) {
        val records = keystoreDao.getAllKeystoresOnce()
        val entries = records.mapNotNull { rec ->
            val file = File(rec.internalPath)
            if (file.exists() && file.canonicalPath.startsWith(keystoreDir.canonicalPath + File.separator)) {
                BackupKeystoreEntry(
                    displayName = rec.displayName,
                    fileName = rec.fileName,
                    format = rec.format,
                    defaultAlias = rec.defaultAlias,
                    keyAlgorithm = rec.keyAlgorithm,
                    subjectDn = rec.subjectDn,
                    sha256Fingerprint = rec.sha256Fingerprint,
                    validFromMillis = rec.validFromMillis,
                    validUntilMillis = rec.validUntilMillis,
                    keystoreBytes = file.readBytes()
                )
            } else {
                null
            }
        }
        BackupCryptoManager.encryptBackup(
            payload = BackupPayload(
                exportedAtMillis = System.currentTimeMillis(),
                keystores = entries
            ),
            password = password
        )
    }

    suspend fun importEncryptedBackup(
        encryptedBytes: ByteArray,
        password: CharArray
    ): Int = withContext(Dispatchers.IO) {
        val payload = BackupCryptoManager.decryptBackup(encryptedBytes, password)
        var importedCount = 0
        for (entry in payload.keystores) {
            val savedFile = saveKeystoreFile(entry.fileName, entry.keystoreBytes)
            keystoreDao.insert(
                KeystoreRecord(
                    displayName = entry.displayName,
                    fileName = entry.fileName,
                    internalPath = savedFile.absolutePath,
                    format = entry.format,
                    defaultAlias = entry.defaultAlias,
                    keyAlgorithm = entry.keyAlgorithm,
                    subjectDn = entry.subjectDn,
                    sha256Fingerprint = entry.sha256Fingerprint,
                    validFromMillis = entry.validFromMillis,
                    validUntilMillis = entry.validUntilMillis
                )
            )
            importedCount++
        }
        importedCount
    }

    suspend fun logOperation(
        type: String,
        targetFileName: String,
        status: String,
        message: String,
        keystoreName: String = "",
        alias: String = "",
        schemesSummary: String = "",
        outputSha256: String = ""
    ) {
        logDao.insert(
            OperationLog(
                type = type,
                targetFileName = targetFileName,
                keystoreName = keystoreName,
                alias = alias,
                schemesSummary = schemesSummary,
                status = status,
                message = message,
                outputSha256 = outputSha256
            )
        )
    }

    suspend fun deleteLog(id: Long) = logDao.deleteById(id)

    suspend fun clearAllLogs() = logDao.clearAll()

    fun sanitizeFileName(raw: String): String {
        return raw.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "file.bin" }
    }
}
