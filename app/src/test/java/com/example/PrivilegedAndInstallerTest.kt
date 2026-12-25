package com.example

import com.example.core.installer.ApkInstallerEngine
import com.example.core.privileged.RootShellEngine
import com.example.core.privileged.ShizukuManager
import com.example.core.privileged.StorageAccessMode
import com.example.core.privileged.StoragePermissionHelper
import com.example.core.tools.ManagedFileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivilegedAndInstallerTest {

    @Test
    fun rootEscapeShellArgPreventsInjection() {
        assertEquals("'/data/local/tmp/my file.txt'", RootShellEngine.escapeShellArg("/data/local/tmp/my file.txt"))
        assertEquals("'/tmp/a'\\''b; rm -rf /'", RootShellEngine.escapeShellArg("/tmp/a'b; rm -rf /"))
    }

    @Test
    fun rootParseLsOutputHandlesIsoAndClassicFormats() {
        val sample = """
            total 16
            drwxr-xr-x 2 root root 4096 2026-12-25 10:15:30 .
            drwxr-xr-x 2 root root 4096 2026-12-25 10:15:30 ..
            drwxr-xr-x 4 root root 4096 2026-12-25 10:20:00 com.example.app
            -rw-r--r-- 1 root root 2048 2026-12-25 10:25:12 config.xml
            -rw-r--r-- 1 system system 512 Dec 25 10:30 base.apk
            lrwxrwxrwx 1 root root 11 2026-12-25 10:26:00 binlink -> /system/bin
        """.trimIndent()

        val entries = RootShellEngine.parseLsOutput("/data/app", sample)
        assertEquals(4, entries.size)

        val dir = entries.first { it.name == "com.example.app" }
        assertTrue(dir.isDirectory)
        assertEquals("/data/app/com.example.app", dir.absolutePath)
        assertEquals(StorageAccessMode.ROOT, dir.accessMode)

        val xml = entries.first { it.name == "config.xml" }
        assertFalse(xml.isDirectory)
        assertEquals(2048L, xml.sizeBytes)
        assertEquals(ManagedFileKind.CODE, xml.kind)

        val apk = entries.first { it.name == "base.apk" }
        assertEquals(512L, apk.sizeBytes)
        assertEquals(ManagedFileKind.APK, apk.kind)

        val link = entries.first { it.name == "binlink" }
        assertEquals("/data/app/binlink", link.absolutePath)
    }

    @Test
    fun shizukuParseDirectoryLinesParsesTabRecords() {
        val lines = listOf(
            "com.game.obb\t1\t0\t1766650000000",
            "patch.obb\t0\t4096\t1766650001000",
            "malformed_line"
        )
        val entries = ShizukuManager.parseDirectoryLines("/storage/emulated/0/Android/obb", lines)
        assertEquals(2, entries.size)
        assertTrue(entries[0].isDirectory)
        assertEquals(StorageAccessMode.SHIZUKU, entries[0].accessMode)
        assertEquals("/storage/emulated/0/Android/obb/patch.obb", entries[1].absolutePath)
        assertEquals(4096L, entries[1].sizeBytes)
    }

    @Test
    fun apkInstallerRecognizesFormatsAndSanitizesSplitNames() {
        assertTrue(ApkInstallerEngine.isInstallableFile("app.apk"))
        assertTrue(ApkInstallerEngine.isInstallableFile("bundle.APKS"))
        assertTrue(ApkInstallerEngine.isInstallableFile("game.xapk"))
        assertTrue(ApkInstallerEngine.isInstallableFile("release.apkm"))
        assertFalse(ApkInstallerEngine.isInstallableFile("notes.txt"))

        assertEquals("split_config.arm64_v8a.apk", ApkInstallerEngine.sanitizeSplitName("splits/../split_config.arm64_v8a.apk", 0))
        assertEquals("base.apk", ApkInstallerEngine.sanitizeSplitName("base.apk", 1))
    }

    @Test
    fun storagePermissionHelperClassifiesPaths() {
        assertTrue(StoragePermissionHelper.isRestrictedAndroidDataPath("/storage/emulated/0/Android/data"))
        assertTrue(StoragePermissionHelper.isRestrictedAndroidDataPath("/storage/emulated/0/Android/obb/com.test"))
        assertTrue(StoragePermissionHelper.isRestrictedAndroidDataPath("/sdcard/Android/data/com.foo"))
        assertFalse(StoragePermissionHelper.isRestrictedAndroidDataPath("/storage/emulated/0/Download"))

        assertTrue(StoragePermissionHelper.isSystemRootPath("/"))
        assertTrue(StoragePermissionHelper.isSystemRootPath("/system/priv-app"))
        assertTrue(StoragePermissionHelper.isSystemRootPath("/data/data"))
        assertFalse(StoragePermissionHelper.isSystemRootPath("/storage/emulated/0/Download"))

        assertNull(StoragePermissionHelper.getParentPath("/"))
        assertEquals("/", StoragePermissionHelper.getParentPath("/data"))
        assertEquals("/storage/emulated/0/Android", StoragePermissionHelper.getParentPath("/storage/emulated/0/Android/data"))
    }
}
