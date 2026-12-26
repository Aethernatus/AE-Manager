package com.example.core.tools

import java.io.File

enum class SyncDiffStatus(val label: String) {
    ONLY_LEFT("Hanya di Kiri"),
    ONLY_RIGHT("Hanya di Kanan"),
    SIZE_DIFF("Ukuran Beda"),
    SAME("Identik")
}

data class FolderSyncItem(
    val relativePath: String,
    val leftFile: File?,
    val rightFile: File?,
    val status: SyncDiffStatus,
    val leftSize: Long,
    val rightSize: Long
)

/**
 * Total Commander–style Folder Compare & Sync engine (recursive by relative path + size).
 */
object FolderSyncEngine {

    fun compareDirectories(
        leftRoot: File,
        rightRoot: File,
        includeHidden: Boolean = false,
        includeSame: Boolean = false,
        isCancelled: () -> Boolean = { false }
    ): List<FolderSyncItem> {
        val leftMap = collectRelativeFiles(leftRoot, includeHidden, isCancelled)
        val rightMap = collectRelativeFiles(rightRoot, includeHidden, isCancelled)
        val allKeys = (leftMap.keys + rightMap.keys).sorted()

        val result = ArrayList<FolderSyncItem>(allKeys.size)
        for (rel in allKeys) {
            if (isCancelled()) break
            val lf = leftMap[rel]
            val rf = rightMap[rel]
            val ls = lf?.length() ?: 0L
            val rs = rf?.length() ?: 0L
            val status = when {
                lf != null && rf == null -> SyncDiffStatus.ONLY_LEFT
                lf == null && rf != null -> SyncDiffStatus.ONLY_RIGHT
                ls != rs -> SyncDiffStatus.SIZE_DIFF
                else -> SyncDiffStatus.SAME
            }
            if (status == SyncDiffStatus.SAME && !includeSame) continue
            result.add(FolderSyncItem(rel, lf, rf, status, ls, rs))
        }
        return result
    }

    fun copyDiffToRight(item: FolderSyncItem, rightRoot: File): FileOpResult<File> {
        val src = item.leftFile ?: return FileOpResult.Error("File sumber kiri tidak ada.")
        return try {
            val dest = File(rightRoot, item.relativePath)
            dest.parentFile?.mkdirs()
            src.copyTo(dest, overwrite = true)
            FileOpResult.Success(dest, "Disalin ke kanan: ${item.relativePath}")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal salin ke kanan: ${e.message}")
        }
    }

    fun copyDiffToLeft(item: FolderSyncItem, leftRoot: File): FileOpResult<File> {
        val src = item.rightFile ?: return FileOpResult.Error("File sumber kanan tidak ada.")
        return try {
            val dest = File(leftRoot, item.relativePath)
            dest.parentFile?.mkdirs()
            src.copyTo(dest, overwrite = true)
            FileOpResult.Success(dest, "Disalin ke kiri: ${item.relativePath}")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal salin ke kiri: ${e.message}")
        }
    }

    private fun collectRelativeFiles(
        root: File,
        includeHidden: Boolean,
        isCancelled: () -> Boolean
    ): Map<String, File> {
        if (!root.exists() || !root.isDirectory) return emptyMap()
        val map = LinkedHashMap<String, File>()
        val baseLen = root.canonicalPath.length

        fun walk(dir: File) {
            if (isCancelled()) return
            val children = dir.listFiles() ?: return
            for (entry in children) {
                if (!includeHidden && entry.name.startsWith(".")) continue
                if (entry.isDirectory) {
                    walk(entry)
                } else if (entry.isFile) {
                    val rel = entry.canonicalPath.substring(baseLen).trimStart(File.separatorChar)
                        .replace(File.separatorChar, '/')
                    if (rel.isNotEmpty()) map[rel] = entry
                }
            }
        }
        walk(root)
        return map
    }
}
