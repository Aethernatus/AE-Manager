package com.example.core.tools

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class DiskUsageItem(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val fileCount: Int,
    val lastModified: Long,
    val fractionOfTotal: Float
)

data class DiskUsageReport(
    val rootPath: String,
    val totalBytes: Long,
    val totalFiles: Int,
    val totalFolders: Int,
    val children: List<DiskUsageItem>,
    val largestFiles: List<DiskUsageItem>,
    val scannedAtMillis: Long = System.currentTimeMillis()
)

data class DuplicateGroup(
    val sha256: String,
    val fileSizeBytes: Long,
    val files: List<File>
) {
    val wastedBytes: Long
        get() = if (files.size > 1) fileSizeBytes * (files.size - 1) else 0L
}

data class DuplicateScanProgress(
    val phase: String,
    val scannedFiles: Int,
    val candidateFiles: Int,
    val hashedFiles: Int
)

object StorageAuditEngine {

    fun scanDiskUsage(
        rootDir: File,
        maxLargestFiles: Int = 25,
        isCancelled: () -> Boolean = { false }
    ): DiskUsageReport {
        if (!rootDir.exists() || !rootDir.isDirectory) {
            return DiskUsageReport(
                rootPath = rootDir.absolutePath,
                totalBytes = 0L,
                totalFiles = 0,
                totalFolders = 0,
                children = emptyList(),
                largestFiles = emptyList()
            )
        }

        val immediateChildren = rootDir.listFiles().orEmpty()
        var grandTotalBytes = 0L
        var grandTotalFiles = 0
        var grandTotalFolders = 0

        val rawChildren = ArrayList<DiskUsageItem>(immediateChildren.size)
        val topFiles = ArrayList<DiskUsageItem>()

        for (child in immediateChildren) {
            if (isCancelled()) break
            if (child.isDirectory) {
                grandTotalFolders++
                val stats = measureDirectory(child, topFiles, maxLargestFiles, isCancelled)
                grandTotalBytes += stats.bytes
                grandTotalFiles += stats.files
                grandTotalFolders += stats.folders
                rawChildren.add(
                    DiskUsageItem(
                        path = child.absolutePath,
                        name = child.name,
                        isDirectory = true,
                        sizeBytes = stats.bytes,
                        fileCount = stats.files,
                        lastModified = child.lastModified(),
                        fractionOfTotal = 0f
                    )
                )
            } else {
                val len = child.length().coerceAtLeast(0L)
                grandTotalBytes += len
                grandTotalFiles++
                val item = DiskUsageItem(
                    path = child.absolutePath,
                    name = child.name,
                    isDirectory = false,
                    sizeBytes = len,
                    fileCount = 1,
                    lastModified = child.lastModified(),
                    fractionOfTotal = 0f
                )
                rawChildren.add(item)
                recordLargestFile(topFiles, item, maxLargestFiles)
            }
        }

        val denom = grandTotalBytes.coerceAtLeast(1L).toFloat()
        val sortedChildren = rawChildren
            .map { it.copy(fractionOfTotal = (it.sizeBytes.toFloat() / denom).coerceIn(0f, 1f)) }
            .sortedWith(compareByDescending<DiskUsageItem> { it.sizeBytes }.thenBy { it.name.lowercase() })

        val sortedLargest = topFiles
            .map { it.copy(fractionOfTotal = (it.sizeBytes.toFloat() / denom).coerceIn(0f, 1f)) }
            .sortedByDescending { it.sizeBytes }

        return DiskUsageReport(
            rootPath = rootDir.absolutePath,
            totalBytes = grandTotalBytes,
            totalFiles = grandTotalFiles,
            totalFolders = grandTotalFolders,
            children = sortedChildren,
            largestFiles = sortedLargest
        )
    }

