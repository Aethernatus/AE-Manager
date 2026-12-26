package com.example.core.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.bouncycastle.util.encoders.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class RemoteProtocol(val label: String, val defaultPort: Int) {
    FTP("FTP", 21),
    FTPS("FTPS (TLS)", 21),
    SFTP("SFTP (SSH)", 22),
    SMB("SMB2/3 (LAN)", 445),
    WEBDAV("WebDAV", 443)
}

data class RemoteProfile(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val protocol: RemoteProtocol,
    val host: String,
    val port: Int = protocol.defaultPort,
    val basePath: String = "/",
    val username: String = "",
    val encryptedPassword: String = "",
    val useHttps: Boolean = true,
    val passiveMode: Boolean = true,
    val smbShare: String = "",
    val smbDomain: String = ""
) {
    fun displayEndpoint(): String = when (protocol) {
        RemoteProtocol.SMB -> "smb://$host/$smbShare$basePath"
        RemoteProtocol.WEBDAV -> "${if (useHttps) "https" else "http"}://$host:$port$basePath"
        else -> "${protocol.name.lowercase()}://$host:$port$basePath"
    }
}

/**
 * Stores remote server profiles with passwords encrypted via AndroidKeyStore AES-256-GCM.
 * Never persists plaintext passwords to SharedPreferences or backup files.
 */
class RemoteProfileStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadProfiles(): List<RemoteProfile> {
        val raw = prefs.getString(KEY_PROFILES, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line -> parseLine(line) }
            .toList()
    }

    fun saveProfile(profile: RemoteProfile, newPlainPassword: String?) {
        val current = loadProfiles().toMutableList()
        val encPass = when {
            newPlainPassword == null -> current.firstOrNull { it.id == profile.id }?.encryptedPassword ?: profile.encryptedPassword
            newPlainPassword.isEmpty() -> ""
            else -> runCatching { encryptPassword(newPlainPassword) }.getOrDefault("")
        }
        val stored = profile.copy(encryptedPassword = encPass)
        val idx = current.indexOfFirst { it.id == stored.id }
        if (idx >= 0) current[idx] = stored else current.add(stored)
        persistList(current)
    }

    fun deleteProfile(id: String) {
        persistList(loadProfiles().filterNot { it.id == id })
    }

    fun decryptProfilePassword(profile: RemoteProfile): String {
        if (profile.encryptedPassword.isEmpty()) return ""
        return runCatching { decryptPassword(profile.encryptedPassword) }.getOrDefault("")
    }

    fun getProfileById(id: String): RemoteProfile? = loadProfiles().firstOrNull { it.id == id }

    private fun persistList(items: List<RemoteProfile>) {
        val encoded = items.joinToString("\n") { p ->
            listOf(
                esc(p.id),
                esc(p.label),
                p.protocol.name,
                esc(p.host),
                p.port.toString(),
                esc(p.basePath),
                esc(p.username),
                esc(p.encryptedPassword),
                if (p.useHttps) "1" else "0",
                if (p.passiveMode) "1" else "0",
                esc(p.smbShare),
                esc(p.smbDomain)
            ).joinToString("\t")
        }
        prefs.edit().putString(KEY_PROFILES, encoded).apply()
    }

    private fun parseLine(line: String): RemoteProfile? {
        val parts = splitEsc(line)
        if (parts.size < 12) return null
        val proto = RemoteProtocol.entries.firstOrNull { it.name == parts[2] } ?: return null
        return RemoteProfile(
            id = parts[0],
            label = parts[1],
            protocol = proto,
            host = parts[3],
            port = parts[4].toIntOrNull() ?: proto.defaultPort,
            basePath = parts[5].ifBlank { "/" },
            username = parts[6],
            encryptedPassword = parts[7],
            useHttps = parts[8] == "1",
            passiveMode = parts[9] == "1",
            smbShare = parts[10],
            smbDomain = parts[11]
        )
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encryptPassword(plaintext: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val out = ByteArray(1 + iv.size + ct.size)
        out[0] = iv.size.toByte()
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(ct, 0, out, 1 + iv.size, ct.size)
        return Base64.toBase64String(out)
    }

    private fun decryptPassword(encoded: String): String {
        val combined = Base64.decode(encoded)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ct = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun splitEsc(line: String): List<String> {
        val out = ArrayList<String>(12)
        val sb = StringBuilder()
        var escaping = false
        for (ch in line) {
            if (escaping) {
                when (ch) {
                    '\\' -> sb.append('\\')
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    else -> sb.append(ch)
                }
                escaping = false
            } else if (ch == '\\') {
                escaping = true
            } else if (ch == '\t') {
                out.add(sb.toString())
                sb.setLength(0)
            } else {
                sb.append(ch)
            }
        }
        out.add(sb.toString())
        return out
    }

    companion object {
        private const val PREFS_NAME = "ae_remote_profiles_prefs"
        private const val KEY_PROFILES = "profiles_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "ae_manager_remote_cred_aes"
    }
}
