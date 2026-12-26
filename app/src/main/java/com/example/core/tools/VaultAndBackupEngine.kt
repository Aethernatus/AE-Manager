package com.example.core.tools

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class VaultItem(
    val id: String,
    val originalName: String,
    val originalSize: Long,
    val encryptedFileName: String,
    val usesPin: Boolean,
    val addedAtMillis: Long
)

/**
 * AES-256-GCM Encrypted Vault backed by Android Keystore (default)
 * or an optional user-supplied PIN via PBKDF2-HMAC-SHA256.
 * Stores vault metadata in an escaped TSV index (no org.json dependency).
 */
object VaultAndBackupEngine {

    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "ae_manager_vault_key_v1"
    private const val GCM_TAG_BITS = 128
    private const val IV_LEN = 12
    private const val SALT_LEN = 16
    private const val PBKDF2_ITERATIONS = 100_000
    private const val MAGIC_KS = "AEVK1"
    private const val MAGIC_PIN = "AEVP1"

    private fun vaultDir(context: Context): File =
        File(context.filesDir, "ae_vault").apply { mkdirs() }

    private fun indexFile(context: Context): File =
        File(vaultDir(context), "index.tsv")

    private fun getOrCreateKeystoreKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        keyGen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return keyGen.generateKey()
    }

    private fun derivePinKey(pin: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    fun listItems(context: Context): List<VaultItem> {
        val idx = indexFile(context)
        if (!idx.isFile) return emptyList()
        return idx.readLines(StandardCharsets.UTF_8)
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 6) return@mapNotNull null
                val item = VaultItem(
                    id = unescape(parts[0]),
                    originalName = unescape(parts[1]),
                    originalSize = parts[2].toLongOrNull() ?: 0L,
                    encryptedFileName = unescape(parts[3]),
                    usesPin = parts[4] == "1",
                    addedAtMillis = parts[5].toLongOrNull() ?: 0L
                )
                if (File(vaultDir(context), item.encryptedFileName).isFile) item else null
            }
            .sortedByDescending { it.addedAtMillis }
    }

    private fun saveItems(context: Context, items: List<VaultItem>) {
        val idx = indexFile(context)
        val content = items.joinToString("\n") {
            listOf(
                escape(it.id),
                escape(it.originalName),
                it.originalSize.toString(),
                escape(it.encryptedFileName),
                if (it.usesPin) "1" else "0",
                it.addedAtMillis.toString()
            ).joinToString("\t")
        }
        idx.writeText(content, StandardCharsets.UTF_8)
    }

    fun encryptIntoVault(
        context: Context,
        sourceFile: File,
        optionalPin: String? = null,
        deleteOriginal: Boolean = false
    ): Result<VaultItem> = runCatching {
        require(sourceFile.isFile) { "Hanya file yang dapat dimasukkan ke Brankas" }
        val id = UUID.randomUUID().toString()
        val encName = "$id.aev"
        val outFile = File(vaultDir(context), encName)
        val plainBytes = FileInputStream(sourceFile).use { it.readBytes() }
        val usesPin = !optionalPin.isNullOrBlank()

        if (usesPin) {
            val salt = ByteArray(SALT_LEN).also { SecureRandom().nextBytes(it) }
            val iv = ByteArray(IV_LEN).also { SecureRandom().nextBytes(it) }
            val key = derivePinKey(optionalPin!!, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val encrypted = cipher.doFinal(plainBytes)
            FileOutputStream(outFile).use { out ->
                out.write(MAGIC_PIN.toByteArray(StandardCharsets.US_ASCII))
                out.write(salt)
                out.write(iv)
                out.write(encrypted)
            }
        } else {
            val key = getOrCreateKeystoreKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainBytes)
            FileOutputStream(outFile).use { out ->
                out.write(MAGIC_KS.toByteArray(StandardCharsets.US_ASCII))
                out.write(iv.size)
                out.write(iv)
                out.write(encrypted)
            }
        }

        val item = VaultItem(
            id = id,
            originalName = sourceFile.name,
            originalSize = sourceFile.length(),
            encryptedFileName = encName,
            usesPin = usesPin,
            addedAtMillis = System.currentTimeMillis()
        )
        saveItems(context, listItems(context) + item)
        if (deleteOriginal) {
            sourceFile.delete()
        }
        item
    }

    fun decryptFromVault(
        context: Context,
        item: VaultItem,
        outputDir: File,
        pin: String? = null
    ): Result<File> = runCatching {
        val encFile = File(vaultDir(context), item.encryptedFileName)
        require(encFile.isFile) { "File terenkripsi tidak ditemukan" }
        val raw = FileInputStream(encFile).use { it.readBytes() }
        require(raw.size > 20) { "Format brankas tidak valid" }
        val magic = String(raw, 0, 5, StandardCharsets.US_ASCII)

        val plainBytes = when (magic) {
            MAGIC_PIN -> {
                require(!pin.isNullOrBlank()) { "PIN diperlukan untuk membuka file ini" }
                val salt = raw.copyOfRange(5, 5 + SALT_LEN)
                val iv = raw.copyOfRange(5 + SALT_LEN, 5 + SALT_LEN + IV_LEN)
                val cipherText = raw.copyOfRange(5 + SALT_LEN + IV_LEN, raw.size)
                val key = derivePinKey(pin, salt)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.doFinal(cipherText)
            }

            MAGIC_KS -> {
                val ivLen = raw[5].toInt() and 0xFF
                val iv = raw.copyOfRange(6, 6 + ivLen)
                val cipherText = raw.copyOfRange(6 + ivLen, raw.size)
                val key = getOrCreateKeystoreKey()
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.doFinal(cipherText)
            }

            else -> error("Header brankas tidak dikenali")
        }

        outputDir.mkdirs()
        var target = File(outputDir, item.originalName)
        if (target.exists()) {
            val base = item.originalName.substringBeforeLast('.', item.originalName)
            val ext = item.originalName.substringAfterLast('.', "")
            val suffix = if (ext.isNotEmpty()) ".$ext" else ""
            target = File(outputDir, "${base}_restored$suffix")
        }
        FileOutputStream(target).use { it.write(plainBytes) }
        target
    }

    fun deleteVaultItem(context: Context, item: VaultItem) {
        File(vaultDir(context), item.encryptedFileName).delete()
        saveItems(context, listItems(context).filterNot { it.id == item.id })
    }

    // ---- Pure-Kotlin JSON Settings Backup / Restore (no passwords stored) ----

    data class SettingsBackupPayload(
        val app: String = "AE Manager",
        val version: Int = 1,
        val showHiddenFiles: Boolean = false,
        val viewMode: String = "LIST",
        val bookmarks: List<Pair<String, String>> = emptyList(),
        val openWithAssociations: Map<String, String> = emptyMap(),
        val recentFolders: List<String> = emptyList()
    )

    fun encodeBackupJson(payload: SettingsBackupPayload): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"app\": ").append(jsonQuote(payload.app)).append(",\n")
        sb.append("  \"version\": ").append(payload.version).append(",\n")
        sb.append("  \"showHiddenFiles\": ").append(payload.showHiddenFiles).append(",\n")
        sb.append("  \"viewMode\": ").append(jsonQuote(payload.viewMode)).append(",\n")
        sb.append("  \"bookmarks\": [\n")
        payload.bookmarks.forEachIndexed { i, (label, path) ->
            val comma = if (i < payload.bookmarks.lastIndex) "," else ""
            sb.append("    {\"label\": ").append(jsonQuote(label))
                .append(", \"path\": ").append(jsonQuote(path)).append("}$comma\n")
        }
        sb.append("  ],\n")
        sb.append("  \"openWithAssociations\": {\n")
        val assocEntries = payload.openWithAssociations.entries.toList()
        assocEntries.forEachIndexed { i, (k, v) ->
            val comma = if (i < assocEntries.lastIndex) "," else ""
            sb.append("    ").append(jsonQuote(k)).append(": ").append(jsonQuote(v)).append("$comma\n")
        }
        sb.append("  },\n")
        sb.append("  \"recentFolders\": [\n")
        payload.recentFolders.forEachIndexed { i, path ->
            val comma = if (i < payload.recentFolders.lastIndex) "," else ""
            sb.append("    ").append(jsonQuote(path)).append("$comma\n")
        }
        sb.append("  ]\n")
        sb.append("}\n")
        return sb.toString()
    }

    fun decodeBackupJson(json: String): Result<SettingsBackupPayload> = runCatching {
        val showHidden = Regex("\"showHiddenFiles\"\\s*:\\s*(true|false)")
            .find(json)?.groupValues?.get(1)?.toBooleanStrictOrNull() ?: false
        val viewMode = Regex("\"viewMode\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"")
            .find(json)?.groupValues?.get(1)?.let(::jsonUnescape) ?: "LIST"

        val bookmarks = mutableListOf<Pair<String, String>>()
        val bmBlock = Regex("\"bookmarks\"\\s*:\\s*\\[(.*?)\\]", RegexOption.DOT_MATCHES_ALL)
            .find(json)?.groupValues?.get(1).orEmpty()
        Regex("\\{\\s*\"label\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"\\s*,\\s*\"path\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"\\s*\\}")
            .findAll(bmBlock).forEach { m ->
                bookmarks.add(jsonUnescape(m.groupValues[1]) to jsonUnescape(m.groupValues[2]))
            }

        val associations = linkedMapOf<String, String>()
        val assocBlock = Regex("\"openWithAssociations\"\\s*:\\s*\\{(.*?)\\}", RegexOption.DOT_MATCHES_ALL)
            .find(json)?.groupValues?.get(1).orEmpty()
        Regex("\"((?:\\\\.|[^\"])*)\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"")
            .findAll(assocBlock).forEach { m ->
                associations[jsonUnescape(m.groupValues[1])] = jsonUnescape(m.groupValues[2])
            }

        val recent = mutableListOf<String>()
        val recBlock = Regex("\"recentFolders\"\\s*:\\s*\\[(.*?)\\]", RegexOption.DOT_MATCHES_ALL)
            .find(json)?.groupValues?.get(1).orEmpty()
        Regex("\"((?:\\\\.|[^\"])*)\"").findAll(recBlock).forEach { m ->
            recent.add(jsonUnescape(m.groupValues[1]))
        }

        SettingsBackupPayload(
            showHiddenFiles = showHidden,
            viewMode = if (viewMode == "GRID") "GRID" else "LIST",
            bookmarks = bookmarks,
            openWithAssociations = associations,
            recentFolders = recent
        )
    }

    private fun jsonQuote(s: String): String = buildString {
        append('"')
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
        append('"')
    }

    private fun jsonUnescape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> append('\\')
                    '"' -> append('"')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    else -> append(s[i + 1])
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }

    private fun escape(s: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray(StandardCharsets.UTF_8))

    private fun unescape(s: String): String =
        String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8)
}
