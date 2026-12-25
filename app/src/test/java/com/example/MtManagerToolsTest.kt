package com.example

import com.example.core.editor.DexSmaliEngine
import com.example.core.editor.SmaliAssembleResult
import com.example.core.tools.DiffLineKind
import com.example.core.tools.FileManagerEngine
import com.example.core.tools.FileOpResult
import com.example.core.tools.SplitApkEngine
import com.example.core.tools.SplitPartKind
import com.example.core.tools.TextToolsEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MtManagerToolsTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun file_manager_compress_extract_and_archive_browse() {
        val srcDir = tempDir.newFolder("src")
        File(srcDir, "hello.txt").writeText("KeyForge MT!")
        val sub = File(srcDir, "sub").apply { mkdirs() }
        File(sub, "data.json").writeText("""{"ok":true}""")

        val zipFile = File(tempDir.root, "bundle.zip")
        val comp = FileManagerEngine.compressToZip(listOf(srcDir), zipFile)
        assertTrue(comp is FileOpResult.Success)
        assertTrue(zipFile.exists() && zipFile.length() > 0L)

        // Virtual archive browsing
        val rootEntries = FileManagerEngine.listArchiveEntries(zipFile, "")
        assertEquals(1, rootEntries.size)
        assertEquals("src", rootEntries.first().name)
        assertTrue(rootEntries.first().isDirectory)

        val innerEntries = FileManagerEngine.listArchiveEntries(zipFile, "src/")
        assertEquals(2, innerEntries.size)

        // Extract safely
        val outDir = tempDir.newFolder("out")
        val ext = FileManagerEngine.extractZip(zipFile, outDir)
        assertTrue(ext is FileOpResult.Success)
        assertEquals("KeyForge MT!", File(outDir, "src/hello.txt").readText())
    }

    @Test
    fun file_manager_split_merge_encrypt_decrypt_swap_and_export() {
        val work = tempDir.newFolder("work")
        val payload = ByteArray(5000) { (it % 251).toByte() }
        val bigFile = File(work, "sample.bin").apply { writeBytes(payload) }

        val splitRes = FileManagerEngine.splitFile(bigFile, 2048L, work)
        assertTrue(splitRes is FileOpResult.Success)
        val parts = (splitRes as FileOpResult.Success).value
        assertEquals(3, parts.size)

        val merged = File(work, "merged.bin")
        val mergeRes = FileManagerEngine.mergePartFiles(parts.reversed(), merged)
        assertTrue(mergeRes is FileOpResult.Success)
        assertArrayEquals(payload, merged.readBytes())

        // AES-256-GCM encrypt & decrypt roundtrip + wrong password check
        val enc = File(work, "sample.bin.kfenc")
        val encRes = FileManagerEngine.encryptFileAes(bigFile, enc, "Secret123!".toCharArray())
        assertTrue(encRes is FileOpResult.Success)
        assertFalse(enc.readBytes().contentEquals(payload))

        val decWrong = File(work, "wrong.bin")
        val wrongRes = FileManagerEngine.decryptFileAes(enc, decWrong, "BadPass".toCharArray())
        assertTrue(wrongRes is FileOpResult.Error)
        assertFalse(decWrong.exists())

        val decOk = File(work, "ok.bin")
        val okRes = FileManagerEngine.decryptFileAes(enc, decOk, "Secret123!".toCharArray())
        assertTrue(okRes is FileOpResult.Success)
        assertArrayEquals(payload, decOk.readBytes())

        // Swap names
        val a = File(work, "alpha.txt").apply { writeText("AAA") }
        val b = File(work, "beta.txt").apply { writeText("BBB") }
        val swapRes = FileManagerEngine.swapFileNames(a, b)
        assertTrue(swapRes is FileOpResult.Success)
        assertEquals("BBB", File(work, "alpha.txt").readText())
        assertEquals("AAA", File(work, "beta.txt").readText())

        // Export file list
        val entries = FileManagerEngine.listLocalDirectory(work)
        val txtOut = File(work, "list.txt")
        assertTrue(FileManagerEngine.exportFileList(entries, txtOut, asCsv = false) is FileOpResult.Success)
        assertTrue(txtOut.readText().contains("alpha.txt"))
    }

    @Test
    fun file_manager_blocks_zip_slip_on_extract() {
        val evilZip = File(tempDir.root, "evil.zip")
        ZipOutputStream(FileOutputStream(evilZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../../outside.txt"))
            zos.write("nope".toByteArray())
            zos.closeEntry()
        }
        val dest = tempDir.newFolder("safe_dest")
        val res = FileManagerEngine.extractZip(evilZip, dest)
        assertTrue(res is FileOpResult.Error)
        assertFalse(File(tempDir.root, "outside.txt").exists())
    }

    @Test
    fun split_apk_engine_inspects_and_merges_synthetic_apks_bundle() {
        val baseApk = File(tempDir.root, "base.apk")
        ZipOutputStream(FileOutputStream(baseApk)).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(byteArrayOf(1, 2, 3, 4))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("META-INF/CERT.RSA"))
            zos.write(byteArrayOf(9, 9))
            zos.closeEntry()
        }
        val abiApk = File(tempDir.root, "split_config.arm64_v8a.apk")
        ZipOutputStream(FileOutputStream(abiApk)).use { zos ->
            zos.putNextEntry(ZipEntry("lib/arm64-v8a/libdemo.so"))
            zos.write(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()))
            zos.closeEntry()
        }
        val bundle = File(tempDir.root, "demo.apks")
        ZipOutputStream(FileOutputStream(bundle)).use { zos ->
            listOf(baseApk, abiApk).forEach { f ->
                zos.putNextEntry(ZipEntry(f.name))
                zos.write(f.readBytes())
                zos.closeEntry()
            }
        }

        val info = SplitApkEngine.inspectBundle(bundle)
        assertEquals(2, info.parts.size)
        assertEquals(SplitPartKind.BASE, info.parts[0].kind)
        assertEquals(SplitPartKind.ABI, info.parts[1].kind)

        val mergedApk = File(tempDir.root, "merged.apk")
        val res = SplitApkEngine.mergeSelectedSplits(bundle, info.parts.map { it.entryName }.toSet(), mergedApk)
        assertTrue(res is FileOpResult.Success)
        ZipFile(mergedApk).use { z ->
            assertNotNull(z.getEntry("classes.dex"))
            assertNotNull(z.getEntry("lib/arm64-v8a/libdemo.so"))
            assertNull("Old signature must be stripped on merge", z.getEntry("META-INF/CERT.RSA"))
        }
    }

    @Test
    fun text_tools_diff_hash_format_and_regex() {
        val diff = TextToolsEngine.computeLineDiff("line1\nline2\nline3", "line1\nline2_mod\nline3\nline4")
        assertEquals(2, diff.addedCount)
        assertEquals(1, diff.removedCount)
        assertTrue(diff.lines.any { it.kind == DiffLineKind.ADDED && it.text == "line4" })

        val hashes = TextToolsEngine.computeByteHashes("hello".toByteArray())
        assertEquals("5d41402abc4b2a76b9719d911017c592", hashes.md5)
        assertEquals("aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d", hashes.sha1)
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", hashes.sha256)
        assertEquals("3610a686", hashes.crc32)

        val prettyJson = TextToolsEngine.formatJson("""{"a":1,"b":[2,3]}""", minify = false)
        assertTrue(prettyJson.isValid)
        assertTrue(prettyJson.output.contains("\n"))

        val badJson = TextToolsEngine.formatJson("{bad", minify = false)
        assertFalse(badJson.isValid)

        val prettyXml = TextToolsEngine.formatXml("<root><item id=\"1\">ok</item></root>", minify = false)
        assertTrue(prettyXml.isValid)
        assertTrue(prettyXml.output.contains("item"))

        val (hits, err) = TextToolsEngine.searchText("foo123\nbar456\nfoo789", "foo\\d+", useRegex = true, ignoreCase = false)
        assertNull(err)
        assertEquals(2, hits.size)
        assertEquals(1, hits[0].lineNumber)
        assertEquals(3, hits[1].lineNumber)
    }

    @Test
    fun dex_property_repair_header_dex2smali_and_jump_refs() {
        val smali = """
            .class public Lcom/demo/Caller;
            .super Ljava/lang/Object;

            .method public static call()Ljava/lang/String;
                .registers 1
                const-string v0, "ok"
                return-object v0
            .end method
        """.trimIndent()
        val compiled = DexSmaliEngine.compileStandaloneSmali(smali)
        assertTrue(compiled is SmaliAssembleResult.Success)
        val dexBytes = (compiled as SmaliAssembleResult.Success).updatedDexBytes

        val validProp = DexSmaliEngine.inspectDexProperty(dexBytes)
        assertTrue(validProp.isHeaderValid)
        assertEquals(1, validProp.classCount)

        // Corrupt checksum byte intentionally and verify repair fixes it
        val corrupted = dexBytes.copyOf()
        corrupted[8] = (corrupted[8].toInt() xor 0xFF).toByte()
        assertFalse(DexSmaliEngine.inspectDexProperty(corrupted).isHeaderValid)

        val repaired = DexSmaliEngine.repairDexHeader(corrupted)
        assertTrue(DexSmaliEngine.inspectDexProperty(repaired).isHeaderValid)

        // Dex2Smali export ZIP
        val outZip = File(tempDir.root, "smali_out.zip")
        val exportRes = DexSmaliEngine.exportDexToSmaliZip(dexBytes, outZip)
        assertTrue(exportRes is FileOpResult.Success)
        ZipFile(outZip).use { z ->
            assertNotNull(z.getEntry("com/demo/Caller.smali"))
        }

        // Jumpable references helper
        val sampleRef = "invoke-static {}, Lcom/demo/Target;->run()V"
        val refs = DexSmaliEngine.findJumpableClassDescriptors(
            sampleRef,
            setOf("Lcom/demo/Caller;", "Lcom/demo/Target;"),
            excludeDescriptor = "Lcom/demo/Caller;"
        )
        assertEquals(listOf("Lcom/demo/Target;"), refs)
    }
}
