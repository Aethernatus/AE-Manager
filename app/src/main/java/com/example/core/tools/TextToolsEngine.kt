package com.example.core.tools

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.w3c.dom.Document
import org.xml.sax.InputSource
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.StringReader
import java.io.StringWriter
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

enum class DiffLineKind {
    EQUAL,
    ADDED,
    REMOVED
}

data class DiffLine(
    val kind: DiffLineKind,
    val leftLineNo: Int?,
    val rightLineNo: Int?,
    val text: String
)

data class TextDiffResult(
    val lines: List<DiffLine>,
    val addedCount: Int,
    val removedCount: Int,
    val equalCount: Int,
    val truncated: Boolean = false
)

data class FileHashResult(
    val md5: String,
    val sha1: String,
    val sha256: String,
    val crc32: String,
    val sizeBytes: Long
)

data class FormatToolResult(
    val output: String,
    val isValid: Boolean,
    val message: String
)

data class RegexMatchHit(
    val lineNumber: Int,
    val columnStart: Int,
    val matchedText: String,
    val linePreview: String
)

/**
 * Pure Kotlin utility engine for LCS line diffing, streaming file/byte hashing,
 * JSON/XML formatting & validation (XXE-safe), and safe Regex text searching.
 */
object TextToolsEngine {

    private const val MAX_DIFF_LINES_FOR_LCS = 600

