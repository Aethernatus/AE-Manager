package com.example

import com.example.core.network.LanHttpServerEngine
import com.example.core.network.RemoteFileEngine
import com.example.core.tools.EncodingFormat
import com.example.core.tools.ExtendedArchiveEngine
import com.example.core.tools.ExternalForceType
import com.example.core.tools.FileOpResult
import com.example.core.tools.FolderSyncEngine
import com.example.core.tools.InternalOpenHandler
import com.example.core.tools.MediaCategory
import com.example.core.tools.OpenWithEngine
import com.example.core.tools.RenameUndoEntry
import com.example.core.tools.StorageCleanerEngine
import com.example.core.tools.SyncDiffStatus
import com.example.core.tools.TextEncodingEngine
import com.example.core.tools.TransferQueueManager
import com.example.core.tools.VaultAndBackupEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ComprehensiveSuiteTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun extendedArchive_sevenZ_roundtrip_and_rar5MagicDetection() {
        val srcDir = tempFolder.newFolder("sz_src")
        File(srcDir, "hello.txt").writeText("AE Manager 7z Archive")
        File(srcDir, "sub").mkdirs()
        File(srcDir, "sub/data.json").writeText("""{"ok":true}""")

        val archive = File(tempFolder.root, "bundle.7z")
        val createRes = ExtendedArchiveEngine.createSevenZ(listOf(srcDir), archive)
        assertTrue(createRes is FileOpResult.Success)
        assertTrue(archive.isFile)

        val entries = ExtendedArchiveEngine.listEntries(archive, "")
        assertEquals(1, entries.size)
        assertEquals("sz_src", entries[0].name)

        val outDir = tempFolder.newFolder("sz_out")
        val extractRes = ExtendedArchiveEngine.extractArchive(archive, outDir)
        assertTrue(extractRes is FileOpResult.Success)
        assertEquals("AE Manager 7z Archive", File(outDir, "sz_src/hello.txt").readText())
        assertEquals("""{"ok":true}""", File(outDir, "sz_src/sub/data.json").readText())

        // RAR5 magic bytes: 52 61 72 21 1A 07 01 00
        val rar5 = tempFolder.newFile("modern.rar").apply {
            writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00, 0x00))
        }
        assertTrue(ExtendedArchiveEngine.isRar5File(rar5))
        assertFalse(ExtendedArchiveEngine.isRar4File(rar5))
        val rar5Res = ExtendedArchiveEngine.extractArchive(rar5, tempFolder.newFolder("rar_out"))
        assertTrue(rar5Res is FileOpResult.Error)

        // RAR4 magic bytes: 52 61 72 21 1A 07 00
        val rar4 = tempFolder.newFile("legacy.rar").apply {
            writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00, 0x00))
        }
        assertTrue(ExtendedArchiveEngine.isRar4File(rar4))
        assertFalse(ExtendedArchiveEngine.isRar5File(rar4))
    }

    @Test
    fun remoteWebDav_parsePropFindXml_extractsEntriesAndSkipsParent() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/files/</D:href>
                <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/files/Docs/</D:href>
                <D:propstat><D:prop>
                  <D:resourcetype><D:collection/></D:resourcetype>
                  <D:getlastmodified>Mon, 01 Jan 2024 10:00:00 GMT</D:getlastmodified>
                </D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/files/my%20app.apk</D:href>
                <D:propstat><D:prop>
                  <D:getcontentlength>4096</D:getcontentlength>
                  <D:resourcetype/>
                </D:prop></D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()

        val parsed = RemoteFileEngine.parsePropFindXml(xml, "/files")
        assertEquals(2, parsed.size)
        val folder = parsed.first { it.name == "Docs" }
        assertTrue(folder.isDirectory)
        val apk = parsed.first { it.name == "my app.apk" }
        assertFalse(apk.isDirectory)
        assertEquals(4096L, apk.sizeBytes)
    }

    @Test
    fun folderSync_compareAndCopyBothDirections() {
        val left = tempFolder.newFolder("left")
        val right = tempFolder.newFolder("right")

        File(left, "only_left.txt").writeText("L")
        File(right, "only_right.txt").writeText("R")
        File(left, "same.txt").writeText("1234")
        File(right, "same.txt").writeText("1234")
        File(left, "diff.txt").writeText("short")
        File(right, "diff.txt").writeText("much longer content")

        val diffs = FolderSyncEngine.compareDirectories(left, right)
        assertEquals(3, diffs.size)

        val onlyLeft = diffs.first { it.relativePath == "only_left.txt" }
        assertEquals(SyncDiffStatus.ONLY_LEFT, onlyLeft.status)
        assertTrue(FolderSyncEngine.copyDiffToRight(onlyLeft, right) is FileOpResult.Success)
        assertEquals("L", File(right, "only_left.txt").readText())

        val onlyRight = diffs.first { it.relativePath == "only_right.txt" }
        assertEquals(SyncDiffStatus.ONLY_RIGHT, onlyRight.status)
        assertTrue(FolderSyncEngine.copyDiffToLeft(onlyRight, left) is FileOpResult.Success)
        assertEquals("R", File(left, "only_right.txt").readText())

        val sizeDiff = diffs.first { it.relativePath == "diff.txt" }
        assertEquals(SyncDiffStatus.SIZE_DIFF, sizeDiff.status)

        val withSame = FolderSyncEngine.compareDirectories(left, right, includeSame = true)
        assertTrue(withSame.any { it.relativePath == "same.txt" && it.status == SyncDiffStatus.SAME })
    }

    @Test
    fun storageCleaner_dashboard_emptyFolders_and_junkFiles() {
        val root = tempFolder.newFolder("clean_root")
        File(root, "photo.jpg").writeBytes(ByteArray(100))
        File(root, "song.mp3").writeBytes(ByteArray(200))
        File(root, "app.apk").writeBytes(ByteArray(300))
        File(root, "old.tmp").writeBytes(ByteArray(50))
        File(root, "empty.txt").writeBytes(ByteArray(0))
        File(root, ".nomedia").writeBytes(ByteArray(0))
        val emptyParent = File(root, "a/b/c").apply { mkdirs() }
        assertTrue(emptyParent.isDirectory)

        assertEquals(MediaCategory.IMAGES, StorageCleanerEngine.categorize("photo.JPG"))
        assertEquals(MediaCategory.APKS, StorageCleanerEngine.categorize("bundle.apks"))
        assertEquals(MediaCategory.ARCHIVES, StorageCleanerEngine.categorize("mod.7z"))

        val stats = StorageCleanerEngine.scanCategoryDashboard(root)
        assertEquals(100L, stats.first { it.category == MediaCategory.IMAGES }.totalBytes)
        assertEquals(200L, stats.first { it.category == MediaCategory.AUDIO }.totalBytes)
        assertEquals(300L, stats.first { it.category == MediaCategory.APKS }.totalBytes)

        val empties = StorageCleanerEngine.findEmptyFolders(root)
        assertTrue(empties.any { it.name == "c" })
        assertTrue(empties.any { it.name == "a" })
        // Deepest folder returned first so sequential delete works
        assertEquals("c", empties.first().name)

        val junk = StorageCleanerEngine.findJunkFiles(root, includeEmptyFiles = true)
        assertTrue(junk.any { it.file.name == "old.tmp" })
        assertTrue(junk.any { it.file.name == "empty.txt" })
        assertFalse(junk.any { it.file.name == ".nomedia" })
    }

    @Test
    fun textEncoding_roundtrips_and_verifyChecksum() {
        val sample = "AE Manager: Modder & Power User 2026!"
        for (fmt in EncodingFormat.entries) {
            val encoded = TextEncodingEngine.encode(sample, fmt)
            val decoded = TextEncodingEngine.decode(encoded, fmt)
            assertTrue("Decode failed for $fmt", decoded.isSuccess)
            assertEquals("Roundtrip mismatch for $fmt", sample, decoded.getOrThrow())
        }

        val digests = mapOf(
            "MD5" to "5d41402abc4b2a76b9719d911017c592",
            "SHA-256" to "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        )
        val okPrefix = TextEncodingEngine.verifyChecksum(
            "sha256:2CF24DBA5FB0A30E26E83B2AC5B9E29E1B161E5C1FA7425E73043362938B9824 *hello.txt",
            digests
        )
        assertTrue(okPrefix.isMatch)
        assertEquals("SHA-256", okPrefix.matchedAlgorithm)

        val bad = TextEncodingEngine.verifyChecksum("deadbeef", digests)
        assertFalse(bad.isMatch)
    }

    @Test
    fun vaultBackup_jsonRoundtrip_preservesFieldsAndEscapesQuotes() {
        val payload = VaultAndBackupEngine.SettingsBackupPayload(
            showHiddenFiles = true,
            viewMode = "GRID",
            bookmarks = listOf("Folder \"Utama\"" to "/storage/emulated/0/Download"),
            openWithAssociations = mapOf("txt" to "internal:text_editor", "mp4" to "external:video"),
            recentFolders = listOf("/sdcard/APK", "/sdcard/Mods")
        )
        val json = VaultAndBackupEngine.encodeBackupJson(payload)
        assertFalse(json.contains("password", ignoreCase = true))

        val decoded = VaultAndBackupEngine.decodeBackupJson(json).getOrThrow()
        assertTrue(decoded.showHiddenFiles)
        assertEquals("GRID", decoded.viewMode)
        assertEquals(payload.bookmarks, decoded.bookmarks)
        assertEquals(payload.openWithAssociations, decoded.openWithAssociations)
        assertEquals(payload.recentFolders, decoded.recentFolders)
    }

    @Test
    fun openWithEngine_mimeDetection_forceTypes_handlers_and_associations() {
        assertEquals("application/vnd.android.package-archive", OpenWithEngine.detectMimeType("mod.apk"))
        assertEquals("application/x-7z-compressed", OpenWithEngine.detectMimeType("pack.7z"))
        assertEquals("application/vnd.rar", OpenWithEngine.detectMimeType("data.rar"))
        assertEquals("text/plain", OpenWithEngine.resolveForceMime("file.bin", ExternalForceType.TEXT))
        assertEquals("image/*", OpenWithEngine.resolveForceMime("file.bin", ExternalForceType.IMAGE))
        assertEquals("application/x-sh", OpenWithEngine.resolveForceMime("run.sh", ExternalForceType.AUTO))

        val apkHandlers = OpenWithEngine.suggestedInternalHandlers("app.apk")
        assertEquals(InternalOpenHandler.APK_INSPECTOR, apkHandlers.first())

        val shHandlers = OpenWithEngine.suggestedInternalHandlers("patch.sh")
        assertEquals(InternalOpenHandler.SHELL_SCRIPT, shHandlers.first())

        val encodedInternal = OpenWithEngine.encodeInternalAssociation(InternalOpenHandler.HEX_VIEWER)
        assertEquals("internal" to "hex_viewer", OpenWithEngine.parseAssociation(encodedInternal))

        val encodedExt = OpenWithEngine.encodeExternalAssociation(ExternalForceType.VIDEO)
        assertEquals("external" to "video", OpenWithEngine.parseAssociation(encodedExt))
    }

    @Test
    fun lanHttpServer_resolveSafePath_blocksTraversal() {
        val root = tempFolder.newFolder("http_root").canonicalFile
        val ok = LanHttpServerEngine.resolveSafePath(root, "/sub/file.txt")
        assertNotNull(ok)
        assertTrue(ok!!.canonicalPath.startsWith(root.canonicalPath))

        assertNull(LanHttpServerEngine.resolveSafePath(root, "/../../etc/passwd"))
        assertNull(LanHttpServerEngine.resolveSafePath(root, "..\\secret.key"))
    }

    @Test
    fun transferQueue_undoLastRename_handlesSwapSafely() {
        val dir = tempFolder.newFolder("undo_dir")
        File(dir, "renamed_a.txt").writeText("content-A")
        File(dir, "renamed_b.txt").writeText("content-B")

        TransferQueueManager.saveRenameUndo(
            listOf(
                RenameUndoEntry(dir.absolutePath, "orig_a.txt", "renamed_a.txt"),
                RenameUndoEntry(dir.absolutePath, "orig_b.txt", "renamed_b.txt")
            )
        )
        val res = TransferQueueManager.undoLastRename()
        assertTrue(res.isSuccess)
        assertEquals(2, res.getOrThrow())
        assertEquals("content-A", File(dir, "orig_a.txt").readText())
        assertEquals("content-B", File(dir, "orig_b.txt").readText())
        assertNull(TransferQueueManager.lastRenameUndo.value)
    }
}
