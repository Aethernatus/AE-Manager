package com.example.core.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.bouncycastle.util.encoders.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SigningPreset(
    val lastKeystoreId: Long = -1L,
    val quickDebugKeystoreId: Long = -1L,
    val enableV1: Boolean = true,
    val enableV2: Boolean = true,
    val enableV3: Boolean = true,
    val enableV4: Boolean = false,
    val alignSoPage16Kb: Boolean = true
) {
    fun toSigningOptions(): SigningOptions = SigningOptions(
        enableV1 = enableV1,
        enableV2 = enableV2,
        enableV3 = enableV3,
        enableV4 = enableV4,
        alignSoPage16Kb = alignSoPage16Kb
    )
}

/**
 * Remembers the user's signing preset (schemes, alignment, last selected keystore)
 * and securely stores the randomly generated password for the built-in zero-config
 * "Quick Debug" keystore inside AndroidKeyStore (AES-256-GCM, zero hardcoded secrets).
 */
class QuickSignPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadPreset(): SigningPreset {
        return SigningPreset(
            lastKeystoreId = prefs.getLong(KEY_LAST_KS_ID, -1L),
            quickDebugKeystoreId = prefs.getLong(KEY_QUICK_KS_ID, -1L),
            enableV1 = prefs.getBoolean(KEY_V1, true),
            enableV2 = prefs.getBoolean(KEY_V2, true),
            enableV3 = prefs.getBoolean(KEY_V3, true),
            enableV4 = prefs.getBoolean(KEY_V4, false),
            alignSoPage16Kb = prefs.getBoolean(KEY_ALIGN_16K, true)
        )
    }

    fun saveSigningOptions(options: SigningOptions) {
        prefs.edit()
            .putBoolean(KEY_V1, options.enableV1)
            .putBoolean(KEY_V2, options.enableV2)
            .putBoolean(KEY_V3, options.enableV3)
            .putBoolean(KEY_V4, options.enableV4)
            .putBoolean(KEY_ALIGN_16K, options.alignSoPage16Kb)
            .apply()
    }

    fun saveLastKeystoreId(id: Long) {
        prefs.edit().putLong(KEY_LAST_KS_ID, id).apply()
    }

    fun saveQuickDebugKeystore(id: Long, password: CharArray) {
        val encrypted = encryptWithAndroidKeyStore(String(password).toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putLong(KEY_QUICK_KS_ID, id)
            .putString(KEY_QUICK_PASS_ENC, encrypted)
            .apply()
    }

    fun readQuickDebugPassword(): CharArray? {
        val enc = prefs.getString(KEY_QUICK_PASS_ENC, null) ?: return null
        return runCatching {
            val raw = decryptWithAndroidKeyStore(enc)
            String(raw, Charsets.UTF_8).toCharArray()
        }.getOrNull()
    }

    fun clearQuickDebugKeystore() {
        prefs.edit()
            .remove(KEY_QUICK_KS_ID)
            .remove(KEY_QUICK_PASS_ENC)
            .apply()
    }

    fun loadThemeModeName(): String = prefs.getString(KEY_THEME_MODE, "SYSTEM") ?: "SYSTEM"

    fun saveThemeModeName(name: String) {
        prefs.edit().putString(KEY_THEME_MODE, name).apply()
    }

    fun loadDualPaneEnabled(defaultValue: Boolean = true): Boolean =
        prefs.getBoolean(KEY_DUAL_PANE, defaultValue)

    fun saveDualPaneEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DUAL_PANE, enabled).apply()
    }

    fun loadBookmarks(): List<Pair<String, String>> {
        val raw = prefs.getString(KEY_BOOKMARKS, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .mapNotNull { line ->
                val sep = line.indexOf('\t')
                if (sep <= 0) null else line.substring(0, sep) to line.substring(sep + 1)
            }
            .toList()
    }

    fun saveBookmarks(items: List<Pair<String, String>>) {
        val encoded = items.joinToString("\n") { (label, target) ->
            "${label.replace('\t', ' ').replace('\n', ' ')}\t${target.replace('\n', ' ')}"
        }
        prefs.edit().putString(KEY_BOOKMARKS, encoded).apply()
    }

    fun loadRecycleBinEnabled(defaultValue: Boolean = true): Boolean {
        return prefs.getBoolean(KEY_RECYCLE_BIN, defaultValue)
    }

    fun saveRecycleBinEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RECYCLE_BIN, enabled).apply()
    }

    fun loadShowHiddenFiles(defaultValue: Boolean = false): Boolean =
        prefs.getBoolean(KEY_SHOW_HIDDEN, defaultValue)

    fun saveShowHiddenFiles(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_HIDDEN, show).apply()
    }

    fun loadViewMode(defaultValue: String = "LIST"): String =
        prefs.getString(KEY_VIEW_MODE, defaultValue) ?: defaultValue

    fun saveViewMode(mode: String) {
        prefs.edit().putString(KEY_VIEW_MODE, if (mode == "GRID") "GRID" else "LIST").apply()
    }

    fun loadRecentFolders(): List<String> {
        val raw = prefs.getString(KEY_RECENT_FOLDERS, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(15).toList()
    }

    fun saveRecentFolders(paths: List<String>) {
        prefs.edit().putString(KEY_RECENT_FOLDERS, paths.distinct().take(15).joinToString("\n")).apply()
    }

    fun pushRecentFolder(path: String) {
        if (path.isBlank()) return
        val updated = listOf(path) + loadRecentFolders().filterNot { it == path }
        saveRecentFolders(updated.take(15))
    }

    fun loadOpenWithAssociations(): Map<String, String> {
        val raw = prefs.getString(KEY_OPEN_WITH_ASSOC, "") ?: ""
        if (raw.isBlank()) return emptyMap()
        val map = linkedMapOf<String, String>()
        raw.lineSequence().forEach { line ->
            val sep = line.indexOf('\t')
            if (sep > 0) {
                map[line.substring(0, sep)] = line.substring(sep + 1)
            }
        }
        return map
    }

    fun saveOpenWithAssociations(map: Map<String, String>) {
        val encoded = map.entries.joinToString("\n") { (ext, target) ->
            "${ext.lowercase().trim()}\t${target.trim()}"
        }
        prefs.edit().putString(KEY_OPEN_WITH_ASSOC, encoded).apply()
    }

    fun setOpenWithAssociation(ext: String, target: String) {
        val cleanExt = ext.lowercase().trim()
        if (cleanExt.isEmpty()) return
        val map = loadOpenWithAssociations().toMutableMap()
        map[cleanExt] = target
        saveOpenWithAssociations(map)
    }

    fun removeOpenWithAssociation(ext: String) {
        val map = loadOpenWithAssociations().toMutableMap()
        map.remove(ext.lowercase().trim())
        saveOpenWithAssociations(map)
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encryptWithAndroidKeyStore(plaintext: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext)
        val combined = ByteArray(1 + iv.size + ct.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ct, 0, combined, 1 + iv.size, ct.size)
        return Base64.toBase64String(combined)
    }

    private fun decryptWithAndroidKeyStore(encoded: String): ByteArray {
        val combined = Base64.decode(encoded)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ct = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ct)
    }

    companion object {
        private const val PREFS_NAME = "keyforge_quick_sign_prefs"
        private const val KEY_LAST_KS_ID = "last_keystore_id"
        private const val KEY_QUICK_KS_ID = "quick_debug_ks_id"
        private const val KEY_QUICK_PASS_ENC = "quick_debug_pass_enc"
        private const val KEY_V1 = "scheme_v1"
        private const val KEY_V2 = "scheme_v2"
        private const val KEY_V3 = "scheme_v3"
        private const val KEY_V4 = "scheme_v4"
        private const val KEY_ALIGN_16K = "align_so_16k"
        private const val KEY_THEME_MODE = "app_theme_mode"
        private const val KEY_DUAL_PANE = "dual_pane_enabled"
        private const val KEY_BOOKMARKS = "file_manager_bookmarks"
        private const val KEY_RECYCLE_BIN = "recycle_bin_enabled"
        private const val KEY_SHOW_HIDDEN = "show_hidden_files"
        private const val KEY_VIEW_MODE = "file_view_mode"
        private const val KEY_RECENT_FOLDERS = "recent_folders"
        private const val KEY_OPEN_WITH_ASSOC = "open_with_associations"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "keyforge_quick_debug_master_aes"

        fun generateRandomPassword(length: Int = 24): CharArray {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#\$%^&*_-+"
            val rng = SecureRandom()
            return CharArray(length) { alphabet[rng.nextInt(alphabet.length)] }
        }
    }
}
