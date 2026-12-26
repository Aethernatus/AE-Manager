package com.example.core.tools

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val isSystemApp: Boolean,
    val sourceDir: String,
    val splitSourceDirs: List<String>,
    val totalApkSizeBytes: Long,
    val lastUpdateTime: Long
) {
    val isSplitBundle: Boolean get() = splitSourceDirs.isNotEmpty()
}

object AppManagerEngine {

    fun listInstalledApps(
        context: Context,
        includeSystem: Boolean = false
    ): List<InstalledAppInfo> {
        val pm = context.packageManager
        val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }

        val result = ArrayList<InstalledAppInfo>(apps.size)
        for (appInfo in apps) {
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (!includeSystem && isSystem) continue
            val src = appInfo.sourceDir ?: continue
            val srcFile = File(src)
            if (!srcFile.exists()) continue

            val pkgInfo: PackageInfo? = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(appInfo.packageName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(appInfo.packageName, 0)
                }
            }.getOrNull()

            val splits = appInfo.splitSourceDirs
                ?.filter { it.isNotBlank() && File(it).exists() }
                .orEmpty()

            val totalSize = srcFile.length().coerceAtLeast(0L) +
                splits.sumOf { File(it).length().coerceAtLeast(0L) }

            val versionCode = if (pkgInfo != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo.versionCode.toLong()
                }
            } else 0L

            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                .getOrDefault(appInfo.packageName)

            result.add(
                InstalledAppInfo(
                    packageName = appInfo.packageName,
                    label = label,
                    versionName = pkgInfo?.versionName ?: "?",
                    versionCode = versionCode,
                    isSystemApp = isSystem,
                    sourceDir = src,
                    splitSourceDirs = splits,
                    totalApkSizeBytes = totalSize,
                    lastUpdateTime = pkgInfo?.lastUpdateTime ?: 0L
                )
            )
        }

        return result.sortedBy { it.label.lowercase() }
    }

    /**
     * Exports a single standalone `.apk`, or bundles base + split APKs into an `.apks` ZIP
     * compatible with AE Manager's installer and signer.
     */
    fun backupAppToFile(
        app: InstalledAppInfo,
        destDir: File
    ): FileOpResult<File> {
        return try {
            if (!destDir.exists()) destDir.mkdirs()
            val safeLabel = app.label.replace(Regex("[^a-zA-Z0-9._-]"), "_").trim('_').ifEmpty { app.packageName }
            val safeVer = app.versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifEmpty { app.versionCode.toString() }

            if (!app.isSplitBundle) {
                val baseFile = File(app.sourceDir)
                val outFile = uniqueTarget(destDir, "${safeLabel}_${safeVer}", ".apk")
                baseFile.copyTo(outFile, overwrite = true)
                FileOpResult.Success(outFile, "Backup APK selesai: ${outFile.name}")
            } else {
                val outFile = uniqueTarget(destDir, "${safeLabel}_${safeVer}", ".apks")
                ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zos ->
                    // APKs inside .apks are already compressed; STORE keeps backup fast and small.
                    zos.setLevel(Deflater.NO_COMPRESSION)
                    writeFileToZip(zos, File(app.sourceDir), "base.apk")
                    app.splitSourceDirs.forEach { splitPath ->
                        val splitFile = File(splitPath)
                        if (splitFile.exists()) {
                            writeFileToZip(zos, splitFile, splitFile.name)
                        }
                    }
                }
                FileOpResult.Success(
                    outFile,
                    "Backup split APKS selesai (${1 + app.splitSourceDirs.size} file): ${outFile.name}"
                )
            }
        } catch (e: Exception) {
            FileOpResult.Error("Gagal backup ${app.label}: ${e.message ?: e::class.java.simpleName}")
        }
    }

    private fun writeFileToZip(zos: ZipOutputStream, file: File, entryName: String) {
        val entry = ZipEntry(entryName)
        zos.putNextEntry(entry)
        val buffer = ByteArray(64 * 1024)
        BufferedInputStream(FileInputStream(file)).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                zos.write(buffer, 0, read)
            }
        }
        zos.closeEntry()
    }

    private fun uniqueTarget(dir: File, base: String, ext: String): File {
        var candidate = File(dir, "$base$ext")
        var idx = 1
        while (candidate.exists() && idx < 1000) {
            candidate = File(dir, "${base}_$idx$ext")
            idx++
        }
        return candidate
    }
}
