package com.example.core.installer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.zip.ZipFile

data class InstallStatusEvent(
    val packageName: String?,
    val status: Int,
    val success: Boolean,
    val message: String
)

sealed class InstallStartResult {
    data class Started(val sessionId: Int, val partCount: Int, val label: String) : InstallStartResult()
    data class PermissionNeeded(val settingsIntent: Intent) : InstallStartResult()
    data class Error(val message: String) : InstallStartResult()
}

/**
 * Real Android PackageInstaller.Session engine for single `.apk` and split bundles
 * (`.apks`, `.xapk`, `.apkm`, `.zip` containing APKs).
 */
object ApkInstallerEngine {

    private val SPLIT_BUNDLE_EXTS = setOf("apks", "xapk", "apkm", "zip")
    private const val ACTION_INSTALL_RESULT = "com.example.action.INSTALL_RESULT"

    private val _events = MutableSharedFlow<InstallStatusEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<InstallStatusEvent> = _events.asSharedFlow()

    internal fun emitEvent(event: InstallStatusEvent) {
        _events.tryEmit(event)
    }

    fun isInstallableFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext == "apk" || ext == "apks" || ext == "xapk" || ext == "apkm"
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = "package:${context.packageName}".toUri()
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    /**
     * Installs a single `.apk` or a split bundle (`.apks`, `.xapk`, `.apkm`, `.zip`).
     * Must be called off the main thread (Dispatchers.IO) for large bundles.
     */
    fun installPackageFile(context: Context, file: File): InstallStartResult {
        if (!file.exists() || !file.isFile) {
            return InstallStartResult.Error("File installer tidak ditemukan: ${file.name}")
        }
        if (!canRequestPackageInstalls(context)) {
            return InstallStartResult.PermissionNeeded(createUnknownSourcesSettingsIntent(context))
        }

        val ext = file.extension.lowercase(Locale.ROOT)
        return try {
            val packageInstaller = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                params.setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
            }

            val sessionId = packageInstaller.createSession(params)
            val session = packageInstaller.openSession(sessionId)
            var partCount = 0

            try {
                if (ext in SPLIT_BUNDLE_EXTS) {
                    ZipFile(file).use { zip ->
                        val apkEntries = zip.entries().asSequence()
                            .filter { !it.isDirectory && it.name.lowercase(Locale.ROOT).endsWith(".apk") }
                            .toList()

                        if (apkEntries.isEmpty()) {
                            session.abandon()
                            return InstallStartResult.Error("Tidak ada file .apk di dalam ${file.name}")
                        }

                        apkEntries.forEachIndexed { idx, entry ->
                            val safeName = sanitizeSplitName(entry.name, idx)
                            val expectedSize = if (entry.size > 0L) entry.size else -1L
                            zip.getInputStream(entry).use { input ->
                                session.openWrite(safeName, 0, expectedSize).use { out ->
                                    input.copyTo(out, bufferSize = 64 * 1024)
                                    session.fsync(out)
                                }
                            }
                            partCount++
                        }
                    }
                } else {
                    val expectedSize = file.length().takeIf { it > 0L } ?: -1L
                    FileInputStream(file).use { input ->
                        session.openWrite("base.apk", 0, expectedSize).use { out ->
                            input.copyTo(out, bufferSize = 64 * 1024)
                            session.fsync(out)
                        }
                    }
                    partCount = 1
                }

                val callbackIntent = Intent(context, InstallResultReceiver::class.java).apply {
                    action = ACTION_INSTALL_RESULT
                    putExtra(InstallResultReceiver.EXTRA_FILE_NAME, file.name)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE
                } else {
                    0
                }
                val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
                session.commit(pendingIntent.intentSender)
                InstallStartResult.Started(sessionId, partCount, file.name)
            } catch (e: Exception) {
                runCatching { session.abandon() }
                throw e
            } finally {
                runCatching { session.close() }
            }
        } catch (e: Exception) {
            // Fallback for single APK using system ACTION_VIEW installer
            if (ext == "apk") {
                val fallback = tryOpenSystemInstaller(context, file)
                if (fallback) {
                    return InstallStartResult.Started(-1, 1, file.name)
                }
            }
            InstallStartResult.Error("Gagal memulai instalasi: ${e.message ?: "error tidak diketahui"}")
        }
    }

    private fun tryOpenSystemInstaller(context: Context, apkFile: File): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    internal fun sanitizeSplitName(rawEntryName: String, index: Int): String {
        val base = rawEntryName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (base.isBlank()) "split_$index.apk" else base
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val rawMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val pkgName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)
        val fileName = intent.getStringExtra(EXTRA_FILE_NAME) ?: "APK"

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirmIntent != null) {
                    runCatching {
                        confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(confirmIntent)
                    }.onFailure { err ->
                        ApkInstallerEngine.emitEvent(
                            InstallStatusEvent(pkgName, status, false, "Gagal membuka dialog install: ${err.message}")
                        )
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                ApkInstallerEngine.emitEvent(
                    InstallStatusEvent(pkgName, status, true, "Berhasil menginstal $fileName")
                )
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                ApkInstallerEngine.emitEvent(
                    InstallStatusEvent(pkgName, status, false, "Instalasi $fileName dibatalkan.")
                )
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                ApkInstallerEngine.emitEvent(
                    InstallStatusEvent(pkgName, status, false, "Konflik tanda tangan/versi saat menginstal $fileName.")
                )
            }
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                ApkInstallerEngine.emitEvent(
                    InstallStatusEvent(pkgName, status, false, "APK tidak kompatibel dengan perangkat ini (ABI/SDK).")
                )
            }
            PackageInstaller.STATUS_FAILURE_INVALID -> {
                ApkInstallerEngine.emitEvent(
                    InstallStatusEvent(pkgName, status, false, "File APK/split tidak valid atau korup.")
                )
            }
            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                ApkInstallerEngine.emitEvent(
                    InstallStatusEvent(pkgName, status, false, "Penyimpanan tidak cukup untuk menginstal $fileName.")
                )
            }
            else -> {
                val detail = rawMsg?.takeIf { it.isNotBlank() } ?: "status $status"
                ApkInstallerEngine.emitEvent(
                    InstallStatusEvent(pkgName, status, false, "Instalasi gagal: $detail")
                )
            }
        }
    }

    companion object {
        const val EXTRA_FILE_NAME = "extra_file_name"
    }
}
