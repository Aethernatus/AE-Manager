package com.example.core.tools

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import com.example.core.privileged.StorageAccessMode
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class ManagedFileKind {
    PARENT,
    FOLDER,
    APK,
    SPLIT_BUNDLE,
    ARCHIVE,
    DEX,
    SO_LIB,
    CODE,
    BINARY,
    ENCRYPTED,
    OTHER
}

enum class FileSortMode(val label: String) {
    NAME("Nama"),
    DATE("Tanggal"),
    SIZE("Ukuran"),
    TYPE("Tipe")
}

data class ManagedFileEntry(
    val key: String,
    val name: String,
    val absolutePath: String, // real file path OR entry path inside archive
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val kind: ManagedFileKind,
    val isInsideArchive: Boolean = false,
    val archiveFilePath: String? = null,
    val safDocumentUri: String? = null,
    val accessMode: StorageAccessMode = StorageAccessMode.STANDARD
)

data class DiskSummary(
    val freeBytes: Long,
    val totalBytes: Long
) {
    fun formatCompact(): String {
        return "${formatCompactBytes(freeBytes)}/${formatCompactBytes(totalBytes)}"
    }
}

sealed class FileOpResult<out T> {
    data class Success<T>(val value: T, val message: String) : FileOpResult<T>()
    data class Error(val message: String) : FileOpResult<Nothing>()
}

fun formatCompactBytes(bytes: Long): String {
    if (bytes <= 0L) return "0B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2fG", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.2fM", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.1fK", kb)
        else -> "${bytes}B"
    }
}

