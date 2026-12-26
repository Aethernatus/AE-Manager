package com.example.core.tools

import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.util.regex.Pattern

enum class SearchTargetType {
    ALL,
    FILES_ONLY,
    FOLDERS_ONLY
}

data class SearchQuery(
    val namePattern: String = "",
    val useRegex: Boolean = false,
    val caseSensitive: Boolean = false,
    val extensions: Set<String> = emptySet(),
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
    val contentQuery: String = "",
    val targetType: SearchTargetType = SearchTargetType.ALL,
    val includeHidden: Boolean = false,
    val maxResults: Int = 500,
    val maxContentFileSizeBytes: Long = 8L * 1024L * 1024L
)

data class SearchHit(
    val file: File,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val matchedLineNumber: Int? = null,
    val matchedSnippet: String? = null
)

object RecursiveSearchEngine {

    private val binaryExtensions = setOf(
        "apk", "apks", "apkm", "xapk", "zip", "rar", "7z", "tar", "gz", "bz2", "xz",
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "ico", "mp4", "mkv", "avi", "mov",
        "mp3", "wav", "ogg", "flac", "aac", "m4a", "so", "dex", "arsc", "ttf", "otf",
        "woff", "woff2", "pdf", "db", "sqlite", "sqlite3", "jar", "aab", "class", "o"
    )

    fun search(
        rootDir: File,
        query: SearchQuery,
        isCancelled: () -> Boolean = { false },
        onHit: (SearchHit) -> Unit = {}
    ): List<SearchHit> {
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()

        val normalizedExts = query.extensions
            .map { it.trim().trimStart('.').lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        val nameTrimmed = query.namePattern.trim()
        val compiledNameRegex: Pattern? = if (nameTrimmed.isNotEmpty() && query.useRegex) {
            val flags = if (query.caseSensitive) 0 else Pattern.CASE_INSENSITIVE
            runCatching { Pattern.compile(nameTrimmed, flags) }.getOrNull()
                ?: return emptyList()
        } else null

        val contentTrimmed = query.contentQuery
        val searchContent = contentTrimmed.isNotEmpty()
        val contentPattern: Pattern? = if (searchContent && query.useRegex) {
            val flags = if (query.caseSensitive) 0 else Pattern.CASE_INSENSITIVE
            runCatching { Pattern.compile(contentTrimmed, flags) }.getOrNull()
                ?: return emptyList()
        } else null

        val hits = ArrayList<SearchHit>()
        val stack = ArrayDeque<File>()
        stack.addLast(rootDir)

        while (stack.isNotEmpty() && !isCancelled() && hits.size < query.maxResults) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (entry in children) {
                if (isCancelled() || hits.size >= query.maxResults) break
                if (!query.includeHidden && entry.name.startsWith(".")) continue

                val isDir = entry.isDirectory
                if (isDir && !isSymlink(entry)) {
                    stack.addLast(entry)
                }

                // Target type check
                if (query.targetType == SearchTargetType.FILES_ONLY && isDir) continue
                if (query.targetType == SearchTargetType.FOLDERS_ONLY && !isDir) continue
                if (searchContent && isDir) continue

                // Extension check
                if (normalizedExts.isNotEmpty()) {
                    if (isDir) continue
                    if (entry.extension.lowercase() !in normalizedExts) continue
                }

                // Size check
                val size = if (isDir) 0L else entry.length()
                if (!isDir) {
                    if (query.minSizeBytes != null && size < query.minSizeBytes) continue
                    if (query.maxSizeBytes != null && size > query.maxSizeBytes) continue
                } else if (query.minSizeBytes != null || query.maxSizeBytes != null) {
                    continue
                }

                // Name match check
                if (nameTrimmed.isNotEmpty()) {
                    val nameMatched = if (compiledNameRegex != null) {
                        compiledNameRegex.matcher(entry.name).find()
                    } else {
                        entry.name.contains(nameTrimmed, ignoreCase = !query.caseSensitive)
                    }
                    if (!nameMatched) continue
                }

                // Content search check (if requested)
                if (searchContent) {
                    if (size > query.maxContentFileSizeBytes || !entry.canRead()) continue
                    if (entry.extension.lowercase() in binaryExtensions) continue
                    if (looksBinary(entry)) continue

                    val match = findContentMatch(
                        file = entry,
                        needle = contentTrimmed,
                        regex = contentPattern,
                        caseSensitive = query.caseSensitive,
                        isCancelled = isCancelled
                    ) ?: continue

                    val hit = SearchHit(
                        file = entry,
                        isDirectory = false,
                        sizeBytes = size,
                        lastModified = entry.lastModified(),
                        matchedLineNumber = match.first,
                        matchedSnippet = match.second
                    )
                    hits.add(hit)
                    onHit(hit)
                } else {
                    val hit = SearchHit(
                        file = entry,
                        isDirectory = isDir,
                        sizeBytes = size,
                        lastModified = entry.lastModified()
                    )
                    hits.add(hit)
                    onHit(hit)
                }
            }
        }

        return hits
    }

    private fun findContentMatch(
        file: File,
        needle: String,
        regex: Pattern?,
        caseSensitive: Boolean,
        isCancelled: () -> Boolean
    ): Pair<Int, String>? {
        return runCatching {
            BufferedReader(InputStreamReader(FileInputStream(file), Charset.forName("UTF-8"))).use { reader ->
                var lineNo = 0
                while (!isCancelled()) {
                    val line = reader.readLine() ?: break
                    lineNo++
                    val matched = if (regex != null) {
                        regex.matcher(line).find()
                    } else {
                        line.contains(needle, ignoreCase = !caseSensitive)
                    }
                    if (matched) {
                        val trimmed = line.trim().take(180)
                        return@use lineNo to trimmed
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun looksBinary(file: File): Boolean {
        return runCatching {
            val buf = ByteArray(1024)
            FileInputStream(file).use { input ->
                val read = input.read(buf)
                if (read <= 0) return@use false
                for (i in 0 until read) {
                    if (buf[i].toInt() == 0) return@use true
                }
                false
            }
        }.getOrDefault(true)
    }

    private fun isSymlink(file: File): Boolean = runCatching {
        val parent = file.parentFile?.canonicalFile ?: return false
        val canonical = file.canonicalFile
        canonical.parentFile != parent
    }.getOrDefault(false)
}
