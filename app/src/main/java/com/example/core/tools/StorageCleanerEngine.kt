package com.example.core.tools

import java.io.File
import java.util.Locale

enum class MediaCategory(val label: String) {
    ALL("Semua"),
    IMAGES("Gambar"),
    VIDEOS("Video"),
    AUDIO("Audio"),
    DOCUMENTS("Dokumen"),
    APKS("APK/Split"),
    ARCHIVES("Arsip"),
    CODE("Kode")
}

data class CategoryStat(
    val category: MediaCategory,
    val fileCount: Int,
    val totalBytes: Long
)

data class JunkItem(
    val file: File,
    val reason: String,
    val sizeBytes: Long
)

/**
 * Storage hygiene & dashboard engine:
 * - Storage Dashboard breakdown by category (Images, Video, Audio, Docs, APK, Archives, Code)
 * - Empty Folder Cleaner (safe bottom-up empty folder detector)
 * - Smart Junk & Residual Cleaner (.tmp, .log, .bak, .thumbdata*, 0-byte temp files)
 */
object StorageCleanerEngine {

    private val imageExts = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "heic", "ico")
    private val videoExts = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "flv", "wmv")
    private val audioExts = setOf("mp3", "wav", "ogg", "flac", "aac", "m4a", "opus")
    private val docExts = setOf("pdf", "txt", "md", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "epub")
    private val apkExts = setOf("apk", "apks", "xapk", "apkm", "aab")
    private val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "tbz2", "txz")
    private val codeExts = setOf("xml", "json", "kt", "java", "smali", "sh", "py", "js", "html", "css", "properties", "yml", "yaml", "sql")

    private val junkExtensions = setOf("tmp", "temp", "log", "bak", "old", "cache")

    fun categorize(fileName: String): MediaCategory {
        val ext = fileName.lowercase(Locale.ROOT).substringAfterLast('.', "")
        return when (ext) {
            in imageExts -> MediaCategory.IMAGES
            in videoExts -> MediaCategory.VIDEOS
            in audioExts -> MediaCategory.AUDIO
            in docExts -> MediaCategory.DOCUMENTS
            in apkExts -> MediaCategory.APKS
            in archiveExts -> MediaCategory.ARCHIVES
            in codeExts -> MediaCategory.CODE
            else -> MediaCategory.ALL
        }
    }

    fun scanCategoryDashboard(rootDir: File, isCancelled: () -> Boolean = { false }): List<CategoryStat> {
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()
        val counts = HashMap<MediaCategory, Int>()
        val bytes = HashMap<MediaCategory, Long>()

        val stack = ArrayDeque<File>()
        stack.addLast(rootDir)
        while (stack.isNotEmpty() && !isCancelled()) {
            val dir = stack.removeLast()
            val list = dir.listFiles() ?: continue
            for (entry in list) {
                if (isCancelled()) break
                if (entry.isDirectory) {
                    if (!isSymlink(entry) && !entry.name.startsWith(".")) stack.addLast(entry)
                } else {
                    val cat = categorize(entry.name)
                    if (cat != MediaCategory.ALL) {
                        counts[cat] = (counts[cat] ?: 0) + 1
                        bytes[cat] = (bytes[cat] ?: 0L) + entry.length().coerceAtLeast(0L)
                    }
                }
            }
        }
        return MediaCategory.entries
            .filter { it != MediaCategory.ALL }
            .map { CategoryStat(it, counts[it] ?: 0, bytes[it] ?: 0L) }
    }

    fun findEmptyFolders(
        rootDir: File,
        includeHidden: Boolean = false,
        isCancelled: () -> Boolean = { false }
    ): List<File> {
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()
        val empty = ArrayList<File>()
        val rootCanonical = runCatching { rootDir.canonicalPath }.getOrDefault(rootDir.absolutePath)

        fun check(dir: File): Boolean {
            if (isCancelled()) return false
            val children = dir.listFiles() ?: return false
            var isDirEmpty = true
            for (child in children) {
                if (child.isDirectory) {
                    if (!includeHidden && child.name.startsWith(".")) {
                        isDirEmpty = false
                    } else if (!isSymlink(child)) {
                        val childEmpty = check(child)
                        if (!childEmpty) isDirEmpty = false
                    } else {
                        isDirEmpty = false
                    }
                } else {
                    isDirEmpty = false
                }
            }
            if (isDirEmpty && dir.canonicalPath != rootCanonical) {
                empty.add(dir)
            }
            return isDirEmpty
        }

        check(rootDir)
        // Return deepest first so deleting in order succeeds cleanly.
        return empty.sortedByDescending { it.absolutePath.length }
    }

    fun findJunkFiles(
        rootDir: File,
        includeEmptyFiles: Boolean = true,
        isCancelled: () -> Boolean = { false }
    ): List<JunkItem> {
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()
        val found = ArrayList<JunkItem>()
        val stack = ArrayDeque<File>()
        stack.addLast(rootDir)

        while (stack.isNotEmpty() && !isCancelled()) {
            val dir = stack.removeLast()
            val list = dir.listFiles() ?: continue
            for (entry in list) {
                if (isCancelled()) break
                if (entry.isDirectory) {
                    if (!isSymlink(entry)) stack.addLast(entry)
                } else if (entry.isFile) {
                    val lower = entry.name.lowercase(Locale.ROOT)
                    val ext = lower.substringAfterLast('.', "")
                    val len = entry.length().coerceAtLeast(0L)
                    val reason = when {
                        lower.startsWith(".thumbdata") -> "Cache thumbnail"
                        ext in junkExtensions -> "Berkas sementara (.$ext)"
                        includeEmptyFiles && len == 0L && lower != ".nomedia" -> "File kosong (0 byte)"
                        else -> null
                    }
                    if (reason != null) {
                        found.add(JunkItem(entry, reason, len))
                    }
                }
            }
        }
        return found.sortedByDescending { it.sizeBytes }
    }

    private fun isSymlink(file: File): Boolean = runCatching {
        val parent = file.parentFile?.canonicalFile ?: return false
        file.canonicalFile.parentFile != parent
    }.getOrDefault(false)
}
