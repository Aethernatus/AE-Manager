package com.example.core.tools

import java.io.File
import java.util.UUID

data class TrashItem(
    val id: String,
    val originalPath: String,
    val originalName: String,
    val storedName: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val deletedAtMillis: Long
)

/**
 * Pure-offline Recycle Bin with a lightweight JSON-like manifest stored inside
 * the app's private trash directory so entries can be restored to their original
 * path or permanently purged without needing any external libraries or API 26+ APIs.
 */
class RecycleBinEngine(private val trashRootDir: File) {

    private val itemsDir: File get() = File(trashRootDir, "items")
    private val indexFile: File get() = File(trashRootDir, "index.tsv")

    @Synchronized
    fun moveToTrash(targets: List<File>): FileOpResult<Int> {
        if (targets.isEmpty()) {
            return FileOpResult.Error("Tidak ada item yang dipilih.")
        }
        return try {
            ensureDirs()
            val index = readIndex().toMutableList()
            var moved = 0
            val failures = mutableListOf<String>()

            for (source in targets) {
                if (!source.exists()) {
                    failures.add(source.name)
                    continue
                }
                val id = UUID.randomUUID().toString()
                val safeName = source.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48)
                val storedName = "${id}_$safeName"
                val dest = File(itemsDir, storedName)
                val isDir = source.isDirectory
                val size = computeSize(source)

                val ok = moveFileOrCopy(source, dest)
                if (ok) {
                    index.add(
                        TrashItem(
                            id = id,
                            originalPath = source.absolutePath,
                            originalName = source.name,
                            storedName = storedName,
                            isDirectory = isDir,
                            sizeBytes = size,
                            deletedAtMillis = System.currentTimeMillis()
                        )
                    )
                    moved++
                } else {
                    failures.add(source.name)
                }
            }

            writeIndex(index)
            if (moved == 0) {
                FileOpResult.Error("Gagal memindahkan item ke Sampah: ${failures.joinToString(", ")}")
            } else if (failures.isEmpty()) {
                FileOpResult.Success(moved, "$moved item dipindahkan ke Sampah.")
            } else {
                FileOpResult.Success(
                    moved,
                    "$moved item dipindahkan ke Sampah (${failures.size} gagal)."
                )
            }
        } catch (e: Exception) {
            FileOpResult.Error("Gagal memindahkan ke Sampah: ${e.message ?: e::class.java.simpleName}")
        }
    }

    @Synchronized
    fun listTrash(): List<TrashItem> {
        ensureDirs()
        val index = readIndex()
        val existing = index.filter { File(itemsDir, it.storedName).exists() }
        if (existing.size != index.size) {
            writeIndex(existing)
        }
        return existing.sortedByDescending { it.deletedAtMillis }
    }

    @Synchronized
    fun restoreItem(id: String): FileOpResult<File> {
        return try {
            ensureDirs()
            val index = readIndex().toMutableList()
            val item = index.firstOrNull { it.id == id }
                ?: return FileOpResult.Error("Item sampah tidak ditemukan.")
            val stored = File(itemsDir, item.storedName)
            if (!stored.exists()) {
                index.removeAll { it.id == id }
                writeIndex(index)
                return FileOpResult.Error("Berkas sampah sudah tidak ada di penyimpanan.")
            }

            var target = File(item.originalPath)
            target.parentFile?.mkdirs()
            if (target.exists()) {
                target = uniqueSibling(target)
            }

            val ok = moveFileOrCopy(stored, target)
            if (!ok) {
                return FileOpResult.Error("Gagal memulihkan ${item.originalName} ke lokasi asal.")
            }

            index.removeAll { it.id == id }
            writeIndex(index)
            FileOpResult.Success(target, "${item.originalName} dipulihkan.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal memulihkan: ${e.message ?: e::class.java.simpleName}")
        }
    }

    @Synchronized
    fun deletePermanently(id: String): FileOpResult<Unit> {
        return try {
            ensureDirs()
            val index = readIndex().toMutableList()
            val item = index.firstOrNull { it.id == id }
                ?: return FileOpResult.Error("Item sampah tidak ditemukan.")
            val stored = File(itemsDir, item.storedName)
            if (stored.exists()) {
                stored.deleteRecursively()
            }
            index.removeAll { it.id == id }
            writeIndex(index)
            FileOpResult.Success(Unit, "${item.originalName} dihapus permanen.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal menghapus permanen: ${e.message ?: e::class.java.simpleName}")
        }
    }

    @Synchronized
    fun emptyTrash(): FileOpResult<Int> {
        return try {
            ensureDirs()
            val count = readIndex().size
            itemsDir.listFiles()?.forEach { it.deleteRecursively() }
            writeIndex(emptyList())
            FileOpResult.Success(count, "Sampah dikosongkan ($count item).")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal mengosongkan sampah: ${e.message ?: e::class.java.simpleName}")
        }
    }

    fun totalTrashSizeBytes(): Long = listTrash().sumOf { it.sizeBytes }

    private fun ensureDirs() {
        if (!trashRootDir.exists()) trashRootDir.mkdirs()
        if (!itemsDir.exists()) itemsDir.mkdirs()
    }

    private fun readIndex(): List<TrashItem> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            indexFile.readLines(Charsets.UTF_8)
                .filter { it.isNotBlank() }
                .mapNotNull { line ->
                    val parts = splitEscapedTsv(line)
                    if (parts.size < 7) return@mapNotNull null
                    TrashItem(
                        id = parts[0],
                        originalPath = parts[1],
                        originalName = parts[2],
                        storedName = parts[3],
                        isDirectory = parts[4] == "1",
                        sizeBytes = parts[5].toLongOrNull() ?: 0L,
                        deletedAtMillis = parts[6].toLongOrNull() ?: 0L
                    )
                }
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(items: List<TrashItem>) {
        ensureDirs()
        val content = buildString {
            for (item in items) {
                append(escapeField(item.id)).append('\t')
                append(escapeField(item.originalPath)).append('\t')
                append(escapeField(item.originalName)).append('\t')
                append(escapeField(item.storedName)).append('\t')
                append(if (item.isDirectory) "1" else "0").append('\t')
                append(item.sizeBytes).append('\t')
                append(item.deletedAtMillis).append('\n')
            }
        }
        val tmp = File(trashRootDir, "index.tsv.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun escapeField(value: String): String =
        value.replace("\\", "\\\\")
            .replace("\t", "\\t")
            .replace("\n", "\\n")
            .replace("\r", "\\r")

    private fun splitEscapedTsv(line: String): List<String> {
        val result = ArrayList<String>(7)
        val current = StringBuilder()
        var escaping = false
        for (ch in line) {
            if (escaping) {
                when (ch) {
                    '\\' -> current.append('\\')
                    't' -> current.append('\t')
                    'n' -> current.append('\n')
                    'r' -> current.append('\r')
                    else -> current.append(ch)
                }
                escaping = false
            } else if (ch == '\\') {
                escaping = true
            } else if (ch == '\t') {
                result.add(current.toString())
                current.setLength(0)
            } else {
                current.append(ch)
            }
        }
        result.add(current.toString())
        return result
    }

    private fun moveFileOrCopy(source: File, dest: File): Boolean {
        if (source.renameTo(dest)) return true
        return try {
            if (source.isDirectory) {
                source.copyRecursively(dest, overwrite = true)
            } else {
                source.copyTo(dest, overwrite = true)
            }
            source.deleteRecursively()
            dest.exists()
        } catch (_: Exception) {
            dest.deleteRecursively()
            false
        }
    }

    private fun uniqueSibling(target: File): File {
        val parent = target.parentFile ?: return target
        val base = if (target.isDirectory) target.name else target.nameWithoutExtension
        val ext = if (target.isDirectory || target.extension.isEmpty()) "" else ".${target.extension}"
        var idx = 1
        while (idx < 10_000) {
            val candidate = File(parent, "${base}_restored_$idx$ext")
            if (!candidate.exists()) return candidate
            idx++
        }
        return File(parent, "${base}_${System.currentTimeMillis()}$ext")
    }

    private fun computeSize(file: File): Long {
        if (!file.isDirectory) return file.length().coerceAtLeast(0L)
        var total = 0L
        file.walkTopDown().forEach { entry ->
            if (entry.isFile) total += entry.length().coerceAtLeast(0L)
        }
        return total
    }
}
