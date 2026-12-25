package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "keystores")
data class KeystoreRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val displayName: String,
    val fileName: String,
    val internalPath: String,
    val format: String, // "PKCS12" or "JKS"
    val defaultAlias: String,
    val keyAlgorithm: String,
    val subjectDn: String,
    val sha256Fingerprint: String,
    val validFromMillis: Long,
    val validUntilMillis: Long,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "operation_logs")
data class OperationLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String, // "SIGN", "VERIFY", "EDIT_REBUILD", "CREATE_KEYSTORE", "BACKUP_EXPORT", "BACKUP_IMPORT", "STANDALONE_EDIT"
    val targetFileName: String,
    val keystoreName: String = "",
    val alias: String = "",
    val schemesSummary: String = "",
    val status: String, // "SUCCESS", "WARNING", "FAILED"
    val message: String,
    val outputSha256: String = "",
    val timestampMillis: Long = System.currentTimeMillis()
)
