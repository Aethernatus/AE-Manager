package com.example.core.tools

import com.github.junrar.Archive
import com.github.junrar.rarfile.FileHeader
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

/**
 * Pure-Java 7z (full list, create, extract with optional password via Commons Compress `SevenZFile`)
 * and RAR v3/v4 (list, extract via `junrar`) archive engine with explicit RAR5 magic-byte detection
 * and strict canonical anti-Zip-Slip validation.
 */
object ExtendedArchiveEngine {

    // RAR5 signature: 52 61 72 21 1A 07 01 00
    private val RAR5_MAGIC = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
    // RAR4/3 signature: 52 61 72 21 1A 07 00
    private val RAR4_MAGIC = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)

    fun isSevenZ(name: String): Boolean = name.lowercase(Locale.ROOT).endsWith(".7z")

    fun isRar(name: String): Boolean = name.lowercase(Locale.ROOT).endsWith(".rar")

    fun isSevenZOrRar(name: String): Boolean = isSevenZ(name) || isRar(name)

    fun isRar5File(file: File): Boolean {
        if (!file.isFile || file.length() < RAR5_MAGIC.size) return false
        return runCatching {
            val header = ByteArray(RAR5_MAGIC.size)
            FileInputStream(file).use { it.read(header) }
            RAR5_MAGIC.indices.all { header[it] == RAR5_MAGIC[it] }
        }.getOrDefault(false)
    }

    fun isRar4File(file: File): Boolean {
        if (!file.isFile || file.length() < RAR4_MAGIC.size) return false
        return runCatching {
            val header = ByteArray(RAR4_MAGIC.size)
            FileInputStream(file).use { it.read(header) }
            RAR4_MAGIC.indices.all { header[it] == RAR4_MAGIC[it] }
        }.getOrDefault(false)
    }

    fun isSevenZPasswordProtected(file: File): Boolean {
        if (!isSevenZ(file.name) || !file.isFile) return false
        return try {
            SevenZFile.Builder().setFile(file).get().use { sz ->
                val entry = sz.nextEntry
                if (entry != null && !entry.isDirectory) {
                    val buf = ByteArray(1)
                    sz.read(buf)
                }
                false
            }
        } catch (_: PasswordRequiredException) {
            true
        } catch (_: Exception) {
            false
        }
    }

    fun createSevenZ(sources: List<File>, outputFile: File): FileOpResult<File> {
        val valid = sources.filter { it.exists() }
        if (valid.isEmpty()) return FileOpResult.Error("Tidak ada berkas valid untuk dikompres ke .7z.")
        return try {
            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()
            SevenZOutputFile(outputFile).use { out ->
                valid.forEach { src -> addFileToSevenZ(out, src, src.name) }
                out.finish()
            }
            FileOpResult.Success(outputFile, "Arsip 7z dibuat: ${outputFile.name}")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal membuat arsip 7z: ${e.message ?: e::class.java.simpleName}")
        }
    }

    private fun addFileToSevenZ(out: SevenZOutputFile, file: File, entryName: String) {
        val clean = entryName.replace('\\', '/')
        if (file.isDirectory) {
            val entry = out.createArchiveEntry(file, "$clean/")
            out.putArchiveEntry(entry)
            out.closeArchiveEntry()
            file.listFiles()?.forEach { child ->
                addFileToSevenZ(out, child, "$clean/${child.name}")
            }
        } else {
            val entry = out.createArchiveEntry(file, clean)
            out.putArchiveEntry(entry)
            FileInputStream(file).use { input ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                }
            }
            out.closeArchiveEntry()
        }
    }

    fun listEntries(
        archiveFile: File,
        innerPath: String,
        password: CharArray? = null,
        sortMode: FileSortMode = FileSortMode.NAME,
        ascending: Boolean = true,
        query: String = ""
    ): List<ManagedFileEntry> {
        if (isRar(archiveFile.name) && isRar5File(archiveFile)) {
            throw UnsupportedOperationException(
                "Berkas berformat RAR5 (proprietary). Saat ini pembaca pure-Java mendukung RAR v3/v4, 7z, ZIP, dan TAR."
            )
        }

        val normInner = innerPath.replace('\\', '/').trimStart('/').let {
            if (it.isEmpty() || it.endsWith("/")) it else "$it/"
        }
        val filter = query.trim().lowercase(Locale.ROOT)
        val children = linkedMapOf<String, ManagedFileEntry>()

        fun record(rawName: String, isDir: Boolean, size: Long, modMillis: Long) {
            val name = rawName.replace('\\', '/').trimStart('/')
            if (normInner.isNotEmpty() && !name.startsWith(normInner)) return
            val rest = name.removePrefix(normInner)
            if (rest.isEmpty()) return
            val slash = rest.indexOf('/')
            if (slash >= 0) {
                val folder = rest.substring(0, slash)
                if (filter.isNotEmpty() && !folder.lowercase(Locale.ROOT).contains(filter)) return
                val fullInner = "$normInner$folder/"
                children.putIfAbsent(
                    fullInner,
                    ManagedFileEntry(
                        key = "${archiveFile.absolutePath}::$fullInner",
                        name = folder,
                        absolutePath = fullInner,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMillis = modMillis.coerceAtLeast(0L),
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
                    lastModifiedMillis = modMillis.coerceAtLeast(0L),
                    kind = FileManagerEngine.classifyKind(rest, isDir),
                    isInsideArchive = true,
                    archiveFilePath = archiveFile.absolutePath
                )
            }
        }

        when {
            isSevenZ(archiveFile.name) -> {
                val builder = SevenZFile.Builder().setFile(archiveFile)
                if (password != null && password.isNotEmpty()) {
                    builder.setPassword(password)
                }
                builder.get().use { sz ->
                    for (entry in sz.entries) {
                        val mod = if (entry.hasLastModifiedDate) entry.lastModifiedDate.time else 0L
                        record(entry.name, entry.isDirectory, entry.size, mod)
                    }
                }
            }
            isRar(archiveFile.name) -> {
                val rar = if (password != null && password.isNotEmpty()) {
                    Archive(archiveFile, String(password))
                } else {
                    Archive(archiveFile)
                }
                rar.use { arch ->
                    if (arch.isEncrypted) {
                        // Headers may still be readable or throw below if password is wrong.
                    }
                    var fh: FileHeader? = arch.nextFileHeader()
                    while (fh != null) {
                        record(
                            fh.fileName,
                            fh.isDirectory,
                            fh.fullUnpackSize,
                            fh.mTime?.time ?: 0L
                        )
                        fh = arch.nextFileHeader()
                    }
                }
            }
        }

        return FileManagerEngine.sortEntries(children.values.toList(), sortMode, ascending)
    }

    fun extractArchive(
        archiveFile: File,
        destDir: File,
        password: CharArray? = null
    ): FileOpResult<File> {
        if (!archiveFile.isFile) return FileOpResult.Error("Berkas arsip tidak ditemukan.")
        if (isRar(archiveFile.name) && isRar5File(archiveFile)) {
            return FileOpResult.Error(
                "Format RAR5 terdeteksi. Ekstraktor pure-Java hanya mendukung RAR v3/v4, 7z, ZIP, dan TAR."
            )
        }
        destDir.mkdirs()
        val baseCanonical = destDir.canonicalPath

        return try {
            when {
                isSevenZ(archiveFile.name) -> extractSevenZ(archiveFile, destDir, baseCanonical, password)
                isRar(archiveFile.name) -> extractRar(archiveFile, destDir, baseCanonical, password)
                else -> FileOpResult.Error("Format arsip tidak dikenali: ${archiveFile.name}")
            }
        } catch (_: PasswordRequiredException) {
            FileOpResult.Error("Arsip .7z ini membutuhkan password.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal mengekstrak ${archiveFile.name}: ${e.message ?: e::class.java.simpleName}")
        } finally {
            password?.fill('\u0000')
        }
    }

    private fun extractSevenZ(
        archiveFile: File,
        destDir: File,
        baseCanonical: String,
        password: CharArray?
    ): FileOpResult<File> {
        val builder = SevenZFile.Builder().setFile(archiveFile)
        if (password != null && password.isNotEmpty()) {
            builder.setPassword(password)
        }
        var count = 0
        val buffer = ByteArray(32 * 1024)
        builder.get().use { sz ->
            var entry = sz.nextEntry
            while (entry != null) {
                val out = resolveSafeTarget(destDir, baseCanonical, entry.name)
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(out)).use { fos ->
                        while (true) {
                            val read = sz.read(buffer)
                            if (read <= 0) break
                            fos.write(buffer, 0, read)
                        }
                    }
                    count++
                }
                entry = sz.nextEntry
            }
        }
        return FileOpResult.Success(destDir, "$count file diekstrak dari 7z ke ${destDir.name}")
    }

    private fun extractRar(
        archiveFile: File,
        destDir: File,
        baseCanonical: String,
        password: CharArray?
    ): FileOpResult<File> {
        val rar = if (password != null && password.isNotEmpty()) {
            Archive(archiveFile, String(password))
        } else {
            Archive(archiveFile)
        }
        var count = 0
        rar.use { arch ->
            var fh: FileHeader? = arch.nextFileHeader()
            while (fh != null) {
                val out = resolveSafeTarget(destDir, baseCanonical, fh.fileName)
                if (fh.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(out)).use { fos ->
                        arch.extractFile(fh, fos)
                    }
                    count++
                }
                fh = arch.nextFileHeader()
            }
        }
        return FileOpResult.Success(destDir, "$count file diekstrak dari RAR ke ${destDir.name}")
    }

    fun extractSingleEntry(
        archiveFile: File,
        entryPath: String,
        destDir: File,
        password: CharArray? = null
    ): File {
        if (isRar(archiveFile.name) && isRar5File(archiveFile)) {
            throw UnsupportedOperationException("Format RAR5 tidak didukung oleh ekstraktor pure-Java.")
        }
        destDir.mkdirs()
        val normTarget = entryPath.replace('\\', '/').trimStart('/')
        val outFile = File(destDir, FileManagerEngine.sanitizeName(normTarget.substringAfterLast('/')))

        when {
            isSevenZ(archiveFile.name) -> {
                val builder = SevenZFile.Builder().setFile(archiveFile)
                if (password != null && password.isNotEmpty()) builder.setPassword(password)
                builder.get().use { sz ->
                    var entry = sz.nextEntry
                    while (entry != null) {
                        val name = entry.name.replace('\\', '/').trimStart('/')
                        if (!entry.isDirectory && name == normTarget) {
                            BufferedOutputStream(FileOutputStream(outFile)).use { fos ->
                                val buf = ByteArray(32 * 1024)
                                while (true) {
                                    val r = sz.read(buf)
                                    if (r <= 0) break
                                    fos.write(buf, 0, r)
                                }
                            }
                            return outFile
                        }
                        entry = sz.nextEntry
                    }
                }
            }
            isRar(archiveFile.name) -> {
                val rar = if (password != null && password.isNotEmpty()) {
                    Archive(archiveFile, String(password))
                } else {
                    Archive(archiveFile)
                }
                rar.use { arch ->
                    var fh: FileHeader? = arch.nextFileHeader()
                    while (fh != null) {
                        val name = fh.fileName.replace('\\', '/').trimStart('/')
                        if (!fh.isDirectory && name == normTarget) {
                            BufferedOutputStream(FileOutputStream(outFile)).use { fos ->
                                arch.extractFile(fh, fos)
                            }
                            return outFile
                        }
                        fh = arch.nextFileHeader()
                    }
                }
            }
        }
        throw IllegalStateException("Entri tidak ditemukan dalam arsip: $entryPath")
    }

    private fun resolveSafeTarget(destDir: File, baseCanonical: String, rawEntryName: String): File {
        val clean = rawEntryName.replace('\\', '/').trimStart('/')
        val candidate = File(destDir, clean)
        val canonical = candidate.canonicalPath
        if (canonical != baseCanonical && !canonical.startsWith(baseCanonical + File.separator)) {
            throw SecurityException("Zip-Slip terdeteksi pada entri: $rawEntryName")
        }
        return candidate
    }
}
