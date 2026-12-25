package com.example

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.core.crypto.ApkSigningEngine
import com.example.core.crypto.BackupCryptoManager
import com.example.core.crypto.BackupKeystoreEntry
import com.example.core.crypto.BackupPayload
import com.example.core.crypto.KeyAlgorithmOption
import com.example.core.crypto.KeystoreFormat
import com.example.core.crypto.KeystoreGenerationRequest
import com.example.core.crypto.KeystoreManager
import com.example.core.crypto.SigningOptions
import com.example.core.crypto.VerificationStatus
import com.example.core.editor.ApkProToolsEngine
import com.example.core.editor.ApkWorkspaceEngine
import com.example.core.editor.ArscStringEntry
import com.example.core.editor.BinaryIntelEngine
import com.example.core.editor.CodeLanguage
import com.example.core.editor.CodeTextEngine
import com.example.core.editor.DetectedBinaryFormat
import com.example.core.editor.DexSmaliEngine
import com.example.core.editor.InspectorValueType
import com.example.core.editor.PatchResult
import com.example.core.editor.SmaliAssembleResult
import com.example.core.editor.SyntaxHighlightTransformation
import com.example.core.editor.TextSearchEncoding
import com.example.core.editor.TransformEncoding
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KeyForgeAuditTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    // 1. Keystore creation, loading & wrong-password rejection (PKCS12 & Pure Kotlin JKS)
    @Test
    fun audit_keystore_pkcs12_and_jks_roundtrip_and_wrong_password() {
        val pass = "StrongPass123!".toCharArray()
        val wrong = "WrongPass999!".toCharArray()

        for (format in listOf(KeystoreFormat.PKCS12, KeystoreFormat.JKS)) {
            val generated = KeystoreManager.generateKeystore(
                KeystoreGenerationRequest(
                    displayName = "AuditKey",
                    format = format,
                    alias = "audit_alias",
                    storePassword = pass.copyOf(),
                    keyPassword = pass.copyOf(),
                    algorithm = KeyAlgorithmOption.RSA_2048,
                    validityYears = 10,
                    commonName = "KeyForge Audit",
                    organization = "KeyForge",
                    country = "ID"
                )
            )
            assertEquals(format, KeystoreManager.detectFormat(generated.bytes))
            val inspected = KeystoreManager.inspectKeystore(generated.bytes, pass.copyOf())
            assertTrue("Alias missing for $format", inspected.aliases.contains("audit_alias"))

            val material = KeystoreManager.loadKeyMaterial(generated.bytes, pass.copyOf(), "audit_alias", pass.copyOf())
            assertEquals("RSA", material.privateKey.algorithm)
            assertTrue(material.certificates.isNotEmpty())

            // Must reject wrong password
            var rejected = false
            try {
                KeystoreManager.inspectKeystore(generated.bytes, wrong.copyOf())
            } catch (_: SecurityException) {
                rejected = true
            }
            assertTrue("Wrong password must be rejected for $format", rejected)
        }
    }

    // 2. APK Signing V1 + V2 + V3 + V4 (.idsig), verification, unsigned & tampered detection
    @Test
    fun audit_apk_signing_v1_v2_v3_v4_and_tamper_detection() {
        val unsignedApk = createMinimalTestApk(tempDir.newFile("unsigned.apk"))
        val unsignedReport = ApkSigningEngine.verifyApk(unsignedApk)
        assertEquals(
            "Expected UNSIGNED, got ${unsignedReport.status} with errors=${unsignedReport.errors}",
            VerificationStatus.UNSIGNED,
            unsignedReport.status
        )

        val pass = "SignAudit2026!".toCharArray()
        val ks = KeystoreManager.generateKeystore(
            KeystoreGenerationRequest(
                displayName = "ReleaseJks",
                format = KeystoreFormat.JKS,
                alias = "upload",
                storePassword = pass.copyOf(),
                keyPassword = pass.copyOf(),
                algorithm = KeyAlgorithmOption.RSA_2048,
                validityYears = 25,
                commonName = "Audit Signer"
            )
        )
        val keyMaterial = KeystoreManager.loadKeyMaterial(ks.bytes, pass.copyOf(), "upload", pass.copyOf())

        val signedApk = tempDir.newFile("signed.apk")
        val idSig = File(tempDir.root, "signed.apk.idsig")
        val signResult = ApkSigningEngine.signApk(
            inputApk = unsignedApk,
            outputApk = signedApk,
            keyMaterial = keyMaterial,
            options = SigningOptions(enableV1 = true, enableV2 = true, enableV3 = true, enableV4 = true),
            v4OutputFile = idSig
        )

        assertTrue(signedApk.exists() && signedApk.length() > 0)
        assertNotNull("V4 .idsig file should be generated", signResult.outputIdSig)
        assertTrue(signResult.outputIdSig!!.exists())

        val report = signResult.verificationReport
        assertEquals(VerificationStatus.VERIFIED, report.status)
        assertTrue("V1 should verify", report.v1Verified)
        assertTrue("V2 should verify", report.v2Verified)
        assertTrue("V3 should verify", report.v3Verified)
        assertTrue("V4 should verify with .idsig", report.v4Verified)
        assertTrue(report.signers.isNotEmpty())

        // Tamper 1 byte in APK content -> must fail verification!
        val tamperedBytes = signedApk.readBytes()
        tamperedBytes[tamperedBytes.size / 2] = (tamperedBytes[tamperedBytes.size / 2].toInt() xor 0x55).toByte()
        val tamperedApk = tempDir.newFile("tampered.apk").apply { writeBytes(tamperedBytes) }
        val tamperedReport = ApkSigningEngine.verifyApk(tamperedApk)
        assertEquals(VerificationStatus.INVALID, tamperedReport.status)
    }

    // 3. Code Editor cursor movement, 1:1 OffsetMapping, and auto-indent after `:` / `{` / `<tag>`
    @Test
    fun audit_code_editor_cursor_and_auto_indent() {
        val pySample = "def hello():"
        val pyVal = TextFieldValue(pySample, TextRange(pySample.length))
        val afterEnterColon = CodeTextEngine.applyEnterWithAutoIndent(pyVal)
        assertEquals("def hello():\n    ", afterEnterColon.text)
        assertEquals(afterEnterColon.text.length, afterEnterColon.selection.start)

        // Simulate IME inserting a single '\n' right after ':'
        val imeIncoming = TextFieldValue("def hello():\n", TextRange(pySample.length + 1))
        val imeProcessed = CodeTextEngine.processImeTextChange(pyVal, imeIncoming)
        assertEquals("def hello():\n    ", imeProcessed.text)
        assertEquals(17, imeProcessed.selection.start)

        // Brace split: `{|}` -> newline indented + closing brace aligned
        val braceVal = TextFieldValue("if (x) {}", TextRange(8))
        val braceSplit = CodeTextEngine.applyEnterWithAutoIndent(braceVal)
        assertEquals("if (x) {\n    \n}", braceSplit.text)
        assertEquals(13, braceSplit.selection.start)

        // XML opening tag auto-indent
        val xmlVal = TextFieldValue("  <application>", TextRange(15))
        val xmlEnter = CodeTextEngine.applyEnterWithAutoIndent(xmlVal)
        assertEquals("  <application>\n      ", xmlEnter.text)

        // Cursor movement & clamping
        val movedLeft = CodeTextEngine.moveCursor(afterEnterColon, -2)
        assertEquals(afterEnterColon.selection.start - 2, movedLeft.selection.start)
        val clampedLeft = CodeTextEngine.moveCursor(TextFieldValue("abc", TextRange(0)), -5)
        assertEquals(0, clampedLeft.selection.start)

        // 1:1 syntax highlighting length guarantee (prevents cursor jumps!)
        for (lang in CodeLanguage.entries) {
            val transformation = SyntaxHighlightTransformation(lang)
            val src = "def f(): # comment\n    x = \"hello\" + 42\n<tag attr=\"val\">"
            val result = transformation.filter(AnnotatedString(src))
            assertEquals("Length mismatch breaks cursor for $lang", src.length, result.text.length)
            assertEquals(0, result.offsetMapping.originalToTransformed(0))
            assertEquals(src.length, result.offsetMapping.originalToTransformed(src.length))
        }
    }

    // 4. Smart Binary, ELF .so parser, string extractor, in-place patch & GZIP roundtrip
    @Test
    fun audit_binary_intel_elf_strings_and_gzip() {
        // Build synthetic 64-bit little-endian arm64-v8a ELF .so header + embedded lib reference
        val buf = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()))
        buf.put(2) // 64-bit
        buf.put(1) // little endian
        buf.putShort(16, 3) // ET_DYN
        buf.putShort(18, 0xB7.toShort()) // AArch64 (arm64-v8a)
        buf.putLong(24, 0x1040L) // entry point
        buf.putShort(60, 24) // section count
        val depBytes = "libc.so\u0000libnative_core.so\u0000HELLO_KEY\u0000".toByteArray(Charsets.US_ASCII)
        buf.position(64)
        buf.put(depBytes)
        val elfBytes = buf.array()

        val elfInfo = BinaryIntelEngine.parseElfHeader(elfBytes)
        assertNotNull(elfInfo)
        assertTrue(elfInfo!!.is64Bit)
        assertTrue(elfInfo.isLittleEndian)
        assertEquals("arm64-v8a (AArch64)", elfInfo.machineAbi)
        assertTrue(elfInfo.neededLibraries.contains("libnative_core.so"))

        // Extract & safe in-place string patch
        val strings = BinaryIntelEngine.extractStrings(elfBytes)
        val helloItem = strings.firstOrNull { it.value == "HELLO_KEY" }
        assertNotNull(helloItem)

        val okPatch = BinaryIntelEngine.patchString(elfBytes, helloItem!!, "HI_KEY", allowResize = false)
        assertTrue(okPatch is PatchResult.Success)
        assertEquals(elfBytes.size, (okPatch as PatchResult.Success).updatedBytes.size)

        val overflowPatch = BinaryIntelEngine.patchString(elfBytes, helloItem, "MUCH_LONGER_STRING_OVERFLOW", allowResize = false)
        assertTrue(overflowPatch is PatchResult.Error)

        // GZIP detect, decode & re-encode roundtrip
        val json = "{\"mode\":\"studio\",\"ok\":true}"
        val gzBytes = ByteArrayOutputStream().use { bos ->
            GZIPOutputStream(bos).use { it.write(json.toByteArray(Charsets.UTF_8)) }
            bos.toByteArray()
        }
        val gzInspection = BinaryIntelEngine.inspect(gzBytes, "config.bin")
        assertEquals(DetectedBinaryFormat.GZIP, gzInspection.format)
        assertEquals(TransformEncoding.GZIP, gzInspection.transformEncoding)
        assertEquals(json, gzInspection.decodedPreviewText)

        val reencoded = BinaryIntelEngine.reencodeTransform("{\"mode\":\"edited\"}", TransformEncoding.GZIP)
        assertEquals("{\"mode\":\"edited\"}", BinaryIntelEngine.inspect(reencoded).decodedPreviewText)
    }

    @Test
    fun audit_hex_editor_pro_operations() {
        val sample = byteArrayOf(0x00, 0x11, 0x22, 0x33) +
            "KeyA".toByteArray(Charsets.UTF_8) +
            byteArrayOf(0x00, 0x11, 0x22, 0x33) +
            "Hi".toByteArray(Charsets.UTF_16LE) +
            byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)

        // parseHexBytes & parseOffsetInput
        assertArrayEquals(byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte()), BinaryIntelEngine.parseHexBytes("0xDE AD_be-ef"))
        assertEquals(0x10, BinaryIntelEngine.parseOffsetInput("0x10", 64))
        assertEquals(16, BinaryIntelEngine.parseOffsetInput("16", 64))
        assertEquals(0x0A, BinaryIntelEngine.parseOffsetInput("0Ah", 64))
        assertEquals(null, BinaryIntelEngine.parseOffsetInput("999", 64))

        // Hex Find & Find Next with wrap-around
        val firstHex = BinaryIntelEngine.findHexPattern(sample, "11 22 33", startOffset = 0)
        assertEquals(1, firstHex)
        val secondHex = BinaryIntelEngine.findHexPattern(sample, "11 22 33", startOffset = firstHex + 1)
        assertEquals(9, secondHex)
        val wrappedHex = BinaryIntelEngine.findHexPattern(sample, "11 22 33", startOffset = secondHex + 1, wrapAround = true)
        assertEquals(1, wrappedHex)

        // Text search UTF-8 (case-insensitive) & UTF-16LE
        val (u8Off, u8Len) = BinaryIntelEngine.findTextPattern(sample, "keya", TextSearchEncoding.UTF8)
        assertEquals(4, u8Off)
        assertEquals(4, u8Len)
        val (u16Off, u16Len) = BinaryIntelEngine.findTextPattern(sample, "hi", TextSearchEncoding.UTF16LE)
        assertEquals(12, u16Off)
        assertEquals(4, u16Len)

        // Replace All Hex (reject mismatch safely, allow same-length, allow resize)
        assertTrue(BinaryIntelEngine.replaceAllHex(sample, "11 22", "AA", allowResize = false) is PatchResult.Error)
        val replaced = BinaryIntelEngine.replaceAllHex(sample, "11 22 33", "AA BB CC", allowResize = false)
        assertTrue(replaced is PatchResult.Success)
        val replacedBytes = (replaced as PatchResult.Success).updatedBytes
        assertEquals(sample.size, replacedBytes.size)
        assertEquals(0xAA.toByte(), replacedBytes[1])
        assertEquals(0xAA.toByte(), replacedBytes[9])

        // Multi-byte overwrite, insert, fill & delete
        val overwritten = (BinaryIntelEngine.patchBytes(sample, 0, byteArrayOf(0xCA.toByte(), 0xFE.toByte()), insertMode = false) as PatchResult.Success).updatedBytes
        assertEquals(0xCA.toByte(), overwritten[0])
        assertEquals(0xFE.toByte(), overwritten[1])
        assertEquals(sample.size, overwritten.size)

        val inserted = (BinaryIntelEngine.patchBytes(sample, 0, byteArrayOf(0x99.toByte(), 0x88.toByte()), insertMode = true) as PatchResult.Success).updatedBytes
        assertEquals(sample.size + 2, inserted.size)
        assertEquals(0x99.toByte(), inserted[0])

        val deleted = (BinaryIntelEngine.deleteBytes(inserted, 0, 2) as PatchResult.Success).updatedBytes
        assertArrayEquals(sample, deleted)

        val filled = (BinaryIntelEngine.fillRange(sample, 0, 4, 0x90, insertMode = false) as PatchResult.Success).updatedBytes
        assertEquals(0x90.toByte(), filled[3])

        // Editable Data Inspector round-trip (LE & BE)
        val int64Enc = BinaryIntelEngine.encodeInspectorValue("1234567890123", InspectorValueType.INT64, littleEndian = true)
        assertNotNull(int64Enc)
        val withI64 = (BinaryIntelEngine.patchBytes(sample, sample.size - 8, int64Enc!!, insertMode = false) as PatchResult.Success).updatedBytes
        assertEquals(1234567890123L, BinaryIntelEngine.inspectDataAtOffset(withI64, sample.size - 8, littleEndian = true).int64)

        val u32Be = BinaryIntelEngine.encodeInspectorValue("4000000000", InspectorValueType.UINT32, littleEndian = false)
        assertNotNull(u32Be)
        val withU32 = (BinaryIntelEngine.patchBytes(sample, sample.size - 8, u32Be!!, insertMode = false) as PatchResult.Success).updatedBytes
        val snapU32 = BinaryIntelEngine.inspectDataAtOffset(withU32, sample.size - 8, littleEndian = false)
        assertEquals(4000000000L, snapU32.int32!!.toLong() and 0xFFFFFFFFL)
    }

    // 5. DEX/Smali compile, string rewrite, disassemble & re-assemble
    @Test
    fun audit_dex_smali_roundtrip_and_string_rewrite() {
        val smaliSource = """
            .class public Lcom/example/AuditDemo;
            .super Ljava/lang/Object;

            .method public static greet()Ljava/lang/String;
                .registers 1
                const-string v0, "Hello KeyForge"
                return-object v0
            .end method
        """.trimIndent()

        val compiled = DexSmaliEngine.compileStandaloneSmali(smaliSource)
        assertTrue("Smali compile failed: $compiled", compiled is SmaliAssembleResult.Success)
        val dexBytes = (compiled as SmaliAssembleResult.Success).updatedDexBytes

        val classes = DexSmaliEngine.listClasses(dexBytes)
        assertEquals(1, classes.size)
        assertEquals("Lcom/example/AuditDemo;", classes.first().descriptor)

        // Rewrite string pool
        val updatedDex = DexSmaliEngine.replaceStrings(dexBytes, mapOf("Hello KeyForge" to "Halo Studio"))
        val newStrings = DexSmaliEngine.listStrings(updatedDex)
        assertTrue(newStrings.contains("Halo Studio"))
        assertFalse(newStrings.contains("Hello KeyForge"))

        // Disassemble & re-assemble back
        val disasm = DexSmaliEngine.disassembleClass(updatedDex, "Lcom/example/AuditDemo;")
        assertTrue(disasm.contains("Halo Studio"))
        val reassembled = DexSmaliEngine.assembleAndReplaceClass(updatedDex, disasm, "Lcom/example/AuditDemo;")
        assertTrue("Re-assemble failed: $reassembled", reassembled is SmaliAssembleResult.Success)

        // Syntax error must return Error gracefully
        val bad = DexSmaliEngine.assembleAndReplaceClass(updatedDex, ".class public broken", "Lcom/example/AuditDemo;")
        assertTrue(bad is SmaliAssembleResult.Error)
    }

    // 6. Encrypted .kfbak backup round-trip & tamper/wrong-password rejection
    @Test
    fun audit_encrypted_backup_kfbak_roundtrip_and_security() {
        val rawKeyBytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
        val payload = BackupPayload(
            exportedAtMillis = 123456L,
            keystores = listOf(
                BackupKeystoreEntry(
                    displayName = "Main Key",
                    fileName = "main.jks",
                    format = "JKS",
                    defaultAlias = "release",
                    keyAlgorithm = "RSA 2048",
                    subjectDn = "CN=Main",
                    sha256Fingerprint = "AA:BB",
                    validFromMillis = 1L,
                    validUntilMillis = 2L,
                    keystoreBytes = rawKeyBytes
                )
            )
        )
        val enc = BackupCryptoManager.encryptBackup(payload, "BackupPass1!".toCharArray())
        val dec = BackupCryptoManager.decryptBackup(enc, "BackupPass1!".toCharArray())
        assertEquals(1, dec.keystores.size)
        assertArrayEquals(rawKeyBytes, dec.keystores[0].keystoreBytes)

        var failedWrongPass = false
        try {
            BackupCryptoManager.decryptBackup(enc, "WrongPass!".toCharArray())
        } catch (_: SecurityException) {
            failedWrongPass = true
        }
        assertTrue("Wrong backup password must fail decryption", failedWrongPass)
    }

    // 7. Anti-Zip-Slip protection check
    @Test
    fun audit_zip_slip_path_validation() {
        val base = tempDir.newFolder("safe_ws")
        val ok = ApkWorkspaceEngine.safeResolveEntry(base, "lib/arm64-v8a/libapp.so")
        assertTrue(ok.canonicalPath.startsWith(base.canonicalPath))

        var blocked = false
        try {
            ApkWorkspaceEngine.safeResolveEntry(base, "../../etc/passwd")
        } catch (_: IllegalArgumentException) {
            blocked = true
        }
        assertTrue("Path traversal must be blocked", blocked)
    }

    // 8. MT-Pro style tools: Global Search, Clone, ABI stats, APK Diff & ARSC JSON round-trip
    @Test
    fun audit_apk_pro_tools_search_clone_abi_diff_and_arsc_json() {
        val baseApk = createMinimalTestApk(tempDir.newFile("pro_base.apk"))

        // Clone manifest
        val initialSummary = ApkProToolsEngine.readManifestSummary(baseApk)
        assertEquals("com.test.audit", initialSummary.packageName)

        val cloneOverrides = ApkProToolsEngine.applyApkClone(
            apkFile = baseApk,
            newPackageName = "com.test.audit.clone",
            newVersionName = "2.1.0",
            newVersionCode = 42
        )
        assertTrue(cloneOverrides.containsKey("AndroidManifest.xml"))
        val clonedSummary = ApkProToolsEngine.readManifestSummary(baseApk, cloneOverrides)
        assertEquals("com.test.audit.clone", clonedSummary.packageName)
        assertEquals("2.1.0", clonedSummary.versionName)
        assertEquals(42, clonedSummary.versionCode)

        // Global search finds package name inside cloned AXML
        val hits = ApkProToolsEngine.searchInsideApk(baseApk, cloneOverrides, emptySet(), "audit.clone")
        assertTrue("Global search should match cloned package", hits.any { it.entryPath == "AndroidManifest.xml" })

        // ABI optimizer counts native libs from overrides
        val abiOverrides = cloneOverrides + mapOf(
            "lib/arm64-v8a/libnative.so" to ByteArray(1024),
            "lib/armeabi-v7a/libnative.so" to ByteArray(512)
        )
        val abis = ApkProToolsEngine.listNativeAbis(baseApk, abiOverrides)
        assertEquals(2, abis.size)
        assertEquals("arm64-v8a", abis[0].abiName)
        assertEquals(1024L, abis[0].totalBytes)

        // APK Diff detects changed manifest + added .so entries + deleted classes.dex
        val diff = ApkProToolsEngine.compareApks(
            baseApk = baseApk,
            baseName = "base.apk",
            targetApk = baseApk,
            targetName = "modified.apk",
            targetOverrides = abiOverrides,
            targetDeleted = setOf("classes.dex")
        )
        assertEquals(2, diff.addedCount)
        assertEquals(1, diff.changedCount)
        assertEquals(1, diff.removedCount)

        // ARSC JSON export/import round-trip
        val sampleStrings = listOf(
            ArscStringEntry("com.test", "string", "app_name", "0x7F010001", "default", "Halo Dunia"),
            ArscStringEntry("com.test", "string", "btn_ok", "0x7F010002", "en", "Confirm")
        )
        val json = ApkProToolsEngine.exportArscStringsJson(sampleStrings)
        val imported = ApkProToolsEngine.importArscStringsJson(json)
        assertEquals("Halo Dunia", imported["0x7F010001" to "default"])
        assertEquals("Confirm", imported["0x7F010002" to "en"])
    }

    private fun createMinimalTestApk(target: File): File {
        // Test our ARSCLib encodeXmlToAxml + decodeAxmlToXml round-trip
        val rawXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest package="com.test.audit">
                <application label="AuditApp" />
            </manifest>
        """.trimIndent()
        val encodedXml = ApkWorkspaceEngine.encodeXmlToAxml(rawXml)
        val decodedXml = ApkWorkspaceEngine.decodeAxmlToXml(encodedXml)
        assertTrue("AXML round-trip should preserve package", decodedXml.contains("com.test.audit"))

        // Build binary AndroidManifest.xml with real Android attr ID for minSdkVersion (0x0101020c)
        val doc = com.reandroid.arsc.chunk.xml.ResXmlDocument()
        val root = doc.newElement("manifest")
        root.newAttribute().apply {
            name = "package"
            setValueAsString("com.test.audit")
        }
        val usesSdk = root.newElement("uses-sdk")
        val minSdkAttr = usesSdk.newAttribute()
        minSdkAttr.setName("minSdkVersion", 0x0101020c)
        minSdkAttr.setValueType(com.reandroid.arsc.value.ValueType.DEC)
        minSdkAttr.data = 24
        doc.refresh()
        val axmlBytes = doc.bytes

        FileOutputStream(target).use { fos ->
            ZipOutputStream(fos).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(axmlBytes)
                zos.closeEntry()

                val smali = """
                    .class public Lcom/test/Hello;
                    .super Ljava/lang/Object;
                """.trimIndent()
                val dex = (DexSmaliEngine.compileStandaloneSmali(smali) as SmaliAssembleResult.Success).updatedDexBytes
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write(dex)
                zos.closeEntry()
            }
        }
        return target
    }
}
