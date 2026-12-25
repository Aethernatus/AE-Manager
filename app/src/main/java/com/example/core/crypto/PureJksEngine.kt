package com.example.core.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.Locale

/**
 * Pure Kotlin implementation of the Oracle JKS (Java KeyStore v2) binary format.
 *
 * Android's ART runtime omits `sun.security.provider.JavaKeyStore`, so calling
 * `KeyStore.getInstance("JKS")` throws on stock devices. This class reads and
 * writes standard `.jks` v2 files directly using the official binary layout:
 * magic `0xFEEDFEED`, version 2, SHA-1 integrity digest ("Mighty Aphrodite"),
 * and Sun's JKS KeyProtector (SHA-1 XOR stream cipher inside EncryptedPrivateKeyInfo).
 */
object PureJksEngine {

    private const val MAGIC = 0xFEEDFEED.toInt()
    private const val VERSION_2 = 2
    private const val VERSION_1 = 1
    private const val TAG_PRIVATE_KEY = 1
    private const val TAG_TRUSTED_CERT = 2
    private const val SALT_LEN = 20
    private const val DIGEST_LEN = 20
    private const val WHITENING = "Mighty Aphrodite"

    // OID 1.3.6.1.4.1.42.2.17.1.1 (sun.security.provider.KeyProtector)
    private val KEY_PROTECTOR_OID_DER = byteArrayOf(
        0x06, 0x0A, 0x2B, 0x06, 0x01, 0x04, 0x01, 0x2A, 0x02, 0x11, 0x01, 0x01
    )

    data class JksPrivateKeyEntry(
        val alias: String,
        val creationDate: Date,
        val protectedKeyDer: ByteArray,
        val certChain: List<X509Certificate>
    )

    data class JksData(
        val privateKeys: Map<String, JksPrivateKeyEntry>,
        val trustedCerts: Map<String, X509Certificate>
    )

    fun isJksFormat(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val header = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        return header == MAGIC
    }

    fun load(input: InputStream, storePassword: CharArray): JksData {
        val md = createStoreDigest(storePassword)
        val dis = DataInputStream(DigestInputStream(input, md))
        val magic = dis.readInt()
        if (magic != MAGIC) {
            throw IOException("Format file JKS tidak valid (magic header tidak cocok).")
        }
        val version = dis.readInt()
        if (version != VERSION_1 && version != VERSION_2) {
            throw IOException("Versi JKS tidak didukung: $version")
        }

        val count = dis.readInt()
        if (count < 0 || count > 10_000) {
            throw IOException("Jumlah entri JKS tidak valid.")
        }

        val certFactory = CertificateFactory.getInstance("X.509")
        val privateKeys = LinkedHashMap<String, JksPrivateKeyEntry>()
        val trustedCerts = LinkedHashMap<String, X509Certificate>()

        for (i in 0 until count) {
            when (val tag = dis.readInt()) {
                TAG_PRIVATE_KEY -> {
                    val alias = dis.readUTF().lowercase(Locale.ROOT)
                    val date = Date(dis.readLong())
                    val keyLen = dis.readInt()
                    if (keyLen <= 0 || keyLen > 1_048_576) {
                        throw IOException("Ukuran kunci privat JKS tidak valid.")
                    }
                    val protectedKey = ByteArray(keyLen)
                    dis.readFully(protectedKey)

                    val chainCount = dis.readInt()
                    if (chainCount < 0 || chainCount > 64) {
                        throw IOException("Jumlah rantai sertifikat JKS tidak valid.")
                    }
                    val chain = ArrayList<X509Certificate>(chainCount)
                    for (c in 0 until chainCount) {
                        if (version == VERSION_2) {
                            dis.readUTF() // cert type, e.g. "X.509"
                        }
                        val certLen = dis.readInt()
                        if (certLen <= 0 || certLen > 1_048_576) {
                            throw IOException("Ukuran sertifikat JKS tidak valid.")
                        }
                        val certBytes = ByteArray(certLen)
                        dis.readFully(certBytes)
                        val cert = certFactory.generateCertificate(ByteArrayInputStream(certBytes))
                            as X509Certificate
                        chain.add(cert)
                    }
                    privateKeys[alias] = JksPrivateKeyEntry(alias, date, protectedKey, chain)
                }

                TAG_TRUSTED_CERT -> {
                    val alias = dis.readUTF().lowercase(Locale.ROOT)
                    dis.readLong() // creation timestamp
                    if (version == VERSION_2) {
                        dis.readUTF()
                    }
                    val certLen = dis.readInt()
                    if (certLen <= 0 || certLen > 1_048_576) {
                        throw IOException("Ukuran sertifikat tepercaya JKS tidak valid.")
                    }
                    val certBytes = ByteArray(certLen)
                    dis.readFully(certBytes)
                    val cert = certFactory.generateCertificate(ByteArrayInputStream(certBytes))
                        as X509Certificate
                    trustedCerts[alias] = cert
                }

                else -> throw IOException("Tag entri JKS tidak dikenal: $tag")
            }
        }

        val computedDigest = md.digest()
        val storedDigest = ByteArray(DIGEST_LEN)
        dis.readFully(storedDigest)
        if (!MessageDigest.isEqual(computedDigest, storedDigest)) {
            throw SecurityException("Kata sandi keystore JKS salah atau file rusak.")
        }

        return JksData(privateKeys, trustedCerts)
    }

