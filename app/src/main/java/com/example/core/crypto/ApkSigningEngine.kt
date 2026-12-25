package com.example.core.crypto

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.example.core.crypto.KeystoreManager.toSummary
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class SigningOptions(
    val enableV1: Boolean = true,
    val enableV2: Boolean = true,
    val enableV3: Boolean = true,
    val enableV4: Boolean = false,
    val minSdkVersion: Int = 24,
    val alignSoPage16Kb: Boolean = true
) {
    fun summary(): String {
        val list = mutableListOf<String>()
        if (enableV1) list.add("V1")
        if (enableV2) list.add("V2")
        if (enableV3) list.add("V3")
        if (enableV4) list.add("V4")
        return if (list.isEmpty()) "None" else list.joinToString(",")
    }
}

enum class SigningStage(val label: String, val fraction: Float) {
    VALIDATING("Memvalidasi keystore & APK…", 0.15f),
    ALIGNING("Menyelaraskan arsip (zipalign 4K/16K)…", 0.40f),
    SIGNING("Menandatangani APK (apksig)…", 0.72f),
    VERIFYING("Memverifikasi ulang signature…", 0.90f),
    DONE("Selesai", 1.0f)
}

data class SigningResult(
    val outputApk: File,
    val outputIdSig: File?,
    val outputSha256: String,
    val verificationReport: VerificationReport
)

enum class VerificationStatus {
    VERIFIED,
    UNSIGNED,
    INVALID
}

data class VerificationReport(
    val status: VerificationStatus,
    val fileName: String,
    val v1Verified: Boolean,
    val v2Verified: Boolean,
    val v3Verified: Boolean,
    val v31Verified: Boolean,
    val v4Verified: Boolean,
    val signers: List<CertificateSummary>,
    val errors: List<String>,
    val warnings: List<String>,
    val apkSha256: String
) {
    val schemesSummary: String
        get() {
            val active = mutableListOf<String>()
            if (v1Verified) active.add("V1")
            if (v2Verified) active.add("V2")
            if (v3Verified) active.add("V3")
            if (v31Verified) active.add("V3.1")
            if (v4Verified) active.add("V4")
            return if (active.isEmpty()) "Tidak ada" else active.joinToString(", ")
        }
}

object ApkSigningEngine {

    private val UNSIGNED_ISSUE_CODES = setOf(
        "JAR_SIG_NO_SIGNATURES",
        "JAR_SIG_NO_MANIFEST",
        "JAR_SIG_MISSING_FILE",
        "V2_SIG_MISSING",
        "V3_SIG_MISSING",
        "NO_SIG_FOR_TARGET_SANDBOX_VERSION"
    )

