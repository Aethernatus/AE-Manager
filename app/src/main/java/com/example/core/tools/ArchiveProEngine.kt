package com.example.core.tools

import net.lingala.zip4j.ZipFile as Zip4jFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

enum class ArchiveFormat(val label: String, val extension: String) {
    ZIP("ZIP", "zip"),
    TAR("TAR", "tar"),
    TAR_GZ("TAR.GZ", "tar.gz"),
    TAR_BZ2("TAR.BZ2", "tar.bz2"),
    TAR_XZ("TAR.XZ", "tar.xz"),
    SEVEN_Z("7Z", "7z")
}

enum class ZipCryptoMode(val label: String) {
    AES_256("AES-256"),
    ZIP_CRYPTO("ZipCrypto")
}

data class ArchiveCreateOptions(
    val format: ArchiveFormat = ArchiveFormat.ZIP,
    val compressionLevel: Int = 6,
    val password: CharArray? = null,
    val zipCryptoMode: ZipCryptoMode = ZipCryptoMode.AES_256,
    val splitVolumeMb: Int = 0
)

/**
 * Pure Java/Kotlin archive engine (ZArchiver / MiXplorer style):
 * - ZIP with AES-256 / ZipCrypto password, split volumes, test integrity, add/remove in-place (zip4j)
 * - TAR, TAR.GZ/TGZ, TAR.BZ2/TBZ2, TAR.XZ/TXZ, GZ, BZ2, XZ create/list/extract (commons-compress + xz)
 * All extraction paths enforce canonical anti-Zip-Slip validation.
 */
object ArchiveProEngine {

    private val TAR_EXTS = setOf("tar", "tgz", "tbz", "tbz2", "txz")
    private val SINGLE_STREAM_EXTS = setOf("gz", "bz2", "xz")
    private val ZIP_EXTS = setOf("zip", "jar", "war", "aar", "apk", "apks", "xapk", "apkm", "aab")

