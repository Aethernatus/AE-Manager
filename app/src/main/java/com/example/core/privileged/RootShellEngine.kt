package com.example.core.privileged

import com.example.core.tools.FileManagerEngine
import com.example.core.tools.FileOpResult
import com.example.core.tools.ManagedFileEntry
import com.example.core.tools.ManagedFileKind
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

/**
 * Pure-Kotlin Root shell engine using `su -c` with strict POSIX single-quote escaping,
 * timeout protection, and portable `ls -la` parsing (Toybox / BusyBox compatible).
 */
object RootShellEngine {

    private const val DEFAULT_TIMEOUT_SEC = 15L
    private val LS_LINE_REGEX = Regex(
        """^([dlbcsp-][rwxsStT-]{9}[+@.]?)\s+\d+\s+\S+\s+\S+\s+(?:(\d+),\s*\d+|(\d+))\s+(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}(?::\d{2})?|[A-Z][a-z]{2}\s+\d+\s+(?:\d{2}:\d{2}|\d{4}))\s+(.+)$"""
    )

    fun escapeShellArg(value: String): String {
        return "'" + value.replace("'", "'\\''") + "'"
    }

    fun isSuBinaryPresent(): Boolean {
        val candidates = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/magisk/.core/bin/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/ap/bin/su"
        )
        return candidates.any { File(it).exists() }
    }

    fun exec(command: String, timeoutSec: Long = DEFAULT_TIMEOUT_SEC): ShellResult {
        return try {
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(false)
                .start()
            val stdoutBuilder = StringBuilder()
            val stderrBuilder = StringBuilder()
            val outThread = Thread {
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    reader.forEachLine { line -> stdoutBuilder.appendLine(line) }
                }
            }.apply { start() }
            val errThread = Thread {
                BufferedReader(InputStreamReader(process.errorStream)).use { reader ->
                    reader.forEachLine { line -> stderrBuilder.appendLine(line) }
                }
            }.apply { start() }

            val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return ShellResult(-1, stdoutBuilder.toString().trim(), "Timeout perintah root (${timeoutSec}s).")
            }
            outThread.join(1000)
            errThread.join(1000)
            ShellResult(
                exitCode = process.exitValue(),
                stdout = stdoutBuilder.toString().trimEnd(),
                stderr = stderrBuilder.toString().trimEnd()
            )
        } catch (e: Exception) {
            ShellResult(-1, "", e.message ?: "Gagal menjalankan su.")
        }
    }

    fun checkRootAccess(): FileOpResult<String> {
        val res = exec("id", timeoutSec = 10L)
        return if (res.isSuccess && res.stdout.contains("uid=0")) {
            FileOpResult.Success(res.stdout, "Akses Root aktif (uid=0).")
        } else if (res.stderr.isNotBlank()) {
            FileOpResult.Error("Root tidak tersedia atau ditolak: ${res.stderr}")
        } else {
            FileOpResult.Error("Root tidak tersedia atau ditolak oleh manajer root.")
        }
    }

    fun listDirectory(path: String): FileOpResult<List<ManagedFileEntry>> {
        val safeDir = escapeShellArg(path)
        // Prefer numeric ISO date on toybox/GNU ls; fall back to standard ls -la
        val res = exec("LC_ALL=C ls -la --full-time $safeDir 2>/dev/null || LC_ALL=C ls -la $safeDir")
        if (!res.isSuccess) {
            return FileOpResult.Error(res.stderr.ifBlank { "Gagal membaca folder root: $path" })
        }
        val entries = parseLsOutput(path, res.stdout)
        return FileOpResult.Success(entries, "${entries.size} item")
    }

    /**
     * Parses Toybox/BusyBox/GNU `ls -la` output into [ManagedFileEntry] items.
     */
    fun parseLsOutput(baseDir: String, output: String): List<ManagedFileEntry> {
        val normBase = baseDir.trimEnd('/').ifEmpty { "/" }
        val result = mutableListOf<ManagedFileEntry>()
        output.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd()
            if (line.isBlank() || line.startsWith("total ")) return@forEach
            val match = LS_LINE_REGEX.matchEntire(line) ?: return@forEach
            val perms = match.groupValues[1]
            val sizeBytes = match.groupValues[3].toLongOrNull() ?: 0L
            val dateStr = match.groupValues[4]
            val nameWithLink = match.groupValues[5]
            val name = if (perms.startsWith("l") && nameWithLink.contains(" -> ")) {
                nameWithLink.substringBefore(" -> ")
            } else {
                nameWithLink
            }
            if (name == "." || name == "..") return@forEach
            val isDir = perms.startsWith("d") || (perms.startsWith("l") && !name.contains('.'))
            val fullPath = if (normBase == "/") "/$name" else "$normBase/$name"
            val timestamp = parseLsTimestamp(dateStr)
            result.add(
                ManagedFileEntry(
                    key = "root:$fullPath",
                    name = name,
                    absolutePath = fullPath,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else sizeBytes,
                    lastModifiedMillis = timestamp,
                    kind = FileManagerEngine.classifyKind(name, isDir),
                    accessMode = StorageAccessMode.ROOT
                )
            )
        }
        return result
    }

    private fun parseLsTimestamp(raw: String): Long {
        val formats = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "MMM d HH:mm",
            "MMM d yyyy"
        )
        for (fmt in formats) {
            runCatching {
                return SimpleDateFormat(fmt, Locale.US).parse(raw)?.time ?: 0L
            }
        }
        return 0L
    }

    fun copy(srcPath: String, destDir: String): FileOpResult<Unit> {
        val res = exec("cp -rf ${escapeShellArg(srcPath)} ${escapeShellArg(destDir)}/")
        return if (res.isSuccess) FileOpResult.Success(Unit, "Berhasil menyalin (Root).")
        else FileOpResult.Error(res.stderr.ifBlank { "Gagal menyalin via Root." })
    }

    fun move(srcPath: String, destDir: String): FileOpResult<Unit> {
        val res = exec("mv ${escapeShellArg(srcPath)} ${escapeShellArg(destDir)}/")
        return if (res.isSuccess) FileOpResult.Success(Unit, "Berhasil memindahkan (Root).")
        else FileOpResult.Error(res.stderr.ifBlank { "Gagal memindahkan via Root." })
    }

    fun rename(srcPath: String, newName: String): FileOpResult<String> {
        val parent = StoragePermissionHelper.getParentPath(srcPath) ?: "/"
        val target = if (parent == "/") "/$newName" else "$parent/$newName"
        val res = exec("mv ${escapeShellArg(srcPath)} ${escapeShellArg(target)}")
        return if (res.isSuccess) FileOpResult.Success(target, "Nama diubah ke $newName (Root).")
        else FileOpResult.Error(res.stderr.ifBlank { "Gagal mengubah nama via Root." })
    }

    fun delete(path: String): FileOpResult<Unit> {
        if (path.trimEnd('/').isEmpty() || path == "/") {
            return FileOpResult.Error("Menghapus direktori root '/' diblokir demi keamanan.")
        }
        val res = exec("rm -rf ${escapeShellArg(path)}")
        return if (res.isSuccess) FileOpResult.Success(Unit, "Berhasil dihapus (Root).")
        else FileOpResult.Error(res.stderr.ifBlank { "Gagal menghapus via Root." })
    }

    fun mkdir(path: String): FileOpResult<Unit> {
        val res = exec("mkdir -p ${escapeShellArg(path)}")
        return if (res.isSuccess) FileOpResult.Success(Unit, "Folder dibuat (Root).")
        else FileOpResult.Error(res.stderr.ifBlank { "Gagal membuat folder via Root." })
    }

    fun createFile(path: String): FileOpResult<Unit> {
        val res = exec("touch ${escapeShellArg(path)}")
        return if (res.isSuccess) FileOpResult.Success(Unit, "File dibuat (Root).")
        else FileOpResult.Error(res.stderr.ifBlank { "Gagal membuat file via Root." })
    }

    fun chmod(path: String, octalMode: String): FileOpResult<Unit> {
        val clean = octalMode.trim()
        if (!clean.matches(Regex("^[0-7]{3,4}$"))) {
            return FileOpResult.Error("Mode chmod tidak valid. Gunakan angka oktal, contoh: 644 atau 755.")
        }
        val res = exec("chmod $clean ${escapeShellArg(path)}")
        return if (res.isSuccess) FileOpResult.Success(Unit, "Izin diubah ke $clean (Root).")
        else FileOpResult.Error(res.stderr.ifBlank { "Gagal menjalankan chmod." })
    }

    fun stageToCache(remotePath: String, cacheFile: File): FileOpResult<File> {
        cacheFile.parentFile?.mkdirs()
        val res = exec("cp -f ${escapeShellArg(remotePath)} ${escapeShellArg(cacheFile.absolutePath)} && chmod 644 ${escapeShellArg(cacheFile.absolutePath)}")
        return if (res.isSuccess && cacheFile.exists()) {
            FileOpResult.Success(cacheFile, "File disiapkan dari Root.")
        } else {
            FileOpResult.Error(res.stderr.ifBlank { "Gagal menyalin file root ke cache." })
        }
    }

    fun writeBackFromCache(localFile: File, remotePath: String): FileOpResult<Unit> {
        if (!localFile.isFile) return FileOpResult.Error("File sumber lokal tidak ditemukan.")
        val res = exec("cp -f ${escapeShellArg(localFile.absolutePath)} ${escapeShellArg(remotePath)}")
        return if (res.isSuccess) FileOpResult.Success(Unit, "Disimpan kembali ke lokasi Root.")
        else FileOpResult.Error(res.stderr.ifBlank { "Gagal menyimpan kembali ke Root." })
    }

    fun createSymlink(targetPath: String, linkPath: String): FileOpResult<Unit> {
        val res = exec("ln -sfn ${escapeShellArg(targetPath)} ${escapeShellArg(linkPath)}")
        return if (res.isSuccess) FileOpResult.Success(Unit, "Symlink dibuat: $linkPath → $targetPath")
        else FileOpResult.Error(res.stderr.ifBlank { "Gagal membuat symlink." })
    }

    fun readLink(path: String): FileOpResult<String> {
        val res = exec("readlink -f ${escapeShellArg(path)}")
        return if (res.isSuccess && res.stdout.isNotBlank()) FileOpResult.Success(res.stdout.trim(), res.stdout.trim())
        else FileOpResult.Error(res.stderr.ifBlank { "Bukan symlink atau gagal membaca tautan." })
    }

    fun remountRw(mountPoint: String): FileOpResult<Unit> {
        val safeMount = escapeShellArg(mountPoint)
        val res = exec("mount -o rw,remount $safeMount")
        return if (res.isSuccess) {
            FileOpResult.Success(Unit, "Partisi $mountPoint dipasang ulang sebagai Read/Write.")
        } else {
            val detail = res.stderr.ifBlank { res.stdout.ifBlank { "Gagal remount" } }
            FileOpResult.Error("Gagal remount R/W ($mountPoint): $detail. Catatan: partisi sistem modern berformat EROFS / Dynamic Read-Only mungkin tidak bisa ditulis ulang tanpa modul khusus.")
        }
    }
}
