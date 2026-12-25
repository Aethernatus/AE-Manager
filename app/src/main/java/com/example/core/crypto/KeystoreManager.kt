package com.example.core.crypto

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class KeystoreFormat(val extension: String, val label: String) {
    PKCS12("p12", "PKCS12"),
    JKS("jks", "JKS")
}

enum class KeyAlgorithmOption(val label: String, val keyAlg: String, val keySize: Int, val sigAlg: String) {
    RSA_2048("RSA 2048", "RSA", 2048, "SHA256withRSA"),
    RSA_4096("RSA 4096", "RSA", 4096, "SHA256withRSA"),
    EC_P256("ECDSA P-256", "EC", 256, "SHA256withECDSA")
}

data class KeystoreGenerationRequest(
    val displayName: String,
    val format: KeystoreFormat,
    val alias: String,
    val storePassword: CharArray,
    val keyPassword: CharArray,
    val algorithm: KeyAlgorithmOption,
    val validityYears: Int,
    val commonName: String,
    val orgUnit: String = "",
    val organization: String = "",
    val locality: String = "",
    val state: String = "",
    val country: String = "ID"
)

data class GeneratedKeystoreResult(
    val bytes: ByteArray,
    val fileName: String,
    val format: KeystoreFormat,
    val alias: String,
    val subjectDn: String,
    val sha256Fingerprint: String,
    val validFromMillis: Long,
    val validUntilMillis: Long,
    val keyAlgorithmLabel: String
)

data class LoadedKeyMaterial(
    val privateKey: PrivateKey,
    val certificates: List<X509Certificate>,
    val alias: String,
    val format: KeystoreFormat
)

data class KeystoreInspectionResult(
    val format: KeystoreFormat,
    val aliases: List<String>,
    val aliasCertificates: Map<String, CertificateSummary>
)

data class CertificateSummary(
    val subjectDn: String,
    val issuerDn: String,
    val serialHex: String,
    val algorithm: String,
    val validFromMillis: Long,
    val validUntilMillis: Long,
    val md5Fingerprint: String,
    val sha1Fingerprint: String,
    val sha256Fingerprint: String
)

object KeystoreManager {