    /**
     * Rewrites the APK ZIP with proper alignment for STORED entries:
     * - 16384-byte (16KB) page alignment for uncompressed `.so` native libraries (Android 15+ ready)
     * - 4096-byte page alignment option fallback for `.so`
     * - 4-byte alignment for all other uncompressed entries (such as `resources.arsc`)
     * Also strips legacy META-INF signatures so re-signing starts clean.
     */
    fun alignApk(inputApk: File, outputApk: File, pageAlignSo16Kb: Boolean = true) {
        ZipFile(inputApk).use { zip ->
            FileOutputStream(outputApk).use { fos ->
                ZipOutputStream(fos).use { zos ->
                    var currentOffset = 0L
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val name = entry.name
                        if (isLegacySignatureEntry(name)) continue
                        // Prevent zip slip path issues during copy
                        if (name.contains("..") || name.startsWith("/")) continue

                        val data = zip.getInputStream(entry).use { it.readBytes() }
                        val mustStore = name.endsWith("resources.arsc", ignoreCase = true) ||
                            (name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true) &&
                                entry.method == ZipEntry.STORED)

                        val outEntry = ZipEntry(name)
                        if (mustStore || entry.method == ZipEntry.STORED) {
                            outEntry.method = ZipEntry.STORED
                            outEntry.size = data.size.toLong()
                            outEntry.compressedSize = data.size.toLong()
                            outEntry.crc = CRC32().apply { update(data) }.value

                            val alignment = when {
                                name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true) ->
                                    if (pageAlignSo16Kb) 16384 else 4096
                                else -> 4
                            }
                            val nameBytes = name.toByteArray(Charsets.UTF_8)
                            val dataStart = currentOffset + 30L + nameBytes.size
                            val rem = (dataStart % alignment).toInt()
                            if (rem != 0) {
                                val padLen = alignment - rem
                                outEntry.extra = ByteArray(padLen)
                                currentOffset += padLen
                            }
                            currentOffset += 30L + nameBytes.size + data.size
                        } else {
                            outEntry.method = ZipEntry.DEFLATED
                            zos.setLevel(6)
                        }

                        zos.putNextEntry(outEntry)
                        zos.write(data)
                        zos.closeEntry()
                        if (outEntry.method == ZipEntry.DEFLATED) {
                            // Approximate; exact offset only required for following STORED entries
                            currentOffset += 30L + name.toByteArray(Charsets.UTF_8).size + outEntry.compressedSize.coerceAtLeast(0L) + 16L
                        }
                    }
                }
            }
        }
    }

    fun signApk(
        inputApk: File,
        outputApk: File,
        keyMaterial: LoadedKeyMaterial,
        options: SigningOptions,
        v4OutputFile: File? = null,
        onProgress: (SigningStage) -> Unit = {}
    ): SigningResult {
        require(options.enableV1 || options.enableV2 || options.enableV3) {
            "Aktifkan minimal satu skema (V1, V2, atau V3). V4 membutuhkan V2 atau V3."
        }
        if (options.enableV4) {
            require(options.enableV2 || options.enableV3) {
                "Skema V4 (.idsig) memerlukan V2 atau V3 ikut aktif."
            }
        }

        onProgress(SigningStage.VALIDATING)
        require(inputApk.exists() && inputApk.length() > 0L) { "File APK sumber tidak ditemukan atau kosong." }
        require(keyMaterial.certificates.isNotEmpty()) { "Sertifikat keystore kosong." }

        val tempAligned = File.createTempFile("kf_aligned_", ".apk", outputApk.parentFile)
        try {
            onProgress(SigningStage.ALIGNING)
            alignApk(inputApk, tempAligned, pageAlignSo16Kb = options.alignSoPage16Kb)

            onProgress(SigningStage.SIGNING)
            val signerConfig = ApkSigner.SignerConfig.Builder(
                keyMaterial.alias.ifBlank { "key" },
                keyMaterial.privateKey,
                keyMaterial.certificates
            ).build()

            val effectiveV4File = if (options.enableV4) {
                v4OutputFile ?: File(outputApk.parentFile, "${outputApk.name}.idsig")
            } else {
                null
            }

            val builder = ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(tempAligned)
                .setOutputApk(outputApk)
                .setMinSdkVersion(options.minSdkVersion)
                .setV1SigningEnabled(options.enableV1)
                .setV2SigningEnabled(options.enableV2)
                .setV3SigningEnabled(options.enableV3)
                .setV4SigningEnabled(options.enableV4)
                .setCreatedBy("KeyForge Studio")

            if (effectiveV4File != null) {
                builder.setV4SignatureOutputFile(effectiveV4File)
            }

            builder.build().sign()

            onProgress(SigningStage.VERIFYING)
            val report = verifyApk(outputApk, effectiveV4File)
            val sha256 = sha256OfFile(outputApk)
            onProgress(SigningStage.DONE)

            return SigningResult(
                outputApk = outputApk,
                outputIdSig = effectiveV4File?.takeIf { it.exists() },
                outputSha256 = sha256,
                verificationReport = report
            )
        } finally {
            if (tempAligned.exists()) tempAligned.delete()
        }
    }

    fun verifyApk(apkFile: File, v4IdSigFile: File? = null): VerificationReport {
        val sha256 = if (apkFile.exists()) sha256OfFile(apkFile) else ""
        if (!apkFile.exists() || apkFile.length() == 0L) {
            return VerificationReport(
                status = VerificationStatus.INVALID,
                fileName = apkFile.name,
                v1Verified = false,
                v2Verified = false,
                v3Verified = false,
                v31Verified = false,
                v4Verified = false,
                signers = emptyList(),
                errors = listOf("File APK tidak ditemukan atau kosong."),
                warnings = emptyList(),
                apkSha256 = sha256
            )
        }

        return try {
            val builder = ApkVerifier.Builder(apkFile)
            if (v4IdSigFile != null && v4IdSigFile.exists()) {
                builder.setV4SignatureFile(v4IdSigFile)
            }
            val result = builder.build().verify()

            val errors = result.errors.map { "${it.issue}: $it" }
            val warnings = result.warnings.map { "${it.issue}: $it" }
            val signerSummaries = result.signerCertificates.map { it.toSummary() }

            val hasMetaInfSigs = hasLegacySignatureEntries(apkFile)
            val allUnsignedIssues = !hasMetaInfSigs &&
                result.errors.isNotEmpty() &&
                result.errors.all { err ->
                    err.issue.name in UNSIGNED_ISSUE_CODES
                }

            val status = when {
                result.isVerified -> VerificationStatus.VERIFIED
                signerSummaries.isEmpty() && !hasMetaInfSigs && (allUnsignedIssues || result.errors.isEmpty()) ->
                    VerificationStatus.UNSIGNED
                else -> VerificationStatus.INVALID
            }

            val v1Verified = if (result.isVerifiedUsingV1Scheme) {
                true
            } else if (status == VerificationStatus.VERIFIED && hasMetaInfSigs) {
                runCatching {
                    val v1Result = ApkVerifier.Builder(apkFile)
                        .setMinCheckedPlatformVersion(23)
                        .apply {
                            if (v4IdSigFile != null && v4IdSigFile.exists()) {
                                setV4SignatureFile(v4IdSigFile)
                            }
                        }
                        .build()
                        .verify()
                    v1Result.isVerifiedUsingV1Scheme
                }.getOrDefault(false)
            } else {
                false
            }

            VerificationReport(
                status = status,
                fileName = apkFile.name,
                v1Verified = v1Verified,
                v2Verified = result.isVerifiedUsingV2Scheme,
                v3Verified = result.isVerifiedUsingV3Scheme,
                v31Verified = result.isVerifiedUsingV31Scheme,
                v4Verified = result.isVerifiedUsingV4Scheme,
                signers = signerSummaries,
                errors = errors,
                warnings = warnings,
                apkSha256 = sha256
            )
        } catch (e: Exception) {
            VerificationReport(
                status = VerificationStatus.INVALID,
                fileName = apkFile.name,
                v1Verified = false,
                v2Verified = false,
                v3Verified = false,
                v31Verified = false,
                v4Verified = false,
                signers = emptyList(),
                errors = listOf("Gagal memverifikasi APK: ${e.message ?: e::class.java.simpleName}"),
                warnings = emptyList(),
                apkSha256 = sha256
            )
        }
    }

    private fun isLegacySignatureEntry(name: String): Boolean {
        val upper = name.uppercase()
        if (!upper.startsWith("META-INF/")) return false
        return upper.endsWith(".SF") ||
            upper.endsWith(".RSA") ||
            upper.endsWith(".DSA") ||
            upper.endsWith(".EC") ||
            upper == "META-INF/MANIFEST.MF" ||
            upper.startsWith("META-INF/SIG-")
    }

    private fun hasLegacySignatureEntries(apkFile: File): Boolean {
        return runCatching {
            ZipFile(apkFile).use { zip ->
                var hasManifest = false
                var hasSigBlock = false
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val upper = entries.nextElement().name.uppercase()
                    if (upper == "META-INF/MANIFEST.MF") hasManifest = true
                    if (upper.startsWith("META-INF/") &&
                        (upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC"))
                    ) {
                        hasSigBlock = true
                    }
                    if (hasManifest && hasSigBlock) return@use true
                }
                false
            }
        }.getOrDefault(false)
    }

    fun sha256OfFile(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(8192)
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
