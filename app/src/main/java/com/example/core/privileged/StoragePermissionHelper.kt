package com.example.core.privileged

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import java.io.File

enum class StorageAccessMode(val label: String) {
    STANDARD("Standar"),
    SHIZUKU("Shizuku"),
    ROOT("Root")
}

object StoragePermissionHelper {

    fun hasAllFilesAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun createAllFilesAccessSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = "package:${context.packageName}".toUri()
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = "package:${context.packageName}".toUri()
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun openAllFilesAccessSettings(context: Context): Boolean {
        return runCatching {
            context.startActivity(createAllFilesAccessSettingsIntent(context))
            true
        }.getOrElse {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
        }
    }

    fun getExternalStorageRootPath(): String {
        return runCatching {
            Environment.getExternalStorageDirectory().absolutePath
        }.getOrDefault("/storage/emulated/0")
    }

    fun isRestrictedAndroidDataPath(path: String): Boolean {
        val norm = path.replace('\\', '/').trimEnd('/')
        return norm.startsWith("/storage/emulated/0/Android/data") ||
            norm.startsWith("/storage/emulated/0/Android/obb") ||
            norm.startsWith("/sdcard/Android/data") ||
            norm.startsWith("/sdcard/Android/obb")
    }

    fun isSystemRootPath(path: String): Boolean {
        val norm = path.replace('\\', '/')
        return norm == "/" ||
            norm.startsWith("/data") ||
            norm.startsWith("/system") ||
            norm.startsWith("/vendor") ||
            norm.startsWith("/product") ||
            norm.startsWith("/proc") ||
            norm.startsWith("/etc") ||
            norm.startsWith("/apex")
    }

    fun getParentPath(path: String): String? {
        val norm = path.trimEnd('/')
        if (norm.isEmpty() || norm == "/") return null
        val parent = File(norm).parent ?: return "/"
        return parent.ifEmpty { "/" }
    }
}