    fun recoverPrivateKey(
        entry: JksPrivateKeyEntry,
        keyPassword: CharArray
    ): PrivateKey {
        val protectedPayload = extractEncryptedDataFromEpki(entry.protectedKeyDer)
        if (protectedPayload.size < SALT_LEN + DIGEST_LEN) {
            throw IOException("Data kunci privat JKS terpotong atau rusak.")
        }
        val salt = protectedPayload.copyOfRange(0, SALT_LEN)
        val encrKeyLen = protectedPayload.size - SALT_LEN - DIGEST_LEN
        val encrKey = protectedPayload.copyOfRange(SALT_LEN, SALT_LEN + encrKeyLen)
        val expectedDigest = protectedPayload.copyOfRange(SALT_LEN + encrKeyLen, protectedPayload.size)

        val passBytes = convertPasswordToBytes(keyPassword)
        val plainPkcs8 = ByteArray(encrKeyLen)
        try {
            val md = MessageDigest.getInstance("SHA-1")
            var digest = salt
            var offset = 0
            while (offset < encrKeyLen) {
                md.reset()
                md.update(passBytes)
                md.update(digest)
                digest = md.digest()
                val chunk = minOf(DIGEST_LEN, encrKeyLen - offset)
                for (i in 0 until chunk) {
                    plainPkcs8[offset + i] = (encrKey[offset + i].toInt() xor digest[i].toInt()).toByte()
                }
                offset += chunk
            }

            // Integrity check: SHA-1(passBytes || plainPkcs8)
            md.reset()
            md.update(passBytes)
            md.update(plainPkcs8)
            val actualDigest = md.digest()
            if (!MessageDigest.isEqual(actualDigest, expectedDigest)) {
                throw SecurityException("Kata sandi alias kunci '${entry.alias}' salah.")
            }

            val spec = PKCS8EncodedKeySpec(plainPkcs8)
            val keyAlg = entry.certChain.firstOrNull()?.publicKey?.algorithm
            val candidates = listOfNotNull(keyAlg, "RSA", "EC", "DSA").distinct()
            var lastError: Exception? = null
            for (alg in candidates) {
                try {
                    return KeyFactory.getInstance(alg).generatePrivate(spec)
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw IOException("Algoritma kunci privat tidak didukung: ${lastError?.message}", lastError)
        } finally {
            passBytes.fill(0)
            plainPkcs8.fill(0)
        }
    }

    fun writeSingleKeyStore(
        output: OutputStream,
        alias: String,
        privateKey: PrivateKey,
        certChain: List<X509Certificate>,
        storePassword: CharArray,
        keyPassword: CharArray
    ) {
        val protectedEpki = protectPrivateKey(privateKey.encoded, keyPassword)
        val md = createStoreDigest(storePassword)
        val dos = DataOutputStream(DigestOutputStream(output, md))

        dos.writeInt(MAGIC)
        dos.writeInt(VERSION_2)
        dos.writeInt(1) // single private key entry

        dos.writeInt(TAG_PRIVATE_KEY)
        dos.writeUTF(alias.lowercase(Locale.ROOT))
        dos.writeLong(System.currentTimeMillis())
        dos.writeInt(protectedEpki.size)
        dos.write(protectedEpki)

        dos.writeInt(certChain.size)
        for (cert in certChain) {
            val encoded = cert.encoded
            dos.writeUTF("X.509")
            dos.writeInt(encoded.size)
            dos.write(encoded)
        }

        val digest = md.digest()
        dos.write(digest)
        dos.flush()
    }

    private fun protectPrivateKey(plainPkcs8: ByteArray, keyPassword: CharArray): ByteArray {
        val passBytes = convertPasswordToBytes(keyPassword)
        val salt = ByteArray(SALT_LEN)
        SecureRandom().nextBytes(salt)

        try {
            val md = MessageDigest.getInstance("SHA-1")
            val encrKey = ByteArray(plainPkcs8.size)
            var digest = salt
            var offset = 0
            while (offset < plainPkcs8.size) {
                md.reset()
                md.update(passBytes)
                md.update(digest)
                digest = md.digest()
                val chunk = minOf(DIGEST_LEN, plainPkcs8.size - offset)
                for (i in 0 until chunk) {
                    encrKey[offset + i] = (plainPkcs8[offset + i].toInt() xor digest[i].toInt()).toByte()
                }
                offset += chunk
            }

            md.reset()
            md.update(passBytes)
            md.update(plainPkcs8)
            val integrityDigest = md.digest()

            val payload = ByteArrayOutputStream(SALT_LEN + encrKey.size + DIGEST_LEN)
            payload.write(salt)
            payload.write(encrKey)
            payload.write(integrityDigest)
            return wrapInEpkiDer(payload.toByteArray())
        } finally {
            passBytes.fill(0)
        }
    }

    /**
     * Wraps protected payload into ASN.1 DER EncryptedPrivateKeyInfo:
     * SEQUENCE {
     *   SEQUENCE { OID 1.3.6.1.4.1.42.2.17.1.1, NULL }
     *   OCTET STRING payload
     * }
     */
    private fun wrapInEpkiDer(payload: ByteArray): ByteArray {
        val algIdContent = ByteArrayOutputStream()
        algIdContent.write(KEY_PROTECTOR_OID_DER)
        algIdContent.write(byteArrayOf(0x05, 0x00)) // ASN.1 NULL
        val algIdSeq = derTlv(0x30, algIdContent.toByteArray())
        val octetStr = derTlv(0x04, payload)

        val outer = ByteArrayOutputStream()
        outer.write(algIdSeq)
        outer.write(octetStr)
        return derTlv(0x30, outer.toByteArray())
    }

    private fun extractEncryptedDataFromEpki(epkiDer: ByteArray): ByteArray {
        // Parse SEQUENCE { AlgorithmIdentifier, OCTET STRING }
        var idx = 0
        if (idx >= epkiDer.size || epkiDer[idx].toInt() and 0xFF != 0x30) {
            throw IOException("Struktur EncryptedPrivateKeyInfo JKS tidak valid.")
        }
        idx++
        val outerLen = readDerLength(epkiDer, idx)
        idx = outerLen.nextIndex

        // Skip AlgorithmIdentifier SEQUENCE
        if (idx >= epkiDer.size || epkiDer[idx].toInt() and 0xFF != 0x30) {
            throw IOException("AlgorithmIdentifier JKS tidak ditemukan.")
        }
        idx++
        val algLen = readDerLength(epkiDer, idx)
        idx = algLen.nextIndex + algLen.length

        // Read OCTET STRING
        if (idx >= epkiDer.size || epkiDer[idx].toInt() and 0xFF != 0x04) {
            throw IOException("Data OCTET STRING kunci JKS tidak ditemukan.")
        }
        idx++
        val dataLen = readDerLength(epkiDer, idx)
        val start = dataLen.nextIndex
        val end = start + dataLen.length
        if (end > epkiDer.size) {
            throw IOException("Panjang kunci JKS melebihi batas buffer.")
        }
        return epkiDer.copyOfRange(start, end)
    }

    private data class DerLen(val length: Int, val nextIndex: Int)

    private fun readDerLength(bytes: ByteArray, startIdx: Int): DerLen {
        var idx = startIdx
        val first = bytes[idx++].toInt() and 0xFF
        if (first and 0x80 == 0) {
            return DerLen(first, idx)
        }
        val numBytes = first and 0x7F
        if (numBytes == 0 || numBytes > 4 || idx + numBytes > bytes.size) {
            throw IOException("Panjang DER tidak valid.")
        }
        var len = 0
        repeat(numBytes) {
            len = (len shl 8) or (bytes[idx++].toInt() and 0xFF)
        }
        return DerLen(len, idx)
    }

    private fun derTlv(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        when {
            len < 0x80 -> out.write(len)
            len < 0x100 -> {
                out.write(0x81)
                out.write(len)
            }
            len < 0x10000 -> {
                out.write(0x82)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write((len shr 16) and 0xFF)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun createStoreDigest(password: CharArray): MessageDigest {
        val md = MessageDigest.getInstance("SHA-1")
        val passBytes = convertPasswordToBytes(password)
        try {
            md.update(passBytes)
            md.update(WHITENING.toByteArray(Charsets.UTF_8))
        } finally {
            passBytes.fill(0)
        }
        return md
    }

    private fun convertPasswordToBytes(password: CharArray): ByteArray {
        // JKS encodes password characters as big-endian UTF-16 bytes
        val out = ByteArray(password.size * 2)
        for (i in password.indices) {
            val c = password[i].code
            out[i * 2] = (c shr 8).toByte()
            out[i * 2 + 1] = (c and 0xFF).toByte()
        }
        return out
    }
}
