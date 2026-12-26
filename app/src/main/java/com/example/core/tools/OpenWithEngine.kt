package com.example.core.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

enum class InternalOpenHandler(val id: String, val label: String, val description: String) {
    TEXT_EDITOR("text_editor", "Editor Teks", "Buka dan edit sebagai teks/kode"),
    HEX_VIEWER("hex_viewer", "Hex Viewer", "Inspeksi byte biner heksadesimal"),
    IMAGE_VIEWER("image_viewer", "Penampil Gambar", "Zoom & geser gambar lokal"),
    AUDIO_VIDEO("audio_video", "Pemutar Audio / Video", "Putar langsung di dalam aplikasi"),
    FONT_VIEWER("font_viewer", "Penampil Font", "Pratinjau karakter TTF/OTF"),
    PDF_VIEWER("pdf_viewer", "Penampil PDF", "Render halaman dokumen PDF"),
    SQLITE_VIEWER("sqlite_viewer", "Penampil SQLite", "Jelajahi tabel dan isi database"),
    SHELL_SCRIPT("shell_script", "Eksekutor Skrip (.sh)", "Jalankan skrip shell (Standar/Root)"),
    ARCHIVE_BROWSER("archive_browser", "Browser Arsip", "Lihat isi ZIP/TAR/7Z/RAR tanpa ekstrak"),
    APK_INSPECTOR("apk_inspector", "Inspeksi / Sign / Install APK", "Tanda tangan, inspeksi, atau pasang paket"),
    EXIF_METADATA("exif_metadata", "Metadata & EXIF", "Lihat info media atau hapus GPS/EXIF")
}

enum class ExternalForceType(val id: String, val label: String, val mime: String) {
    AUTO("auto", "Otomatis (MIME)", "*/*"),
    TEXT("text", "Buka sebagai Teks", "text/plain"),
    IMAGE("image", "Buka sebagai Gambar", "image/*"),
    AUDIO("audio", "Buka sebagai Audio", "audio/*"),
    VIDEO("video", "Buka sebagai Video", "video/*"),
    ANY("any", "Semua Aplikasi (*/*)", "*/*")
}

object OpenWithEngine {

    private val customMimeMap = mapOf(
        "apk" to "application/vnd.android.package-archive",
        "apks" to "application/octet-stream",
        "apkm" to "application/octet-stream",
        "xapk" to "application/octet-stream",
        "aab" to "application/octet-stream",
        "smali" to "text/plain",
        "xml" to "text/xml",
        "json" to "application/json",
        "yaml" to "text/plain",
        "yml" to "text/plain",
        "toml" to "text/plain",
        "ini" to "text/plain",
        "cfg" to "text/plain",
        "conf" to "text/plain",
        "prop" to "text/plain",
        "sh" to "application/x-sh",
        "bash" to "application/x-sh",
        "py" to "text/x-python",
        "kt" to "text/plain",
        "java" to "text/plain",
        "js" to "application/javascript",
        "ts" to "text/plain",
        "md" to "text/markdown",
        "log" to "text/plain",
        "csv" to "text/csv",
        "sql" to "text/plain",
        "db" to "application/x-sqlite3",
        "sqlite" to "application/x-sqlite3",
        "sqlite3" to "application/x-sqlite3",
        "dex" to "application/octet-stream",
        "so" to "application/octet-stream",
        "arsc" to "application/octet-stream",
        "ttf" to "font/ttf",
        "otf" to "font/otf",
        "woff" to "font/woff",
        "woff2" to "font/woff2",
        "7z" to "application/x-7z-compressed",
        "rar" to "application/vnd.rar",
        "tar" to "application/x-tar",
        "gz" to "application/gzip",
        "tgz" to "application/gzip",
        "bz2" to "application/x-bzip2",
        "xz" to "application/x-xz",
        "zip" to "application/zip",
        "pdf" to "application/pdf",
        "mkv" to "video/x-matroska",
        "webm" to "video/webm",
        "mp4" to "video/mp4",
        "mov" to "video/quicktime",
        "avi" to "video/x-msvideo",
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "flac" to "audio/flac",
        "opus" to "audio/opus",
        "ogg" to "audio/ogg",
        "wav" to "audio/wav",
        "webp" to "image/webp",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "bmp" to "image/bmp",
        "heic" to "image/heic"
    )

    private val textExtensions = setOf(
        "txt", "md", "log", "json", "xml", "smali", "java", "kt", "kts", "gradle",
        "properties", "prop", "ini", "cfg", "conf", "yaml", "yml", "toml", "csv",
        "html", "htm", "css", "js", "ts", "py", "c", "cpp", "h", "hpp", "rs", "go",
        "sql", "sh", "bash", "bat", "cmd", "rc", "pro", "gitignore", "env", "svg"
    )