fun formatCompactDate(millis: Long): String {
    if (millis <= 0L) return "-"
    return SimpleDateFormat("yy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}

/**
 * Core dual-pane file manager & MT-style file tools engine.
 * Supports local workspace directories, SAF tree URIs (no broad storage permissions),
 * virtual ZIP/JAR/APK browsing, Zip-Slip safe extract/compress, split/merge,
 * AES-256-GCM encrypt/decrypt, swap names, and file list export.
 */
object FileManagerEngine {

    private val ARCHIVE_EXTS = setOf("zip", "jar", "war", "aar", "apk", "apks", "xapk", "apkm", "aab")
    private val SPLIT_EXTS = setOf("apks", "xapk", "apkm")
    private val CODE_EXTS = setOf(
        "xml", "json", "txt", "smali", "kt", "java", "c", "cpp", "h", "hpp", "rs",
        "properties", "gradle", "kts", "md", "yml", "yaml", "csv", "ini", "cfg", "sh", "pro", "html", "js", "css"
    )
    private val ENC_MAGIC = byteArrayOf('K'.code.toByte(), 'F'.code.toByte(), 'E'.code.toByte(), 'N'.code.toByte(), 'C'.code.toByte(), '1'.code.toByte())
    private const val PBKDF2_ITERATIONS = 120_000
    private const val SALT_LEN = 16
    private const val IV_LEN = 12

    fun classifyKind(name: String, isDirectory: Boolean): ManagedFileKind {
        if (isDirectory) return ManagedFileKind.FOLDER
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            ext == "apk" -> ManagedFileKind.APK
            ext in SPLIT_EXTS -> ManagedFileKind.SPLIT_BUNDLE
            ext in ARCHIVE_EXTS -> ManagedFileKind.ARCHIVE
            ext == "dex" -> ManagedFileKind.DEX
            ext == "so" -> ManagedFileKind.SO_LIB
            ext == "kfenc" -> ManagedFileKind.ENCRYPTED
            ext in CODE_EXTS -> ManagedFileKind.CODE
            ext in setOf("bin", "dat", "arsc", "obb", "pak") -> ManagedFileKind.BINARY
            else -> ManagedFileKind.OTHER
        }
    }

    fun isArchiveFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in ARCHIVE_EXTS
    }

    fun isSplitBundle(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in SPLIT_EXTS
    }

    fun getDefaultWorkspaceRoot(context: Context): File {
        return File(context.filesDir, "mt_workspace").apply {
            if (!exists()) {
                mkdirs()
                File(this, "Projects").mkdirs()
                File(this, "Extracted").mkdirs()
                File(this, "Signed").mkdirs()
                File(this, "Splits").mkdirs()
                File(this, "Backups").mkdirs()
            }
        }
    }

    fun getDiskSummary(dir: File): DiskSummary {
        return runCatching {
            val target = if (dir.exists()) dir else dir.parentFile ?: File("/")
            val stat = StatFs(target.absolutePath)
            DiskSummary(
                freeBytes = stat.availableBytes,
                totalBytes = stat.totalBytes
            )
        }.getOrDefault(DiskSummary(0L, 0L))
    }

    fun listLocalDirectory(
        dir: File,
        sortMode: FileSortMode = FileSortMode.NAME,
        ascending: Boolean = true,
        query: String = "",
        showHidden: Boolean = true
    ): List<ManagedFileEntry> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val filter = query.trim().lowercase(Locale.ROOT)
        val raw = dir.listFiles().orEmpty()
            .filter { f ->
                (showHidden || !f.name.startsWith(".")) &&
                    (filter.isEmpty() || f.name.lowercase(Locale.ROOT).contains(filter))
            }
            .map { f ->
                ManagedFileEntry(
                    key = f.absolutePath,
                    name = f.name,
                    absolutePath = f.absolutePath,
                    isDirectory = f.isDirectory,
                    sizeBytes = if (f.isDirectory) 0L else f.length(),
                    lastModifiedMillis = f.lastModified(),
                    kind = classifyKind(f.name, f.isDirectory)
                )
            }
        return sortEntries(raw, sortMode, ascending)
    }

    fun listArchiveEntries(
        archiveFile: File,
        virtualDirPath: String, // "" for root, "res/values/" etc.
        sortMode: FileSortMode = FileSortMode.NAME,
        ascending: Boolean = true,
        query: String = ""
    ): List<ManagedFileEntry> {
        if (!archiveFile.exists()) return emptyList()
        val prefix = normalizeVirtualDir(virtualDirPath)
        val filter = query.trim().lowercase(Locale.ROOT)
        val children = linkedMapOf<String, ManagedFileEntry>()

        ZipFile(archiveFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val rawName = entry.name.replace('\\', '/').trimStart('/')
                if (rawName.isEmpty() || !rawName.startsWith(prefix)) continue
                val rest = rawName.removePrefix(prefix)
                if (rest.isEmpty()) continue
                val slashIdx = rest.indexOf('/')
                if (slashIdx >= 0) {
                    val folderName = rest.substring(0, slashIdx)
                    if (folderName.isEmpty()) continue
                    if (filter.isNotEmpty() && !folderName.lowercase(Locale.ROOT).contains(filter)) continue
                    val fullFolderPath = "$prefix$folderName/"
                    children.putIfAbsent(
                        fullFolderPath,
                        ManagedFileEntry(
                            key = "${archiveFile.absolutePath}::$fullFolderPath",
                            name = folderName,
                            absolutePath = fullFolderPath,
                            isDirectory = true,
                            sizeBytes = 0L,
                            lastModifiedMillis = entry.time.coerceAtLeast(0L),
                            kind = ManagedFileKind.FOLDER,
                            isInsideArchive = true,
                            archiveFilePath = archiveFile.absolutePath
                        )
                    )
                } else {
                    if (filter.isNotEmpty() && !rest.lowercase(Locale.ROOT).contains(filter)) continue
                    children[rawName] = ManagedFileEntry(
                        key = "${archiveFile.absolutePath}::$rawName",
                        name = rest,
                        absolutePath = rawName,
                        isDirectory = entry.isDirectory,
                        sizeBytes = entry.size.coerceAtLeast(0L),
                        lastModifiedMillis = entry.time.coerceAtLeast(0L),
                        kind = classifyKind(rest, entry.isDirectory),
                        isInsideArchive = true,
                        archiveFilePath = archiveFile.absolutePath
                    )
                }
            }
        }
        return sortEntries(children.values.toList(), sortMode, ascending)
    }

    fun listSafChildren(
        context: Context,
        treeUri: Uri,
        documentId: String? = null,
        sortMode: FileSortMode = FileSortMode.NAME,
        ascending: Boolean = true,
        query: String = ""
    ): List<ManagedFileEntry> {
        val resolver = context.contentResolver
        val parentDocId = documentId ?: DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val filter = query.trim().lowercase(Locale.ROOT)
        val result = mutableListOf<ManagedFileEntry>()
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                val docId = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: docId
                val mime = cursor.getString(mimeIdx) ?: ""
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                if (filter.isNotEmpty() && !name.lowercase(Locale.ROOT).contains(filter)) continue
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                result.add(
                    ManagedFileEntry(
                        key = docUri.toString(),
                        name = name,
                        absolutePath = docId,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else cursor.getLong(sizeIdx).coerceAtLeast(0L),
                        lastModifiedMillis = cursor.getLong(modIdx).coerceAtLeast(0L),
                        kind = classifyKind(name, isDir),
                        safDocumentUri = docUri.toString()
                    )
                )
            }
        }
        return sortEntries(result, sortMode, ascending)
    }

    fun copySafEntryToLocal(context: Context, docUri: Uri, name: String, targetDir: File): File {
        if (!targetDir.exists()) targetDir.mkdirs()
        val dest = resolveUniqueChild(targetDir, sanitizeName(name))
        context.contentResolver.openInputStream(docUri)?.use { input ->
            FileOutputStream(dest).use { out ->
                input.copyTo(out, bufferSize = 32 * 1024)
            }
        } ?: throw IllegalStateException("Tidak dapat membuka file SAF: $name")
        return dest
    }

    fun readArchiveEntryBytes(archiveFile: File, entryPath: String, maxBytes: Int = 32 * 1024 * 1024): ByteArray {
        val clean = entryPath.replace('\\', '/').trimStart('/')
        ZipFile(archiveFile).use { zip ->
            val entry = zip.getEntry(clean) ?: throw IllegalStateException("Entri tidak ditemukan: $clean")
            if (entry.size > maxBytes) {
                throw IllegalStateException("Ukuran entri terlalu besar (${formatCompactBytes(entry.size)}).")
            }
            return zip.getInputStream(entry).use { it.readBytes() }
        }
    }

    fun extractArchiveEntryToFile(archiveFile: File, entryPath: String, destDir: File): File {
        val clean = entryPath.replace('\\', '/').trimStart('/')
        if (!destDir.exists()) destDir.mkdirs()
        val baseCanonical = destDir.canonicalPath
        ZipFile(archiveFile).use { zip ->
            val targetEntry = zip.getEntry(clean)
            if (targetEntry != null && !targetEntry.isDirectory) {
                val outFile = safeResolveChild(destDir, baseCanonical, clean.substringAfterLast('/'))
                zip.getInputStream(targetEntry).use { input ->
                    BufferedOutputStream(FileOutputStream(outFile)).use { out ->
                        input.copyTo(out, bufferSize = 32 * 1024)
                    }
                }
                return outFile
            }
            // Extract virtual directory subtree
            val prefix = normalizeVirtualDir(clean)
            val folderName = prefix.trimEnd('/').substringAfterLast('/').ifEmpty { "extracted" }
            val outRoot = File(destDir, sanitizeName(folderName)).apply { mkdirs() }
            val rootCanonical = outRoot.canonicalPath
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                val raw = e.name.replace('\\', '/').trimStart('/')
                if (!raw.startsWith(prefix)) continue
                val rel = raw.removePrefix(prefix)
                if (rel.isEmpty()) continue
                val target = safeResolveChild(outRoot, rootCanonical, rel)
                if (e.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    zip.getInputStream(e).use { input ->
                        BufferedOutputStream(FileOutputStream(target)).use { out ->
                            input.copyTo(out, bufferSize = 32 * 1024)
                        }
                    }
                }
            }
            return outRoot
        }
    }

    fun extractZip(archiveFile: File, destDir: File): FileOpResult<Int> {
        return try {
            if (!destDir.exists()) destDir.mkdirs()
            val canonicalBase = destDir.canonicalPath
            var count = 0
            ZipFile(archiveFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val clean = entry.name.replace('\\', '/')
                    val target = safeResolveChild(destDir, canonicalBase, clean)
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        zip.getInputStream(entry).use { input ->
                            BufferedOutputStream(FileOutputStream(target)).use { out ->
                                input.copyTo(out, bufferSize = 32 * 1024)
                            }
                        }
                        count++
                    }
                }
            }
            FileOpResult.Success(count, "Berhasil mengekstrak $count file ke ${destDir.name}.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal ekstrak: ${e.message ?: e::class.java.simpleName}")
        }
    }

    fun compressToZip(sources: List<File>, outputZip: File): FileOpResult<File> {
        return try {
            require(sources.isNotEmpty()) { "Pilih minimal 1 file atau folder." }
            outputZip.parentFile?.mkdirs()
            ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
                for (src in sources) {
                    if (!src.exists()) continue
                    if (src.isDirectory) {
                        val rootParent = src.parentFile?.canonicalPath ?: src.canonicalPath
                        src.walkTopDown().forEach { item ->
                            if (item.canonicalPath == outputZip.canonicalPath) return@forEach
                            val rel = item.canonicalPath.removePrefix(rootParent).trimStart(File.separatorChar)
                                .replace(File.separatorChar, '/')
                            if (rel.isEmpty()) return@forEach
                            if (item.isDirectory) {
                                zos.putNextEntry(ZipEntry("$rel/"))
                                zos.closeEntry()
                            } else {
                                zos.putNextEntry(ZipEntry(rel))
                                BufferedInputStream(FileInputStream(item)).use { it.copyTo(zos) }
                                zos.closeEntry()
                            }
                        }
                    } else {
                        if (src.canonicalPath == outputZip.canonicalPath) continue
                        zos.putNextEntry(ZipEntry(src.name))
                        BufferedInputStream(FileInputStream(src)).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
            FileOpResult.Success(outputZip, "Arsip dibuat: ${outputZip.name} (${formatCompactBytes(outputZip.length())}).")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal kompres: ${e.message ?: e::class.java.simpleName}")
        }
    }

    fun createFolder(parentDir: File, name: String): FileOpResult<File> {
        val safe = sanitizeName(name)
        if (safe.isBlank()) return FileOpResult.Error("Nama folder tidak boleh kosong.")
        val target = File(parentDir, safe)
        if (target.exists()) return FileOpResult.Error("Folder '$safe' sudah ada.")
        return if (target.mkdirs()) {
            FileOpResult.Success(target, "Folder '$safe' dibuat.")
        } else {
            FileOpResult.Error("Gagal membuat folder '$safe'.")
        }
    }

    fun createEmptyFile(parentDir: File, name: String): FileOpResult<File> {
        val safe = sanitizeName(name)
        if (safe.isBlank()) return FileOpResult.Error("Nama file tidak boleh kosong.")
        val target = File(parentDir, safe)
        if (target.exists()) return FileOpResult.Error("File '$safe' sudah ada.")
        return runCatching {
            target.createNewFile()
            FileOpResult.Success(target, "File '$safe' dibuat.")
        }.getOrElse { FileOpResult.Error("Gagal membuat file: ${it.message}") }
    }

    fun renameFile(source: File, newName: String): FileOpResult<File> {
        val safe = sanitizeName(newName)
        if (safe.isBlank()) return FileOpResult.Error("Nama baru tidak valid.")
        val dest = File(source.parentFile, safe)
        if (dest.exists()) return FileOpResult.Error("'$safe' sudah ada.")
        return if (source.renameTo(dest)) {
            FileOpResult.Success(dest, "Diubah menjadi '$safe'.")
        } else {
            FileOpResult.Error("Gagal mengganti nama '${source.name}'.")
        }
    }

    fun deleteFileRecursive(target: File): FileOpResult<Unit> {
        if (!target.exists()) return FileOpResult.Error("File tidak ditemukan.")
        return if (target.deleteRecursively()) {
            FileOpResult.Success(Unit, "'${target.name}' dihapus.")
        } else {
            FileOpResult.Error("Gagal menghapus '${target.name}'.")
        }
    }

    fun copyFileOrDir(source: File, targetDir: File): FileOpResult<File> {
        return try {
            if (!targetDir.exists()) targetDir.mkdirs()
            val dest = resolveUniqueChild(targetDir, source.name)
            if (source.isDirectory) {
                source.copyRecursively(dest, overwrite = false)
            } else {
                source.copyTo(dest, overwrite = false)
            }
            FileOpResult.Success(dest, "Disalin ke ${targetDir.name}/${dest.name}.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal menyalin: ${e.message}")
        }
    }

    fun moveFileOrDir(source: File, targetDir: File): FileOpResult<File> {
        return try {
            if (!targetDir.exists()) targetDir.mkdirs()
            val dest = resolveUniqueChild(targetDir, source.name)
            if (source.renameTo(dest)) {
                FileOpResult.Success(dest, "Dipindahkan ke ${targetDir.name}/${dest.name}.")
            } else {
                val copyRes = copyFileOrDir(source, targetDir)
                if (copyRes is FileOpResult.Success) {
                    source.deleteRecursively()
                    FileOpResult.Success(copyRes.value, "Dipindahkan ke ${targetDir.name}/${copyRes.value.name}.")
                } else {
                    copyRes
                }
            }
        } catch (e: Exception) {
            FileOpResult.Error("Gagal memindahkan: ${e.message}")
        }
    }

    fun splitFile(source: File, chunkSizeBytes: Long, outputDir: File = source.parentFile ?: File(".")): FileOpResult<List<File>> {
        if (!source.isFile) return FileOpResult.Error("Pilih file biasa untuk dipecah.")
        if (chunkSizeBytes < 1024L) return FileOpResult.Error("Ukuran bagian minimal 1 KB.")
        return try {
            if (!outputDir.exists()) outputDir.mkdirs()
            val parts = mutableListOf<File>()
            val buf = ByteArray(32 * 1024)
            BufferedInputStream(FileInputStream(source)).use { input ->
                var partIndex = 1
                while (true) {
                    var written = 0L
                    val partFile = File(outputDir, "${source.name}.part$partIndex")
                    var opened = false
                    var out: BufferedOutputStream? = null
                    try {
                        while (written < chunkSizeBytes) {
                            val toRead = minOf(buf.size.toLong(), chunkSizeBytes - written).toInt()
                            val n = input.read(buf, 0, toRead)
                            if (n <= 0) break
                            if (!opened) {
                                out = BufferedOutputStream(FileOutputStream(partFile))
                                opened = true
                            }
                            out!!.write(buf, 0, n)
                            written += n
                        }
                    } finally {
                        out?.close()
                    }
                    if (!opened) break
                    parts.add(partFile)
                    partIndex++
                }
            }
            FileOpResult.Success(parts, "File dipecah menjadi ${parts.size} bagian (.part1..${parts.size}).")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal memecah file: ${e.message}")
        }
    }

    fun mergePartFiles(parts: List<File>, outputFile: File): FileOpResult<File> {
        if (parts.size < 2) return FileOpResult.Error("Pilih minimal 2 file untuk digabung.")
        return try {
            val sorted = parts.sortedWith(compareBy { file ->
                val partNum = Regex("""\.part(\d+)$""", RegexOption.IGNORE_CASE).find(file.name)?.groupValues?.get(1)?.toIntOrNull()
                partNum ?: Int.MAX_VALUE
            })
            outputFile.parentFile?.mkdirs()
            BufferedOutputStream(FileOutputStream(outputFile)).use { out ->
                for (p in sorted) {
                    BufferedInputStream(FileInputStream(p)).use { it.copyTo(out) }
                }
            }
            FileOpResult.Success(outputFile, "${sorted.size} file digabung menjadi ${outputFile.name}.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal menggabung file: ${e.message}")
        }
    }

    fun encryptFileAes(source: File, destFile: File, password: CharArray): FileOpResult<File> {
        if (!source.isFile) return FileOpResult.Error("Pilih file biasa untuk dienkripsi.")
        if (password.isEmpty()) return FileOpResult.Error("Kata sandi tidak boleh kosong.")
        return try {
            val rng = SecureRandom()
            val salt = ByteArray(SALT_LEN).also { rng.nextBytes(it) }
            val iv = ByteArray(IV_LEN).also { rng.nextBytes(it) }
            val key = deriveAesKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            }
            destFile.parentFile?.mkdirs()
            BufferedOutputStream(FileOutputStream(destFile)).use { out ->
                out.write(ENC_MAGIC)
                out.write(salt)
                out.write(iv)
                BufferedInputStream(FileInputStream(source)).use { input ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        val enc = cipher.update(buf, 0, n)
                        if (enc != null) out.write(enc)
                    }
                    out.write(cipher.doFinal())
                }
            }
            FileOpResult.Success(destFile, "Dienkripsi (AES-256-GCM): ${destFile.name}.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal enkripsi: ${e.message}")
        } finally {
            password.fill('\u0000')
        }
    }

    fun decryptFileAes(source: File, destFile: File, password: CharArray): FileOpResult<File> {
        if (!source.isFile) return FileOpResult.Error("File sumber tidak valid.")
        if (password.isEmpty()) return FileOpResult.Error("Kata sandi tidak boleh kosong.")
        return try {
            BufferedInputStream(FileInputStream(source)).use { input ->
                val magic = ByteArray(ENC_MAGIC.size)
                if (input.read(magic) != ENC_MAGIC.size || !magic.contentEquals(ENC_MAGIC)) {
                    return FileOpResult.Error("Format file bukan enkripsi AE Manager (.kfenc).")
                }
                val salt = ByteArray(SALT_LEN)
                val iv = ByteArray(IV_LEN)
                if (input.read(salt) != SALT_LEN || input.read(iv) != IV_LEN) {
                    return FileOpResult.Error("Header file terenkripsi rusak.")
                }
                val key = deriveAesKey(password, salt)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                }
                destFile.parentFile?.mkdirs()
                BufferedOutputStream(FileOutputStream(destFile)).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        val dec = cipher.update(buf, 0, n)
                        if (dec != null) out.write(dec)
                    }
                    out.write(cipher.doFinal())
                }
            }
            FileOpResult.Success(destFile, "Didekripsi: ${destFile.name}.")
        } catch (e: Exception) {
            destFile.delete()
            FileOpResult.Error("Kata sandi salah atau file rusak.")
        } finally {
            password.fill('\u0000')
        }
    }

    fun swapFileNames(fileA: File, fileB: File): FileOpResult<Unit> {
        if (!fileA.exists() || !fileB.exists()) return FileOpResult.Error("Kedua file harus ada.")
        if (fileA.parentFile?.canonicalPath != fileB.parentFile?.canonicalPath) {
            return FileOpResult.Error("Kedua file harus berada di folder yang sama.")
        }
        val parent = fileA.parentFile ?: return FileOpResult.Error("Folder induk tidak valid.")
        val nameA = fileA.name
        val nameB = fileB.name
        val temp = File(parent, ".kfswap_${System.nanoTime()}")
        if (!fileA.renameTo(temp)) return FileOpResult.Error("Gagal menukar nama (langkah 1).")
        val newB = File(parent, nameA)
        if (!fileB.renameTo(newB)) {
            temp.renameTo(File(parent, nameA))
            return FileOpResult.Error("Gagal menukar nama (langkah 2).")
        }
        val newA = File(parent, nameB)
        return if (temp.renameTo(newA)) {
            FileOpResult.Success(Unit, "Nama ditukar: $nameA ↔ $nameB.")
        } else {
            FileOpResult.Error("Gagal menyelesaikan penukaran nama.")
        }
    }

    fun exportFileList(entries: List<ManagedFileEntry>, outputFile: File, asCsv: Boolean = false): FileOpResult<File> {
        return try {
            outputFile.parentFile?.mkdirs()
            val text = buildString {
                if (asCsv) {
                    appendLine("Nama,Tipe,UkuranBytes,Diubah")
                    entries.forEach { e ->
                        val escaped = e.name.replace("\"", "\"\"")
                        appendLine("\"$escaped\",${if (e.isDirectory) "FOLDER" else "FILE"},${e.sizeBytes},${formatCompactDate(e.lastModifiedMillis)}")
                    }
                } else {
                    entries.forEach { e ->
                        val meta = if (e.isDirectory) "<DIR>" else formatCompactBytes(e.sizeBytes)
                        appendLine("${e.name}\t$meta\t${formatCompactDate(e.lastModifiedMillis)}")
                    }
                }
            }
            outputFile.writeText(text, Charsets.UTF_8)
            FileOpResult.Success(outputFile, "Daftar (${entries.size} item) diekspor ke ${outputFile.name}.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal mengekspor daftar: ${e.message}")
        }
    }

    fun sanitizeName(name: String): String {
        return name.trim().replace('/', '_').replace('\\', '_').replace("\u0000", "")
    }

    private fun normalizeVirtualDir(path: String): String {
        val clean = path.replace('\\', '/').trim('/')
        return if (clean.isEmpty()) "" else "$clean/"
    }

    private fun safeResolveChild(baseDir: File, canonicalBase: String, relativePath: String): File {
        val target = File(baseDir, relativePath)
        val canonicalTarget = target.canonicalPath
        if (canonicalTarget != canonicalBase && !canonicalTarget.startsWith(canonicalBase + File.separator)) {
            throw SecurityException("Zip-Slip terdeteksi pada entri: $relativePath")
        }
        return target
    }

    private fun resolveUniqueChild(dir: File, desiredName: String): File {
        val safe = sanitizeName(desiredName)
        var candidate = File(dir, safe)
        if (!candidate.exists()) return candidate
        val dot = safe.lastIndexOf('.')
        val stem = if (dot > 0) safe.substring(0, dot) else safe
        val ext = if (dot > 0) safe.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$i$ext")
            i++
        }
        return candidate
    }

    private fun deriveAesKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(keyBytes, "AES")
    }

    fun sortEntries(
        items: List<ManagedFileEntry>,
        sortMode: FileSortMode,
        ascending: Boolean
    ): List<ManagedFileEntry> {
        val comparator: Comparator<ManagedFileEntry> = when (sortMode) {
            FileSortMode.NAME -> compareBy { it.name.lowercase(Locale.ROOT) }
            FileSortMode.DATE -> compareBy { it.lastModifiedMillis }
            FileSortMode.SIZE -> compareBy { it.sizeBytes }
            FileSortMode.TYPE -> compareBy<ManagedFileEntry> {
                it.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            }.thenBy { it.name.lowercase(Locale.ROOT) }
        }
        val ordered = if (ascending) items.sortedWith(comparator) else items.sortedWith(comparator.reversed())
        val dirs = ordered.filter { it.isDirectory }
        val files = ordered.filter { !it.isDirectory }
        return dirs + files
    }
}