    private val bcProvider: BouncyCastleProvider by lazy {
        val existing = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME)
        if (existing is BouncyCastleProvider) {
            existing
        } else {
            BouncyCastleProvider().also { provider ->
                if (existing != null) {
                    Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
                }
                Security.addProvider(provider)
            }
        }
    }

    fun generateKeystore(request: KeystoreGenerationRequest): GeneratedKeystoreResult {
        val cleanAlias = request.alias.trim().lowercase(Locale.ROOT)
        require(cleanAlias.isNotEmpty()) { "Alias kunci tidak boleh kosong." }
        require(request.storePassword.size >= 6) { "Kata sandi keystore minimal 6 karakter." }
        require(request.keyPassword.size >= 6) { "Kata sandi kunci minimal 6 karakter." }
        require(request.validityYears in 1..100) { "Masa berlaku harus antara 1 hingga 100 tahun." }
        require(request.commonName.isNotBlank()) { "Common Name (CN) tidak boleh kosong." }

        val keyPair = when (request.algorithm) {
            KeyAlgorithmOption.RSA_2048, KeyAlgorithmOption.RSA_4096 -> {
                KeyPairGenerator.getInstance("RSA").apply {
                    initialize(request.algorithm.keySize, SecureRandom())
                }.generateKeyPair()
            }
            KeyAlgorithmOption.EC_P256 -> {
                KeyPairGenerator.getInstance("EC").apply {
                    initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
                }.generateKeyPair()
            }
        }

        val dnBuilder = X500NameBuilder(BCStyle.INSTANCE)
        dnBuilder.addRDN(BCStyle.CN, request.commonName.trim())
        if (request.orgUnit.isNotBlank()) dnBuilder.addRDN(BCStyle.OU, request.orgUnit.trim())
        if (request.organization.isNotBlank()) dnBuilder.addRDN(BCStyle.O, request.organization.trim())
        if (request.locality.isNotBlank()) dnBuilder.addRDN(BCStyle.L, request.locality.trim())
        if (request.state.isNotBlank()) dnBuilder.addRDN(BCStyle.ST, request.state.trim())
        if (request.country.isNotBlank()) dnBuilder.addRDN(BCStyle.C, request.country.trim().uppercase(Locale.ROOT).take(2))
        val subject: X500Name = dnBuilder.build()

        val notBefore = Date(System.currentTimeMillis() - 60_000L)
        val cal = Calendar.getInstance().apply {
            time = notBefore
            add(Calendar.YEAR, request.validityYears)
        }
        val notAfter = cal.time
        val serial = BigInteger(128, SecureRandom()).abs().max(BigInteger.ONE)

        val certBuilder = JcaX509v3CertificateBuilder(
            subject,
            serial,
            notBefore,
            notAfter,
            subject,
            keyPair.public
        )
        val signer = JcaContentSignerBuilder(request.algorithm.sigAlg)
            .setProvider(bcProvider)
            .build(keyPair.private)
        val cert = JcaX509CertificateConverter()
            .setProvider(bcProvider)
            .getCertificate(certBuilder.build(signer))

        val output = ByteArrayOutputStream()
        when (request.format) {
            KeystoreFormat.PKCS12 -> {
                val ks = KeyStore.getInstance("PKCS12")
                ks.load(null, request.storePassword)
                ks.setKeyEntry(cleanAlias, keyPair.private, request.keyPassword, arrayOf(cert))
                ks.store(output, request.storePassword)
            }
            KeystoreFormat.JKS -> {
                PureJksEngine.writeSingleKeyStore(
                    output = output,
                    alias = cleanAlias,
                    privateKey = keyPair.private,
                    certChain = listOf(cert),
                    storePassword = request.storePassword,
                    keyPassword = request.keyPassword
                )
            }
        }

        val safeBase = request.displayName
            .trim()
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { cleanAlias }
            .removeSuffix(".jks")
            .removeSuffix(".p12")
            .removeSuffix(".pfx")

        return GeneratedKeystoreResult(
            bytes = output.toByteArray(),
            fileName = "$safeBase.${request.format.extension}",
            format = request.format,
            alias = cleanAlias,
            subjectDn = cert.subjectX500Principal.name,
            sha256Fingerprint = computeFingerprint(cert.encoded, "SHA-256"),
            validFromMillis = cert.notBefore.time,
            validUntilMillis = cert.notAfter.time,
            keyAlgorithmLabel = request.algorithm.label
        )
    }

    fun detectFormat(bytes: ByteArray): KeystoreFormat {
        return if (PureJksEngine.isJksFormat(bytes)) KeystoreFormat.JKS else KeystoreFormat.PKCS12
    }

    fun inspectKeystore(bytes: ByteArray, storePassword: CharArray): KeystoreInspectionResult {
        val format = detectFormat(bytes)
        return when (format) {
            KeystoreFormat.JKS -> {
                val jks = PureJksEngine.load(ByteArrayInputStream(bytes), storePassword)
                val aliases = jks.privateKeys.keys.toList()
                val certs = jks.privateKeys.mapValues { (_, entry) ->
                    entry.certChain.first().toSummary()
                }
                KeystoreInspectionResult(format, aliases, certs)
            }
            KeystoreFormat.PKCS12 -> {
                val ks = KeyStore.getInstance("PKCS12")
                try {
                    ks.load(ByteArrayInputStream(bytes), storePassword)
                } catch (e: Exception) {
                    throw SecurityException("Kata sandi keystore PKCS12 salah atau format tidak valid.", e)
                }
                val aliases = mutableListOf<String>()
                val certs = mutableMapOf<String, CertificateSummary>()
                val enum = ks.aliases()
                while (enum.hasMoreElements()) {
                    val alias = enum.nextElement()
                    if (ks.isKeyEntry(alias)) {
                        aliases.add(alias)
                        val cert = ks.getCertificate(alias) as? X509Certificate
                        if (cert != null) certs[alias] = cert.toSummary()
                    }
                }
                KeystoreInspectionResult(format, aliases, certs)
            }
        }
    }

    fun loadKeyMaterial(
        bytes: ByteArray,
        storePassword: CharArray,
        alias: String,
        keyPassword: CharArray
    ): LoadedKeyMaterial {
        val format = detectFormat(bytes)
        return when (format) {
            KeystoreFormat.JKS -> {
                val jks = PureJksEngine.load(ByteArrayInputStream(bytes), storePassword)
                val lookup = alias.trim().lowercase(Locale.ROOT)
                val entry = jks.privateKeys[lookup]
                    ?: jks.privateKeys.entries.firstOrNull { it.key.equals(alias.trim(), ignoreCase = true) }?.value
                    ?: throw IllegalArgumentException("Alias '$alias' tidak ditemukan dalam keystore JKS.")
                val key = PureJksEngine.recoverPrivateKey(entry, keyPassword)
                LoadedKeyMaterial(key, entry.certChain, entry.alias, format)
            }
            KeystoreFormat.PKCS12 -> {
                val ks = KeyStore.getInstance("PKCS12")
                try {
                    ks.load(ByteArrayInputStream(bytes), storePassword)
                } catch (e: Exception) {
                    throw SecurityException("Kata sandi keystore PKCS12 salah atau file rusak.", e)
                }
                val resolvedAlias = resolveAlias(ks, alias)
                    ?: throw IllegalArgumentException("Alias '$alias' tidak ditemukan dalam keystore PKCS12.")
                val key = (try {
                    ks.getKey(resolvedAlias, keyPassword)
                } catch (e: Exception) {
                    // Some PKCS12 files ignore separate key password and use storePassword
                    ks.getKey(resolvedAlias, storePassword)
                }) as? PrivateKey
                    ?: throw SecurityException("Gagal membuka kunci privat untuk alias '$resolvedAlias'.")
                val chain = ks.getCertificateChain(resolvedAlias)
                    ?.mapNotNull { it as? X509Certificate }
                    ?: listOfNotNull(ks.getCertificate(resolvedAlias) as? X509Certificate)
                LoadedKeyMaterial(key, chain, resolvedAlias, format)
            }
        }
    }

    private fun resolveAlias(ks: KeyStore, requested: String): String? {
        if (ks.containsAlias(requested) && ks.isKeyEntry(requested)) return requested
        val enum = ks.aliases()
        while (enum.hasMoreElements()) {
            val candidate = enum.nextElement()
            if (candidate.equals(requested, ignoreCase = true) && ks.isKeyEntry(candidate)) {
                return candidate
            }
        }
        return null
    }

    fun X509Certificate.toSummary(): CertificateSummary = CertificateSummary(
        subjectDn = subjectX500Principal.name,
        issuerDn = issuerX500Principal.name,
        serialHex = serialNumber.toString(16).uppercase(Locale.ROOT),
        algorithm = "$sigAlgName (${publicKey.algorithm})",
        validFromMillis = notBefore.time,
        validUntilMillis = notAfter.time,
        md5Fingerprint = computeFingerprint(encoded, "MD5"),
        sha1Fingerprint = computeFingerprint(encoded, "SHA-1"),
        sha256Fingerprint = computeFingerprint(encoded, "SHA-256")
    )

    fun computeFingerprint(bytes: ByteArray, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm).digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    fun evaluatePasswordStrength(password: String): Pair<Float, String> {
        if (password.isEmpty()) return 0f to "Belum diisi"
        var score = 0
        if (password.length >= 6) score += 1
        if (password.length >= 10) score += 1
        if (password.any { it.isUpperCase() } && password.any { it.isLowerCase() }) score += 1
        if (password.any { it.isDigit() }) score += 1
        if (password.any { !it.isLetterOrDigit() }) score += 1
        return when {
            score <= 1 -> 0.25f to "Lemah"
            score == 2 -> 0.45f to "Cukup"
            score == 3 -> 0.65f to "Baik"
            score == 4 -> 0.85f to "Kuat"
            else -> 1.0f to "Sangat Kuat"
        }
    }
}