    fun isExtendedArchive(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".tar.gz") ||
            lower.endsWith(".tar.bz2") ||
            lower.endsWith(".tar.xz") ||
            lower.endsWith(".z01") ||
            lower.endsWith(".zip.001") ||
            lower.endsWith(".7z") ||
            lower.endsWith(".rar") ||
            lower.substringAfterLast('.', "") in TAR_EXTS ||
            lower.substringAfterLast('.', "") in SINGLE_STREAM_EXTS ||
            lower.substringAfterLast('.', "") in ZIP_EXTS
    }

    fun isZipArchive(name: String): Boolean {
        val ext = name.lowercase(Locale.ROOT).substringAfterLast('.', "")
        return ext in ZIP_EXTS
    }

    fun isTarFamily(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".tar") ||
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") ||
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz") || lower.endsWith(".tbz2") ||
            lower.endsWith(".tar.xz") || lower.endsWith(".txz")
    }

    fun isSingleCompressedFile(name: String): Boolean {
        if (isTarFamily(name)) return false
        val ext = name.lowercase(Locale.ROOT).substringAfterLast('.', "")
        return ext in SINGLE_STREAM_EXTS
    }

    fun isPasswordProtectedZip(file: File): Boolean {
        if (!isZipArchive(file.name)) return false
        return runCatching { Zip4jFile(file).isEncrypted }.getOrDefault(false)
    }

    fun createArchive(
        sources: List<File>,
        outputFile: File,
        options: ArchiveCreateOptions
    ): FileOpResult<File> {
        val validSources = sources.filter { it.exists() }
        if (validSources.isEmpty()) return FileOpResult.Error("Tidak ada file valid untuk dikompres.")
        outputFile.parentFile?.mkdirs()

        return try {
            when (options.format) {
                ArchiveFormat.ZIP -> createZipWithOptions(validSources, outputFile, options)
                ArchiveFormat.TAR,
                ArchiveFormat.TAR_GZ,
                ArchiveFormat.TAR_BZ2,
                ArchiveFormat.TAR_XZ -> createTarArchive(validSources, outputFile, options.format)
                ArchiveFormat.SEVEN_Z -> ExtendedArchiveEngine.createSevenZ(validSources, outputFile)
            }
        } catch (e: Exception) {
            FileOpResult.Error("Gagal membuat arsip: ${e.message ?: "error tidak diketahui"}")
        } finally {
            options.password?.fill('\u0000')
        }
    }

    private fun createZipWithOptions(
        sources: List<File>,
        outputFile: File,
        options: ArchiveCreateOptions
    ): FileOpResult<File> {
        if (outputFile.exists()) outputFile.delete()
        val hasPass = options.password != null && options.password.isNotEmpty()
        val zip = if (hasPass) Zip4jFile(outputFile, options.password) else Zip4jFile(outputFile)
        val params = ZipParameters().apply {
            if (options.compressionLevel <= 0) {
                compressionMethod = CompressionMethod.STORE
            } else {
                compressionMethod = CompressionMethod.DEFLATE
                compressionLevel = when {
                    options.compressionLevel <= 3 -> CompressionLevel.FAST
                    options.compressionLevel <= 6 -> CompressionLevel.NORMAL
                    else -> CompressionLevel.MAXIMUM
                }
            }
            if (hasPass) {
                isEncryptFiles = true
                if (options.zipCryptoMode == ZipCryptoMode.AES_256) {
                    encryptionMethod = EncryptionMethod.AES
                    aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                } else {
                    encryptionMethod = EncryptionMethod.ZIP_STANDARD
                }
            }
        }
        val splitBytes = if (options.splitVolumeMb > 0) {
            (options.splitVolumeMb.toLong() * 1024L * 1024L).coerceAtLeast(65_536L)
        } else 0L

        if (splitBytes > 0L) {
            val single = sources.firstOrNull()
            if (sources.size == 1 && single != null && single.isDirectory) {
                zip.createSplitZipFileFromFolder(single, params, true, splitBytes)
            } else {
                val filesOnly = sources.flatMap { if (it.isDirectory) it.walkTopDown().filter { f -> f.isFile }.toList() else listOf(it) }
                zip.createSplitZipFile(filesOnly, params, true, splitBytes)
            }
        } else {
            sources.forEach { src ->
                if (src.isDirectory) zip.addFolder(src, params)
                else zip.addFile(src, params)
            }
        }
        val note = buildString {
            append("Arsip ZIP dibuat: ${outputFile.name}")
            if (hasPass) append(" (${options.zipCryptoMode.label})")
            if (splitBytes > 0L) append(" [split ${options.splitVolumeMb}MB]")
        }
        return FileOpResult.Success(outputFile, note)
    }

    private fun createTarArchive(
        sources: List<File>,
        outputFile: File,
        format: ArchiveFormat
    ): FileOpResult<File> {
        BufferedOutputStream(FileOutputStream(outputFile)).use { raw ->
            val wrapped = when (format) {
                ArchiveFormat.TAR -> raw
                ArchiveFormat.TAR_GZ -> GzipCompressorOutputStream(raw)
                ArchiveFormat.TAR_BZ2 -> BZip2CompressorOutputStream(raw)
                ArchiveFormat.TAR_XZ -> XZCompressorOutputStream(raw)
                else -> raw
            }
            TarArchiveOutputStream(wrapped).use { tar ->
                tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                sources.forEach { src -> addFileToTar(tar, src, src.name) }
                tar.finish()
            }
        }
        return FileOpResult.Success(outputFile, "Arsip ${format.label} dibuat: ${outputFile.name}")
    }

    private fun addFileToTar(tar: TarArchiveOutputStream, file: File, entryName: String) {
        val cleanName = entryName.replace('\\', '/')
        if (file.isDirectory) {
            val dirEntry = TarArchiveEntry(file, "$cleanName/")
            tar.putArchiveEntry(dirEntry)
            tar.closeArchiveEntry()
            file.listFiles()?.forEach { child ->
                addFileToTar(tar, child, "$cleanName/${child.name}")
            }
        } else {
            val entry = TarArchiveEntry(file, cleanName)
            tar.putArchiveEntry(entry)
            BufferedInputStream(FileInputStream(file)).use { it.copyTo(tar, 32 * 1024) }
            tar.closeArchiveEntry()
        }
    }

    fun extractArchive(
        archiveFile: File,
        destDir: File,
        password: CharArray? = null
    ): FileOpResult<File> {
        if (!archiveFile.isFile) return FileOpResult.Error("File arsip tidak ditemukan.")
        destDir.mkdirs()
        val baseCanonical = destDir.canonicalPath

        return try {
            when {
                isZipArchive(archiveFile.name) -> {
                    val zip = if (password != null && password.isNotEmpty()) Zip4jFile(archiveFile, password) else Zip4jFile(archiveFile)
                    // Pre-validate every header against Zip-Slip before extraction
                    zip.fileHeaders.forEach { header ->
                        resolveSafeTarget(destDir, baseCanonical, header.fileName)
                    }
                    zip.extractAll(destDir.absolutePath)
                    FileOpResult.Success(destDir, "Diekstrak ke ${destDir.name}")
                }
                isTarFamily(archiveFile.name) -> extractTarFamily(archiveFile, destDir, baseCanonical)
                isSingleCompressedFile(archiveFile.name) -> extractSingleCompressed(archiveFile, destDir, baseCanonical)
                ExtendedArchiveEngine.isSevenZOrRar(archiveFile.name) -> ExtendedArchiveEngine.extractArchive(archiveFile, destDir, password)
                else -> FileOpResult.Error("Format arsip belum didukung: ${archiveFile.extension}")
            }
        } catch (e: Exception) {
            FileOpResult.Error("Gagal mengekstrak ${archiveFile.name}: ${e.message ?: "sandi salah atau file rusak"}")
        } finally {
            password?.fill('\u0000')
        }
    }

    private fun extractTarFamily(archiveFile: File, destDir: File, baseCanonical: String): FileOpResult<File> {
        var count = 0
        BufferedInputStream(FileInputStream(archiveFile)).use { raw ->
            val decompressed = wrapDecompressor(archiveFile.name, raw)
            TarArchiveInputStream(decompressed).use { tar ->
                var entry = tar.nextEntry
                while (entry != null) {
                    val out = resolveSafeTarget(destDir, baseCanonical, entry.name)
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        BufferedOutputStream(FileOutputStream(out)).use { fos ->
                            tar.copyTo(fos, 32 * 1024)
                        }
                        count++
                    }
                    entry = tar.nextEntry
                }
            }
        }
        return FileOpResult.Success(destDir, "$count file diekstrak ke ${destDir.name}")
    }

    private fun extractSingleCompressed(archiveFile: File, destDir: File, baseCanonical: String): FileOpResult<File> {
        val outName = archiveFile.nameWithoutExtension.ifBlank { "output.bin" }
        val out = resolveSafeTarget(destDir, baseCanonical, outName)
        BufferedInputStream(FileInputStream(archiveFile)).use { raw ->
            wrapDecompressor(archiveFile.name, raw).use { input ->
                BufferedOutputStream(FileOutputStream(out)).use { fos ->
                    input.copyTo(fos, 32 * 1024)
                }
            }
        }
        return FileOpResult.Success(out, "Diekstrak menjadi ${out.name}")
    }

    private fun wrapDecompressor(fileName: String, input: InputStream): InputStream {
        val lower = fileName.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") || lower.endsWith(".gz") -> GzipCompressorInputStream(input)
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz") || lower.endsWith(".tbz2") || lower.endsWith(".bz2") -> BZip2CompressorInputStream(input)
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") || lower.endsWith(".xz") -> XZCompressorInputStream(input)
            else -> input
        }
    }

    fun listArchiveEntries(
        archiveFile: File,
        innerPath: String,
        password: CharArray? = null,
        sortMode: FileSortMode = FileSortMode.NAME,
        ascending: Boolean = true,
        query: String = ""
    ): List<ManagedFileEntry> {
        if (ExtendedArchiveEngine.isSevenZOrRar(archiveFile.name)) {
            return ExtendedArchiveEngine.listEntries(archiveFile, innerPath, password, sortMode, ascending, query)
        }
        val normInner = innerPath.replace('\\', '/').trimStart('/').let {
            if (it.isEmpty() || it.endsWith("/")) it else "$it/"
        }
        val filter = query.trim().lowercase(Locale.ROOT)
        val children = linkedMapOf<String, ManagedFileEntry>()

        fun recordEntry(rawPath: String, isDir: Boolean, size: Long, mod: Long) {
            val name = rawPath.replace('\\', '/').trimStart('/')
            if (normInner.isNotEmpty() && !name.startsWith(normInner)) return
            val rest = name.removePrefix(normInner)
            if (rest.isEmpty()) return
            val slash = rest.indexOf('/')
            if (slash >= 0) {
                val folderName = rest.substring(0, slash)
                if (filter.isNotEmpty() && !folderName.lowercase(Locale.ROOT).contains(filter)) return
                val fullInner = "$normInner$folderName/"
                children.putIfAbsent(
                    fullInner,
                    ManagedFileEntry(
                        key = "${archiveFile.absolutePath}::$fullInner",
                        name = folderName,
                        absolutePath = fullInner,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMillis = mod,
                        kind = ManagedFileKind.FOLDER,
                        isInsideArchive = true,
                        archiveFilePath = archiveFile.absolutePath
                    )
                )
            } else {
                if (filter.isNotEmpty() && !rest.lowercase(Locale.ROOT).contains(filter)) return
                children[name] = ManagedFileEntry(
                    key = "${archiveFile.absolutePath}::$name",
                    name = rest,
                    absolutePath = name,
                    isDirectory = isDir,
                    sizeBytes = size.coerceAtLeast(0L),
                    lastModifiedMillis = mod.coerceAtLeast(0L),
                    kind = FileManagerEngine.classifyKind(rest, isDir),
                    isInsideArchive = true,
                    archiveFilePath = archiveFile.absolutePath
                )
            }
        }

        if (isZipArchive(archiveFile.name)) {
            val zip = if (password != null && password.isNotEmpty()) Zip4jFile(archiveFile, password) else Zip4jFile(archiveFile)
            zip.fileHeaders.forEach { h ->
                recordEntry(h.fileName, h.isDirectory, h.uncompressedSize, h.lastModifiedTimeEpoch)
            }
        } else if (isTarFamily(archiveFile.name)) {
            BufferedInputStream(FileInputStream(archiveFile)).use { raw ->
                TarArchiveInputStream(wrapDecompressor(archiveFile.name, raw)).use { tar ->
                    var entry = tar.nextEntry
                    while (entry != null) {
                        recordEntry(entry.name, entry.isDirectory, entry.size, entry.lastModifiedDate?.time ?: 0L)
                        entry = tar.nextEntry
                    }
                }
            }
        }
        return FileManagerEngine.sortEntries(children.values.toList(), sortMode, ascending)
    }

    /**
     * In-place add file(s) directly inside an existing ZIP archive without full extraction.
     */
    fun addFilesToZipInPlace(
        archiveFile: File,
        filesToAdd: List<File>,
        folderInsideZip: String = "",
        password: CharArray? = null
    ): FileOpResult<Unit> {
        if (!isZipArchive(archiveFile.name)) {
            return FileOpResult.Error("Edit isi langsung hanya didukung pada arsip ZIP.")
        }
        return try {
            val hasPass = password != null && password.isNotEmpty()
            val zip = if (hasPass) Zip4jFile(archiveFile, password) else Zip4jFile(archiveFile)
            val params = ZipParameters().apply {
                val root = folderInsideZip.replace('\\', '/').trim('/')
                if (root.isNotEmpty()) rootFolderNameInZip = root
                if (hasPass) {
                    isEncryptFiles = true
                    encryptionMethod = EncryptionMethod.AES
                    aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                }
            }
            filesToAdd.filter { it.exists() }.forEach { f ->
                if (f.isDirectory) zip.addFolder(f, params) else zip.addFile(f, params)
            }
            FileOpResult.Success(Unit, "${filesToAdd.size} item ditambahkan ke ${archiveFile.name}.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal menambah ke ZIP: ${e.message}")
        } finally {
            password?.fill('\u0000')
        }
    }

    /**
     * In-place remove entry from an existing ZIP archive without full extraction.
     */
    fun removeEntryFromZipInPlace(
        archiveFile: File,
        entryPath: String,
        password: CharArray? = null
    ): FileOpResult<Unit> {
        if (!isZipArchive(archiveFile.name)) {
            return FileOpResult.Error("Hapus isi langsung hanya didukung pada arsip ZIP.")
        }
        return try {
            val zip = if (password != null && password.isNotEmpty()) Zip4jFile(archiveFile, password) else Zip4jFile(archiveFile)
            val clean = entryPath.replace('\\', '/').trimStart('/')
            zip.removeFile(clean)
            FileOpResult.Success(Unit, "Entri dihapus dari ${archiveFile.name}.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal menghapus dari ZIP: ${e.message}")
        } finally {
            password?.fill('\u0000')
        }
    }

    fun testZipIntegrity(archiveFile: File, password: CharArray? = null): FileOpResult<String> {
        return try {
            val zip = if (password != null && password.isNotEmpty()) Zip4jFile(archiveFile, password) else Zip4jFile(archiveFile)
            val headers = zip.fileHeaders
            val valid = zip.isValidZipFile
            if (valid) {
                FileOpResult.Success("OK", "Arsip valid: ${headers.size} entri ditemukan.")
            } else {
                FileOpResult.Error("Arsip tidak valid atau korup.")
            }
        } catch (e: Exception) {
            FileOpResult.Error("Uji arsip gagal: ${e.message}")
        } finally {
            password?.fill('\u0000')
        }
    }

    private fun resolveSafeTarget(destDir: File, baseCanonical: String, rawEntryName: String): File {
        val clean = rawEntryName.replace('\\', '/').trimStart('/')
        if (clean.contains("..")) {
            val candidate = File(destDir, clean)
            val canonical = candidate.canonicalPath
            if (canonical != baseCanonical && !canonical.startsWith(baseCanonical + File.separator)) {
                throw SecurityException("Zip-Slip terdeteksi pada entri: $rawEntryName")
            }
            return candidate
        }
        val candidate = File(destDir, clean)
        val canonical = candidate.canonicalPath
        if (canonical != baseCanonical && !canonical.startsWith(baseCanonical + File.separator)) {
            throw SecurityException("Zip-Slip terdeteksi pada entri: $rawEntryName")
        }
        return candidate
    }
}