    private val archiveExtensions = setOf("zip", "jar", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz", "7z", "rar")
    private val apkExtensions = setOf("apk", "apks", "apkm", "xapk", "aab")
    private val imageExtensions = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif")
    private val audioVideoExtensions = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "mp4", "mkv", "mov", "webm", "avi", "3gp")
    private val fontExtensions = setOf("ttf", "otf")
    private val sqliteExtensions = setOf("db", "sqlite", "sqlite3")

    fun detectMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext.isEmpty()) return "application/octet-stream"
        customMimeMap[ext]?.let { return it }
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    fun resolveForceMime(fileName: String, forceType: ExternalForceType): String =
        if (forceType == ExternalForceType.AUTO) detectMimeType(fileName) else forceType.mime

    fun suggestedInternalHandlers(fileName: String): List<InternalOpenHandler> {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val prioritized = mutableListOf<InternalOpenHandler>()
        when {
            ext in apkExtensions -> prioritized.add(InternalOpenHandler.APK_INSPECTOR)
            ext in archiveExtensions -> prioritized.add(InternalOpenHandler.ARCHIVE_BROWSER)
            ext in imageExtensions -> {
                prioritized.add(InternalOpenHandler.IMAGE_VIEWER)
                prioritized.add(InternalOpenHandler.EXIF_METADATA)
            }
            ext in audioVideoExtensions -> {
                prioritized.add(InternalOpenHandler.AUDIO_VIDEO)
                prioritized.add(InternalOpenHandler.EXIF_METADATA)
            }
            ext in fontExtensions -> prioritized.add(InternalOpenHandler.FONT_VIEWER)
            ext == "pdf" -> prioritized.add(InternalOpenHandler.PDF_VIEWER)
            ext in sqliteExtensions -> prioritized.add(InternalOpenHandler.SQLITE_VIEWER)
            ext == "sh" || ext == "bash" -> {
                prioritized.add(InternalOpenHandler.SHELL_SCRIPT)
                prioritized.add(InternalOpenHandler.TEXT_EDITOR)
            }
            ext in textExtensions -> prioritized.add(InternalOpenHandler.TEXT_EDITOR)
        }
        // Always include universal power options so user can open any file in any compatible tool
        listOf(
            InternalOpenHandler.TEXT_EDITOR,
            InternalOpenHandler.HEX_VIEWER,
            InternalOpenHandler.ARCHIVE_BROWSER,
            InternalOpenHandler.EXIF_METADATA,
            InternalOpenHandler.IMAGE_VIEWER,
            InternalOpenHandler.AUDIO_VIDEO,
            InternalOpenHandler.FONT_VIEWER,
            InternalOpenHandler.PDF_VIEWER,
            InternalOpenHandler.SQLITE_VIEWER,
            InternalOpenHandler.SHELL_SCRIPT,
            InternalOpenHandler.APK_INSPECTOR
        ).forEach { handler ->
            if (handler !in prioritized) prioritized.add(handler)
        }
        return prioritized
    }

    fun getFileUri(context: Context, file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return FileProvider.getUriForFile(context, authority, file)
    }

    fun buildExternalViewIntent(
        context: Context,
        file: File,
        forceType: ExternalForceType = ExternalForceType.AUTO,
        title: String = "Buka dengan…"
    ): Intent {
        val uri = getFileUri(context, file)
        val mime = resolveForceMime(file.name, forceType)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return Intent.createChooser(viewIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildShareIntent(context: Context, file: File): Intent {
        val uri = getFileUri(context, file)
        val mime = detectMimeType(file.name)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(shareIntent, "Bagikan ${file.name}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openExternal(
        context: Context,
        file: File,
        forceType: ExternalForceType = ExternalForceType.AUTO
    ): Result<Unit> = runCatching {
        require(file.exists() && file.isFile) { "File tidak ditemukan: ${file.name}" }
        val chooser = buildExternalViewIntent(context, file, forceType)
        context.startActivity(chooser)
    }

    fun shareFile(context: Context, file: File): Result<Unit> = runCatching {
        require(file.exists() && file.isFile) { "File tidak ditemukan: ${file.name}" }
        context.startActivity(buildShareIntent(context, file))
    }

    fun extensionKey(fileName: String): String =
        fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)

    fun parseAssociation(value: String): Pair<String, String>? {
        val idx = value.indexOf(':')
        if (idx <= 0) return null
        return value.substring(0, idx) to value.substring(idx + 1)
    }

    fun encodeInternalAssociation(handler: InternalOpenHandler): String = "internal:${handler.id}"
    fun encodeExternalAssociation(forceType: ExternalForceType): String = "external:${forceType.id}"
}
