package com.example

import com.example.core.tools.ArchiveCreateOptions
import com.example.core.tools.ArchiveFormat
import com.example.core.tools.ArchiveProEngine
import com.example.core.tools.BatchRenameEngine
import com.example.core.tools.FileOpResult
import com.example.core.tools.RecycleBinEngine
import com.example.core.tools.RecursiveSearchEngine
import com.example.core.tools.RenameCaseMode
import com.example.core.tools.RenameItemStatus
import com.example.core.tools.RenameRule
import com.example.core.tools.SearchQuery
import com.example.core.tools.StorageAuditEngine
import com.example.core.tools.ZipCryptoMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PowerSuiteToolsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun archivePro_zipAes256_roundtrip_and_wrongPasswordFails() {
        val src = tempFolder.newFile("secret.txt").apply { writeText("AE Manager Offline Secret 123") }
        val archive = File(tempFolder.root, "locked.zip")
        val createRes = ArchiveProEngine.createArchive(
            sources = listOf(src),
            outputFile = archive,
            options = ArchiveCreateOptions(
                format = ArchiveFormat.ZIP,
                password = "myPassword99".toCharArray(),
                zipCryptoMode = ZipCryptoMode.AES_256
            )
        )
        assertTrue(createRes is FileOpResult.Success)
        assertTrue(ArchiveProEngine.isPasswordProtectedZip(archive))

        val badOut = tempFolder.newFolder("bad_out")
        val badRes = ArchiveProEngine.extractArchive(archive, badOut, "wrongPass".toCharArray())
        assertTrue(badRes is FileOpResult.Error)

        val goodOut = tempFolder.newFolder("good_out")
        val goodRes = ArchiveProEngine.extractArchive(archive, goodOut, "myPassword99".toCharArray())
        assertTrue(goodRes is FileOpResult.Success)
        assertEquals("AE Manager Offline Secret 123", File(goodOut, "secret.txt").readText())
    }

    @Test
    fun archivePro_tarGz_and_tarXz_roundtrip() {
        val folder = tempFolder.newFolder("bundle")
        File(folder, "a.txt").writeText("hello tar")
        File(folder, "b.txt").writeText("world archive")

        val tgz = File(tempFolder.root, "bundle.tar.gz")
        assertTrue(
            ArchiveProEngine.createArchive(
                listOf(folder),
                tgz,
                ArchiveCreateOptions(format = ArchiveFormat.TAR_GZ)
            ) is FileOpResult.Success
        )
        val outGz = tempFolder.newFolder("out_gz")
        assertTrue(ArchiveProEngine.extractArchive(tgz, outGz) is FileOpResult.Success)
        assertEquals("hello tar", File(outGz, "bundle/a.txt").readText())

        val txz = File(tempFolder.root, "bundle.tar.xz")
        assertTrue(
            ArchiveProEngine.createArchive(
                listOf(folder),
                txz,
                ArchiveCreateOptions(format = ArchiveFormat.TAR_XZ)
            ) is FileOpResult.Success
        )
        val outXz = tempFolder.newFolder("out_xz")
        assertTrue(ArchiveProEngine.extractArchive(txz, outXz) is FileOpResult.Success)
        assertEquals("world archive", File(outXz, "bundle/b.txt").readText())
    }

    @Test
    fun archivePro_zipInPlaceAddAndRemove_and_blocksZipSlip() {
        val f1 = tempFolder.newFile("one.txt").apply { writeText("1") }
        val f2 = tempFolder.newFile("two.txt").apply { writeText("2") }
        val zip = File(tempFolder.root, "edit.zip")
        assertTrue(ArchiveProEngine.createArchive(listOf(f1), zip, ArchiveCreateOptions()) is FileOpResult.Success)
        assertTrue(ArchiveProEngine.addFilesToZipInPlace(zip, listOf(f2)) is FileOpResult.Success)
        assertTrue(ArchiveProEngine.testZipIntegrity(zip) is FileOpResult.Success)
        assertEquals(2, ArchiveProEngine.listArchiveEntries(zip, "").size)

        assertTrue(ArchiveProEngine.removeEntryFromZipInPlace(zip, "one.txt") is FileOpResult.Success)
        val remaining = ArchiveProEngine.listArchiveEntries(zip, "")
        assertEquals(1, remaining.size)
        assertEquals("two.txt", remaining.first().name)

        // Zip-Slip guard test
        val evilZip = File(tempFolder.root, "evil.zip")
        ZipOutputStream(FileOutputStream(evilZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../escaped.txt"))
            zos.write("boom".toByteArray())
            zos.closeEntry()
        }
        val safeDest = tempFolder.newFolder("safe_dest")
        val slipRes = ArchiveProEngine.extractArchive(evilZip, safeDest)
        assertTrue(slipRes is FileOpResult.Error)
        assertFalse(File(tempFolder.root, "escaped.txt").exists())
    }

    @Test
    fun batchRename_tokens_regex_conflict_and_cyclicShift() {
        val dir = tempFolder.newFolder("ren")
        val f1 = File(dir, "img_1.jpg").apply { writeText("a") }
        val f2 = File(dir, "img_2.jpg").apply { writeText("b") }
        val f3 = File(dir, "img_3.jpg").apply { writeText("c") }

        // Conflict test
        val conflictPreview = BatchRenameEngine.preview(
            listOf(f1, f2),
            RenameRule(nameTemplate = "same")
        )
        assertTrue(conflictPreview.all { it.status == RenameItemStatus.CONFLICT })
        assertTrue(BatchRenameEngine.apply(conflictPreview) is FileOpResult.Error)

        // Cyclic shift via counter starting at 2: img_1 -> img_2, img_2 -> img_3, img_3 -> img_4
        val shiftPreview = BatchRenameEngine.preview(
            listOf(f1, f2, f3),
            RenameRule(nameTemplate = "img_[C]", counterStart = 2, counterStep = 1, counterDigits = 1)
        )
        assertTrue(shiftPreview.all { it.status == RenameItemStatus.OK })
        assertTrue(BatchRenameEngine.apply(shiftPreview) is FileOpResult.Success)
        assertEquals("a", File(dir, "img_2.jpg").readText())
        assertEquals("b", File(dir, "img_3.jpg").readText())
        assertEquals("c", File(dir, "img_4.jpg").readText())

        // Regex + case mode
        val rxPreview = BatchRenameEngine.preview(
            listOf(File(dir, "img_2.jpg")),
            RenameRule(findText = "\\d+", replaceText = "hero", useRegex = true, caseMode = RenameCaseMode.UPPER)
        )
        assertEquals("IMG_HERO.JPG", rxPreview.first().newName)
    }

    @Test
    fun storageAudit_diskUsage_and_sha256Duplicates() {
        val root = tempFolder.newFolder("audit")
        val sub = File(root, "sub").apply { mkdirs() }
        File(root, "dupA.bin").writeText("identical payload 123456")
        File(sub, "dupB.bin").writeText("identical payload 123456")
        File(root, "sameSizeDiff.bin").writeText("DIFFERENT payload 123456")
        File(root, "big.bin").writeBytes(ByteArray(2048) { 7 })

        val usage = StorageAuditEngine.scanDiskUsage(root)
        assertEquals(4, usage.totalFiles)
        assertEquals("big.bin", usage.largestFiles.first().name)

        val dupes = StorageAuditEngine.findDuplicates(root, minSizeBytes = 1L)
        assertEquals(1, dupes.size)
        assertEquals(2, dupes.first().files.size)
    }

    @Test
    fun recycleBin_move_list_restore_and_empty() {
        val trashDir = tempFolder.newFolder("trash")
        val workDir = tempFolder.newFolder("work")
        val target = File(workDir, "keep_me.txt").apply { writeText("restorable") }
        val engine = RecycleBinEngine(trashDir)

        assertTrue(engine.moveToTrash(listOf(target)) is FileOpResult.Success)
        assertFalse(target.exists())

        val listed = engine.listTrash()
        assertEquals(1, listed.size)
        assertEquals("keep_me.txt", listed.first().originalName)

        assertTrue(engine.restoreItem(listed.first().id) is FileOpResult.Success)
        assertTrue(target.exists())
        assertEquals("restorable", target.readText())
        assertTrue(engine.listTrash().isEmpty())

        // Delete & empty
        assertTrue(engine.moveToTrash(listOf(target)) is FileOpResult.Success)
        assertTrue(engine.emptyTrash() is FileOpResult.Success)
        assertTrue(engine.listTrash().isEmpty())
    }

    @Test
    fun recursiveSearch_name_extension_and_contentSnippet() {
        val root = tempFolder.newFolder("search")
        val nested = File(root, "a/b").apply { mkdirs() }
        File(nested, "config.xml").writeText("<cfg>\n  <flag>ae_power_mode</flag>\n</cfg>")
        File(nested, "notes.txt").writeText("nothing here")

        val byExt = RecursiveSearchEngine.search(
            root,
            SearchQuery(extensions = setOf("xml"))
        )
        assertEquals(1, byExt.size)
        assertEquals("config.xml", byExt.first().file.name)

        val byContent = RecursiveSearchEngine.search(
            root,
            SearchQuery(contentQuery = "ae_power_mode")
        )
        assertEquals(1, byContent.size)
        assertEquals(2, byContent.first().matchedLineNumber)
        assertTrue(byContent.first().matchedSnippet?.contains("ae_power_mode") == true)
    }
}
