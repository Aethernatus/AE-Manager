package com.example.core.crypto

import org.bouncycastle.util.encoders.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.SecureRandom

import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class BackupKeystoreEntry(
    val displayName: String,
    val fileName: String,
    val format: String,
    val defaultAlias: String,
    val keyAlgorithm: String,
    val subjectDn: String,
    val sha256Fingerprint: String,
    val validFromMillis: Long,
    val validUntilMillis: Long,
    val keystoreBytes: ByteArray
)

data class BackupPayload(
    val exportedAtMillis: Long,
    val keystores: List<BackupKeystoreEntry>
)

/**
 * Encrypts and decrypts `.kfbak` backup bundles using PBKDF2WithHmacSHA256
 * (100,000 iterations, 16-byte random salt) + AES-256-GCM (12-byte random IV, 128-bit tag).
 */
object BackupCryptoManager {

    private val MAGIC = "KFBAK1\n".toByteArray(Charsets.US_ASCII)
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 100_000
    private const val KEY_BITS = 256

    fun encryptBackup(payload: BackupPayload, password: CharArray): ByteArray {
        require(password.size >= 6) { "Kata sandi cadangan minimal 6 karakter." }

        val jsonRoot = JSONObject().apply {
            put("version", 1)
            put("exportedAtMillis", payload.exportedAtMillis)
            val arr = JSONArray()
            for (ks in payload.keystores) {
                arr.put(JSONObject().apply {
                    put("displayName", ks.displayName)
                    put("fileName", ks.fileName)
                    put("format", ks.format)
                    put("defaultAlias", ks.defaultAlias)
                    put("keyAlgorithm", ks.keyAlgorithm)
                    put("subjectDn", ks.subjectDn)
                    put("sha256Fingerprint", ks.sha256Fingerprint)
                    put("validFromMillis", ks.validFromMillis)
                    put("validUntilMillis", ks.validUntilMillis)
                    put("dataBase64", Base64.toBase64String(ks.keystoreBytes))
                })
            }
            put("keystores", arr)
        }

        val plaintext = jsonRoot.toString().toByteArray(Charsets.UTF_8)
        val rng = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { rng.nextBytes(it) }
        val key = deriveAesKey(password, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(MAGIC)
        val ciphertext = cipher.doFinal(plaintext)

        val out = ByteArrayOutputStream(MAGIC.size + SALT_LEN + IV_LEN + ciphertext.size)
        out.write(MAGIC)
        out.write(salt)
        out.write(iv)
        out.write(ciphertext)
        return out.toByteArray()
    }

    fun decryptBackup(encryptedBytes: ByteArray, password: CharArray): BackupPayload {
        if (encryptedBytes.size < MAGIC.size + SALT_LEN + IV_LEN + 16) {
            throw IOException("File cadangan .kfbak terlalu kecil atau rusak.")
        }
        val header = encryptedBytes.copyOfRange(0, MAGIC.size)
        if (!header.contentEquals(MAGIC)) {
            throw IOException("Format file cadangan bukan .kfbak yang valid.")
        }

        var idx = MAGIC.size
        val salt = encryptedBytes.copyOfRange(idx, idx + SALT_LEN)
        idx += SALT_LEN
        val iv = encryptedBytes.copyOfRange(idx, idx + IV_LEN)
        idx += IV_LEN
        val ciphertext = encryptedBytes.copyOfRange(idx, encryptedBytes.size)

        val key = deriveAesKey(password, salt)
        val plaintext = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(MAGIC)
            cipher.doFinal(ciphertext)
        } catch (e: Exception) {
            throw SecurityException("Kata sandi cadangan salah atau file telah dimodifikasi.", e)
        }

        val jsonRoot = JSONObject(String(plaintext, Charsets.UTF_8))
        val arr = jsonRoot.optJSONArray("keystores") ?: JSONArray()
        val entries = ArrayList<BackupKeystoreEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            entries.add(
                BackupKeystoreEntry(
                    displayName = obj.getString("displayName"),
                    fileName = obj.getString("fileName"),
                    format = obj.getString("format"),
                    defaultAlias = obj.getString("defaultAlias"),
                    keyAlgorithm = obj.optString("keyAlgorithm", "RSA"),
                    subjectDn = obj.optString("subjectDn", ""),
                    sha256Fingerprint = obj.optString("sha256Fingerprint", ""),
                    validFromMillis = obj.optLong("validFromMillis", 0L),
                    validUntilMillis = obj.optLong("validUntilMillis", 0L),
                    keystoreBytes = Base64.decode(obj.getString("dataBase64"))
                )
            )
        }
        return BackupPayload(
            exportedAtMillis = jsonRoot.optLong("exportedAtMillis", System.currentTimeMillis()),
            keystores = entries
        )
    }

    private fun deriveAesKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, PBKDF2_ITERATIONS, KEY_BITS)
        return try {
            val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            SecretKeySpec(skf.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