    fun computeByteHashes(bytes: ByteArray): FileHashResult {
        val md5 = MessageDigest.getInstance("MD5").digest(bytes).toHexLower()
        val sha1 = MessageDigest.getInstance("SHA-1").digest(bytes).toHexLower()
        val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).toHexLower()
        val crc = CRC32().apply { update(bytes) }.value
        return FileHashResult(
            md5 = md5,
            sha1 = sha1,
            sha256 = sha256,
            crc32 = String.format(Locale.US, "%08x", crc),
            sizeBytes = bytes.size.toLong()
        )
    }

    fun computeFileHashes(file: File): FileHashResult {
        val md5Digest = MessageDigest.getInstance("MD5")
        val sha1Digest = MessageDigest.getInstance("SHA-1")
        val sha256Digest = MessageDigest.getInstance("SHA-256")
        val crc32 = CRC32()
        var total = 0L
        BufferedInputStream(FileInputStream(file)).use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md5Digest.update(buf, 0, n)
                sha1Digest.update(buf, 0, n)
                sha256Digest.update(buf, 0, n)
                crc32.update(buf, 0, n)
                total += n
            }
        }
        return FileHashResult(
            md5 = md5Digest.digest().toHexLower(),
            sha1 = sha1Digest.digest().toHexLower(),
            sha256 = sha256Digest.digest().toHexLower(),
            crc32 = String.format(Locale.US, "%08x", crc32.value),
            sizeBytes = total
        )
    }

    fun computeLineDiff(leftText: String, rightText: String, ignoreCase: Boolean = false): TextDiffResult {
        val leftLinesAll = if (leftText.isEmpty()) emptyList() else leftText.replace("\r\n", "\n").split('\n')
        val rightLinesAll = if (rightText.isEmpty()) emptyList() else rightText.replace("\r\n", "\n").split('\n')

        val truncated = leftLinesAll.size > MAX_DIFF_LINES_FOR_LCS || rightLinesAll.size > MAX_DIFF_LINES_FOR_LCS
        val a = leftLinesAll.take(MAX_DIFF_LINES_FOR_LCS)
        val b = rightLinesAll.take(MAX_DIFF_LINES_FOR_LCS)

        val eq: (String, String) -> Boolean = if (ignoreCase) {
            { x, y -> x.equals(y, ignoreCase = true) }
        } else {
            { x, y -> x == y }
        }

        val m = a.size
        val n = b.size
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in m - 1 downTo 0) {
            for (j in n - 1 downTo 0) {
                dp[i][j] = if (eq(a[i], b[j])) {
                    dp[i + 1][j + 1] + 1
                } else {
                    maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
        }

        val result = mutableListOf<DiffLine>()
        var i = 0
        var j = 0
        var added = 0
        var removed = 0
        var equal = 0

        while (i < m && j < n) {
            when {
                eq(a[i], b[j]) -> {
                    result.add(DiffLine(DiffLineKind.EQUAL, i + 1, j + 1, a[i]))
                    equal++
                    i++
                    j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> {
                    result.add(DiffLine(DiffLineKind.REMOVED, i + 1, null, a[i]))
                    removed++
                    i++
                }
                else -> {
                    result.add(DiffLine(DiffLineKind.ADDED, null, j + 1, b[j]))
                    added++
                    j++
                }
            }
        }
        while (i < m) {
            result.add(DiffLine(DiffLineKind.REMOVED, i + 1, null, a[i]))
            removed++
            i++
        }
        while (j < n) {
            result.add(DiffLine(DiffLineKind.ADDED, null, j + 1, b[j]))
            added++
            j++
        }
        return TextDiffResult(
            lines = result,
            addedCount = added,
            removedCount = removed,
            equalCount = equal,
            truncated = truncated
        )
    }

    fun formatJson(raw: String, minify: Boolean = false, indent: Int = 2): FormatToolResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return FormatToolResult("", false, "Masukkan JSON terlebih dahulu.")
        }
        return try {
            val value = JSONTokener(trimmed).nextValue()
            val formatted = when (value) {
                is JSONObject -> if (minify) value.toString() else value.toString(indent)
                is JSONArray -> if (minify) value.toString() else value.toString(indent)
                else -> return FormatToolResult(raw, false, "JSON harus berupa objek {...} atau array [...].")
            }
            FormatToolResult(
                output = formatted,
                isValid = true,
                message = if (minify) "JSON valid & diringkas." else "JSON valid & dirapikan."
            )
        } catch (e: Exception) {
            FormatToolResult(raw, false, "JSON tidak valid: ${e.message ?: "kesalahan sintaks"}")
        }
    }

    fun formatXml(raw: String, minify: Boolean = false): FormatToolResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return FormatToolResult("", false, "Masukkan XML terlebih dahulu.")
        }
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            val builder = factory.newDocumentBuilder()
            val doc: Document = builder.parse(InputSource(StringReader(trimmed)))
            val transformer = TransformerFactory.newInstance().newTransformer().apply {
                setOutputProperty(OutputKeys.ENCODING, "UTF-8")
                setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, if (trimmed.startsWith("<?xml")) "no" else "yes")
                setOutputProperty(OutputKeys.INDENT, if (minify) "no" else "yes")
                if (!minify) {
                    runCatching { setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2") }
                }
            }
            val sw = StringWriter()
            transformer.transform(DOMSource(doc), StreamResult(sw))
            val out = if (minify) {
                sw.toString().replace(Regex(">\\s+<"), "><").trim()
            } else {
                sw.toString().trim()
            }
            FormatToolResult(
                output = out,
                isValid = true,
                message = if (minify) "XML valid & diringkas." else "XML valid & dirapikan."
            )
        } catch (e: Exception) {
            FormatToolResult(raw, false, "XML tidak valid: ${e.message ?: "kesalahan sintaks"}")
        }
    }

    fun searchText(
        text: String,
        pattern: String,
        useRegex: Boolean,
        ignoreCase: Boolean,
        maxHits: Int = 200
    ): Pair<List<RegexMatchHit>, String?> {
        if (pattern.isEmpty() || text.isEmpty()) return emptyList<RegexMatchHit>() to null
        val regex = try {
            val opts = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
            if (useRegex) Regex(pattern, opts) else Regex(Regex.escape(pattern), opts)
        } catch (e: Exception) {
            return emptyList<RegexMatchHit>() to "Pola regex tidak valid: ${e.message}"
        }
        val hits = mutableListOf<RegexMatchHit>()
        val lines = text.split('\n')
        for ((idx, line) in lines.withIndex()) {
            val matches = regex.findAll(line)
            for (m in matches) {
                hits.add(
                    RegexMatchHit(
                        lineNumber = idx + 1,
                        columnStart = m.range.first + 1,
                        matchedText = m.value,
                        linePreview = line.trim().take(120)
                    )
                )
                if (hits.size >= maxHits) return hits to null
            }
        }
        return hits to null
    }

    private fun ByteArray.toHexLower(): String {
        val hex = "0123456789abcdef"
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            out[i * 2] = hex[v ushr 4]
            out[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(out)
    }
}