    /**
     * 2-stage duplicate detector:
     * 1) Group files by exact byte size (skipping zero-byte or smaller than minSizeBytes).
     * 2) Hash only size-collision candidates with SHA-256 and emit groups with >= 2 identical files.
     */
    fun findDuplicates(
        rootDir: File,
        minSizeBytes: Long = 1L,
        includeHidden: Boolean = false,
        isCancelled: () -> Boolean = { false },
        onProgress: (DuplicateScanProgress) -> Unit = {}
    ): List<DuplicateGroup> {
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()

        val bySize = HashMap<Long, MutableList<File>>()
        var scannedCount = 0

        val stack = ArrayDeque<File>()
        stack.addLast(rootDir)

        while (stack.isNotEmpty() && !isCancelled()) {
            val dir = stack.removeLast()
            val list = dir.listFiles() ?: continue
            for (entry in list) {
                if (isCancelled()) break
                if (!includeHidden && entry.name.startsWith(".")) continue
                if (entry.isDirectory) {
                    if (!isSymlink(entry)) {
                        stack.addLast(entry)
                    }
                } else if (entry.isFile && entry.canRead()) {
                    val len = entry.length()
                    scannedCount++
                    if (len >= minSizeBytes) {
                        bySize.getOrPut(len) { ArrayList() }.add(entry)
                    }
                    if (scannedCount % 150 == 0) {
                        onProgress(
                            DuplicateScanProgress(
                                phase = "Mengumpulkan ukuran file",
                                scannedFiles = scannedCount,
                                candidateFiles = 0,
                                hashedFiles = 0
                            )
                        )
                    }
                }
            }
        }

        if (isCancelled()) return emptyList()

        val candidateBuckets = bySize.filterValues { it.size > 1 }
        val totalCandidates = candidateBuckets.values.sumOf { it.size }
        var hashedCount = 0
        val groups = ArrayList<DuplicateGroup>()

        for ((size, files) in candidateBuckets) {
            if (isCancelled()) break
            val byHash = HashMap<String, MutableList<File>>()
            for (file in files) {
                if (isCancelled()) break
                val hash = runCatching { sha256(file, isCancelled) }.getOrNull() ?: continue
                byHash.getOrPut(hash) { ArrayList() }.add(file)
                hashedCount++
                if (hashedCount % 10 == 0 || hashedCount == totalCandidates) {
                    onProgress(
                        DuplicateScanProgress(
                            phase = "Membandingkan hash SHA-256",
                            scannedFiles = scannedCount,
                            candidateFiles = totalCandidates,
                            hashedFiles = hashedCount
                        )
                    )
                }
            }
            for ((hash, dupes) in byHash) {
                if (dupes.size > 1) {
                    groups.add(
                        DuplicateGroup(
                            sha256 = hash,
                            fileSizeBytes = size,
                            files = dupes.sortedBy { it.absolutePath.lowercase() }
                        )
                    )
                }
            }
        }

        return groups.sortedByDescending { it.wastedBytes }
    }

    private data class DirStats(val bytes: Long, val files: Int, val folders: Int)

    private fun measureDirectory(
        root: File,
        topFiles: MutableList<DiskUsageItem>,
        maxLargestFiles: Int,
        isCancelled: () -> Boolean
    ): DirStats {
        var bytes = 0L
        var files = 0
        var folders = 0
        val stack = ArrayDeque<File>()
        stack.addLast(root)

        while (stack.isNotEmpty() && !isCancelled()) {
            val current = stack.removeLast()
            val children = current.listFiles() ?: continue
            for (entry in children) {
                if (isCancelled()) break
                if (entry.isDirectory) {
                    if (!isSymlink(entry)) {
                        folders++
                        stack.addLast(entry)
                    }
                } else {
                    val len = entry.length().coerceAtLeast(0L)
                    bytes += len
                    files++
                    if (topFiles.size < maxLargestFiles || len > (topFiles.minOfOrNull { it.sizeBytes } ?: 0L)) {
                        recordLargestFile(
                            topFiles,
                            DiskUsageItem(
                                path = entry.absolutePath,
                                name = entry.name,
                                isDirectory = false,
                                sizeBytes = len,
                                fileCount = 1,
                                lastModified = entry.lastModified(),
                                fractionOfTotal = 0f
                            ),
                            maxLargestFiles
                        )
                    }
                }
            }
        }
        return DirStats(bytes, files, folders)
    }

    private fun recordLargestFile(
        list: MutableList<DiskUsageItem>,
        item: DiskUsageItem,
        maxSize: Int
    ) {
        if (maxSize <= 0 || item.sizeBytes <= 0L) return
        list.add(item)
        if (list.size > maxSize) {
            list.sortByDescending { it.sizeBytes }
            while (list.size > maxSize) {
                list.removeAt(list.lastIndex)
            }
        }
    }

    private fun isSymlink(file: File): Boolean = runCatching {
        val parent = file.parentFile?.canonicalFile ?: return false
        val canonical = file.canonicalFile
        canonical.parentFile != parent
    }.getOrDefault(false)

    internal fun sha256(file: File, isCancelled: () -> Boolean = { false }): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (!isCancelled()) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        if (isCancelled()) {
            throw InterruptedException("Scan dibatalkan")
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
