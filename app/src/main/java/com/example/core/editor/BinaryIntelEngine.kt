package com.example.core.editor

import org.bouncycastle.util.encoders.Base64
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.InflaterInputStream

enum class DetectedBinaryFormat(val label: String, val badgeColorKey: String) {
    AXML("Android Binary XML (AXML)", "primary"),
    ARSC("Resource Table (ARSC)", "primary"),
    DEX("Dalvik Bytecode (DEX)", "primary"),
    ELF_SO("ELF Native Library (.so)", "warning"),
    SQLITE("SQLite Database", "info"),
    PNG("PNG Image", "success"),
    WEBP("WebP Image", "success"),
    JPEG("JPEG Image", "success"),
    ZIP("ZIP / JAR / APK Archive", "info"),
    GZIP("GZIP Compressed Data", "warning"),
    ZLIB("Zlib Compressed Stream", "warning"),
    BASE64("Base64 Encoded Text", "warning"),
    UTF16_LE("UTF-16LE Text", "success"),
    UTF16_BE("UTF-16BE Text", "success"),
    JSON_TEXT("JSON Text", "success"),
    XML_TEXT("Plain XML Text", "success"),
    PLAIN_TEXT("Plain Text (UTF-8)", "success"),
    BINARY_RAW("Raw Binary Data", "neutral")
}

enum class BinaryEditorMode(val label: String) {
    HEX("Hex"),
    STRINGS("Strings"),
    DECODE("Decode"),
    ELF("ELF .so")
}

enum class TransformEncoding(val label: String) {
    NONE("Tidak ada"),
    GZIP("GZIP"),
    ZLIB("Zlib"),
    BASE64("Base64")
}

data class ExtractedStringItem(
    val offset: Int,
    val byteLength: Int,
    val encoding: String, // "ASCII/UTF-8" or "UTF-16LE"
    val value: String
)

data class ElfMetadata(
    val is64Bit: Boolean,
    val isLittleEndian: Boolean,
    val machineAbi: String,
    val elfType: String,
    val entryPointHex: String,
    val soName: String?,
    val neededLibraries: List<String>,
    val sectionCount: Int
)

data class DataInspectorSnapshot(
    val offset: Int,
    val int8: Int?,
    val uint8: Int?,
    val int16: Int?,
    val uint16: Int?,
    val int32: Int?,
    val int64: Long?,
    val float32: Float?,
    val double64: Double?,
    val utf8Preview: String
)

enum class InspectorValueType(val label: String, val byteWidth: Int, val hint: String) {
    INT8("Int8", 1, "-128 s.d. 127"),
    UINT8("UInt8", 1, "0 s.d. 255"),
    INT16("Int16", 2, "-32768 s.d. 32767"),
    UINT16("UInt16", 2, "0 s.d. 65535"),
    INT32("Int32", 4, "Bilangan bulat 32-bit"),
    UINT32("UInt32", 4, "0 s.d. 4294967295"),
    INT64("Int64", 8, "Bilangan bulat 64-bit"),
    FLOAT32("Float32", 4, "Desimal 32-bit (mis. 3.14)"),
    DOUBLE64("Double64", 8, "Desimal 64-bit (mis. 3.14159)")
}

enum class TextSearchEncoding(val label: String) {
    UTF8("UTF-8"),
    UTF16LE("UTF-16LE")
}

data class BinaryInspectionResult(
    val format: DetectedBinaryFormat,
    val recommendedMode: BinaryEditorMode,
    val explanation: String,
    val transformEncoding: TransformEncoding,
    val decodedPreviewText: String?,
    val elfMetadata: ElfMetadata?,
    val strings: List<ExtractedStringItem>
)

sealed class PatchResult {
    data class Success(val updatedBytes: ByteArray, val note: String) : PatchResult()
    data class Error(val message: String) : PatchResult()
}

/**
 * Solves the raw binary "Qwksos..." problem by auto-detecting file headers,
 * extracting readable ASCII/UTF-16LE strings with exact offsets for safe
 * in-place patching, inspecting ELF (.so) headers/dependencies, translating
 * bytes via Data Inspector, and round-tripping GZIP / Zlib / Base64 streams.
 */
object BinaryIntelEngine {

    private const val MAX_EXTRACTED_STRINGS = 2000
    private const val MIN_STRING_LEN = 4

    fun inspect(bytes: ByteArray, fileName: String = ""): BinaryInspectionResult {
        val format = detectFormat(bytes, fileName)
        val elfInfo = if (format == DetectedBinaryFormat.ELF_SO) parseElfHeader(bytes) else null

        var transform = TransformEncoding.NONE
        var decodedText: String? = null

        when (format) {
            DetectedBinaryFormat.GZIP -> {
                val out = tryDecompressGzip(bytes)
                if (out != null && looksMostlyReadable(out)) {
                    transform = TransformEncoding.GZIP
                    decodedText = String(out, Charsets.UTF_8)
                }
            }
            DetectedBinaryFormat.ZLIB -> {
                val out = tryDecompressZlib(bytes)
                if (out != null && looksMostlyReadable(out)) {
                    transform = TransformEncoding.ZLIB
                    decodedText = String(out, Charsets.UTF_8)
                }
            }
            DetectedBinaryFormat.BASE64 -> {
                val out = tryDecodeBase64(bytes)
                if (out != null && looksMostlyReadable(out)) {
                    transform = TransformEncoding.BASE64
                    decodedText = String(out, Charsets.UTF_8)
                }
            }
            DetectedBinaryFormat.UTF16_LE -> {
                decodedText = String(bytes.drop(2).toByteArray(), Charsets.UTF_16LE)
            }
            DetectedBinaryFormat.UTF16_BE -> {
                decodedText = String(bytes.drop(2).toByteArray(), Charsets.UTF_16BE)
            }
            DetectedBinaryFormat.JSON_TEXT,
            DetectedBinaryFormat.XML_TEXT,
            DetectedBinaryFormat.PLAIN_TEXT -> {
                decodedText = String(bytes, Charsets.UTF_8)
            }
            else -> Unit
        }

        val strings = if (bytes.size <= 4_000_000) {
            extractStrings(bytes)
        } else {
            extractStrings(bytes.copyOfRange(0, 2_000_000))
        }

        val recommended = when {
            format == DetectedBinaryFormat.ELF_SO -> BinaryEditorMode.ELF
            decodedText != null && transform != TransformEncoding.NONE -> BinaryEditorMode.DECODE
            strings.size >= 3 && format == DetectedBinaryFormat.BINARY_RAW -> BinaryEditorMode.STRINGS
            else -> BinaryEditorMode.HEX
        }

        return BinaryInspectionResult(
            format = format,
            recommendedMode = recommended,
            explanation = explainFormat(format, transform, strings.size),
            transformEncoding = transform,
            decodedPreviewText = decodedText,
            elfMetadata = elfInfo,
            strings = strings
        )
    }

    fun detectFormat(bytes: ByteArray, fileName: String = ""): DetectedBinaryFormat {
        if (bytes.isEmpty()) return DetectedBinaryFormat.PLAIN_TEXT

        // Magic byte checks
        if (startsWith(bytes, 0x03, 0x00, 0x08, 0x00)) return DetectedBinaryFormat.AXML
        if (startsWith(bytes, 0x02, 0x00, 0x0C, 0x00)) return DetectedBinaryFormat.ARSC
        if (bytes.size >= 8 && bytes[0] == 'd'.code.toByte() && bytes[1] == 'e'.code.toByte() && bytes[2] == 'x'.code.toByte() && bytes[3] == '\n'.code.toByte()) {
            return DetectedBinaryFormat.DEX
        }
        if (startsWith(bytes, 0x7F, 0x45, 0x4C, 0x46)) return DetectedBinaryFormat.ELF_SO
        if (bytes.size >= 16 && String(bytes, 0, 15, Charsets.US_ASCII) == "SQLite format 3") {
            return DetectedBinaryFormat.SQLITE
        }
        if (startsWith(bytes, 0x89, 0x50, 0x4E, 0x47)) return DetectedBinaryFormat.PNG
        if (bytes.size >= 12 &&
            String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
        ) {
            return DetectedBinaryFormat.WEBP
        }
        if (startsWith(bytes, 0xFF, 0xD8, 0xFF)) return DetectedBinaryFormat.JPEG
        if (startsWith(bytes, 0x50, 0x4B, 0x03, 0x04)) return DetectedBinaryFormat.ZIP
        if (startsWith(bytes, 0x1F, 0x8B)) return DetectedBinaryFormat.GZIP
        if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0x78 &&
            ((bytes[1].toInt() and 0xFF) in setOf(0x01, 0x5E, 0x9C, 0xDA)) &&
            tryDecompressZlib(bytes) != null
        ) {
            return DetectedBinaryFormat.ZLIB
        }
        if (startsWith(bytes, 0xFF, 0xFE)) return DetectedBinaryFormat.UTF16_LE
        if (startsWith(bytes, 0xFE, 0xFF)) return DetectedBinaryFormat.UTF16_BE

        if (looksMostlyReadable(bytes)) {
            val sample = String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8).trim()
            if ((sample.startsWith("{") && sample.contains(":")) || (sample.startsWith("[") && sample.contains("{"))) {
                return DetectedBinaryFormat.JSON_TEXT
            }
            if (sample.startsWith("<?xml") || (sample.startsWith("<") && sample.contains(">"))) {
                return DetectedBinaryFormat.XML_TEXT
            }
            if (looksLikeBase64(sample) && tryDecodeBase64(bytes) != null) {
                return DetectedBinaryFormat.BASE64
            }
            return DetectedBinaryFormat.PLAIN_TEXT
        }

        if (fileName.lowercase(Locale.ROOT).endsWith(".so")) {
            return DetectedBinaryFormat.ELF_SO
        }
        return DetectedBinaryFormat.BINARY_RAW
    }

    private fun explainFormat(format: DetectedBinaryFormat, transform: TransformEncoding, stringCount: Int): String {
        return when {
            format == DetectedBinaryFormat.ELF_SO ->
                "Library native C/C++ terkompilasi (ELF). Tidak bisa di-compile ulang dari sumber di ponsel, tetapi bisa diinspeksi, di-patch string/hex secara aman in-place, atau diganti."
            transform == TransformEncoding.GZIP ->
                "Data ini terkompresi GZIP sehingga terlihat acak di viewer biasa. Gunakan tab Decode untuk membaca & mengedit isinya lalu kompres ulang otomatis."
            transform == TransformEncoding.ZLIB ->
                "Data ini terkompresi Zlib sehingga tampak acak. Buka tab Decode untuk mengedit teks aslinya lalu kompres ulang otomatis."
            transform == TransformEncoding.BASE64 ->
                "Teks terenkode Base64 terdeteksi. Buka tab Decode untuk mengedit isi asli lalu encode ulang otomatis."
            format == DetectedBinaryFormat.AXML ->
                "Ini adalah Android Binary XML terkompilasi. Gunakan AXML Editor untuk membaca dan mengedit XML dengan rapi."
            format == DetectedBinaryFormat.ARSC ->
                "Ini adalah tabel resource biner Android (resources.arsc). Gunakan ARSC Editor untuk mengedit string secara aman."
            format == DetectedBinaryFormat.DEX ->
                "Bytecode Dalvik (DEX) terdeteksi. Buka di DEX Studio untuk mengedit string pool atau disassemble Smali."
            format == DetectedBinaryFormat.BINARY_RAW ->
                "Biner mentah — inilah alasan tampil acak (seperti \"Qwksos...\"). Ditemukan $stringCount string terbaca; gunakan tab Strings untuk edit aman atau Hex + Data Inspector."
            else -> "Format ${format.label} terdeteksi."
        }
    }

    fun extractStrings(bytes: ByteArray, minLen: Int = MIN_STRING_LEN): List<ExtractedStringItem> {
        val result = mutableListOf<ExtractedStringItem>()

        // 1. ASCII / printable UTF-8 scan
        var i = 0
        while (i < bytes.size && result.size < MAX_EXTRACTED_STRINGS) {
            if (isPrintableAscii(bytes[i])) {
                val start = i
                while (i < bytes.size && isPrintableAscii(bytes[i])) i++
                val len = i - start
                if (len >= minLen) {
                    val str = String(bytes, start, len, Charsets.US_ASCII)
                    result.add(ExtractedStringItem(start, len, "ASCII", str))
                }
            } else {
                i++
            }
        }

        // 2. UTF-16LE scan (common inside Windows/Unity/Android binary assets)
        var j = 0
        while (j + 1 < bytes.size && result.size < MAX_EXTRACTED_STRINGS) {
            if (isPrintableAscii(bytes[j]) && bytes[j + 1] == 0.toByte()) {
                val start = j
                val sb = StringBuilder()
                while (j + 1 < bytes.size && isPrintableAscii(bytes[j]) && bytes[j + 1] == 0.toByte()) {
                    sb.append(bytes[j].toInt().toChar())
                    j += 2
                }
                if (sb.length >= minLen) {
                    result.add(ExtractedStringItem(start, sb.length * 2, "UTF-16LE", sb.toString()))
                }
            } else {
                j++
            }
        }

        return result.sortedBy { it.offset }.take(MAX_EXTRACTED_STRINGS)
    }

    /**
     * Patches a string back into a binary byte array.
     * In safe in-place mode, the new string cannot exceed the original byte slot
     * (shorter values are zero-padded with `0x00`), keeping offsets in `.so` and
     * structured `.bin` files completely intact.
     */
    fun patchString(
        bytes: ByteArray,
        item: ExtractedStringItem,
        newValue: String,
        allowResize: Boolean = false
    ): PatchResult {
        val encoded = if (item.encoding == "UTF-16LE") {
            newValue.toByteArray(Charsets.UTF_16LE)
        } else {
            newValue.toByteArray(Charsets.UTF_8)
        }
        val endOffset = item.offset + item.byteLength
        if (item.offset < 0 || endOffset > bytes.size) {
            return PatchResult.Error("Offset string di luar ukuran file.")
        }

        if (encoded.size <= item.byteLength) {
            val copy = bytes.copyOf()
            System.arraycopy(encoded, 0, copy, item.offset, encoded.size)
            for (k in item.offset + encoded.size until endOffset) {
                copy[k] = 0
            }
            return PatchResult.Success(
                copy,
                "String diperbarui in-place di offset 0x%X (ukuran file tetap).".format(item.offset)
            )
        }

        if (!allowResize) {
            return PatchResult.Error(
                "Teks baru (${encoded.size} byte) melebihi ruang asli (${item.byteLength} byte). " +
                    "Perpendek teks agar struktur biner/.so tetap aman, atau aktifkan izin ubah ukuran."
            )
        }

        val out = ByteArrayOutputStream(bytes.size + (encoded.size - item.byteLength))
        out.write(bytes, 0, item.offset)
        out.write(encoded)
        out.write(bytes, endOffset, bytes.size - endOffset)
        return PatchResult.Success(
            out.toByteArray(),
            "String diganti dengan penyesuaian ukuran (+${encoded.size - item.byteLength} byte)."
        )
    }

    fun inspectDataAtOffset(bytes: ByteArray, offset: Int, littleEndian: Boolean): DataInspectorSnapshot {
        val safeOff = offset.coerceIn(0, (bytes.size - 1).coerceAtLeast(0))
        if (bytes.isEmpty()) {
            return DataInspectorSnapshot(0, null, null, null, null, null, null, null, null, "")
        }
        val order = if (littleEndian) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val remaining = bytes.size - safeOff
        val bb = ByteBuffer.wrap(bytes, safeOff, minOf(remaining, 16)).order(order)

        val i8 = bb.get(safeOff).toInt()
        val u8 = i8 and 0xFF
        val i16 = if (remaining >= 2) bb.getShort(safeOff).toInt() else null
        val u16 = i16?.let { it and 0xFFFF }
        val i32 = if (remaining >= 4) bb.getInt(safeOff) else null
        val i64 = if (remaining >= 8) bb.getLong(safeOff) else null
        val f32 = if (remaining >= 4) bb.getFloat(safeOff) else null
        val f64 = if (remaining >= 8) bb.getDouble(safeOff) else null
        val previewLen = minOf(remaining, 12)
        val preview = buildString {
            for (k in safeOff until safeOff + previewLen) {
                val b = bytes[k].toInt() and 0xFF
                append(if (b in 32..126) b.toChar() else '.')
            }
        }
        return DataInspectorSnapshot(safeOff, i8, u8, i16, u16, i32, i64, f32, f64, preview)
    }

    fun editByte(bytes: ByteArray, offset: Int, newByteValue: Int): ByteArray {
        if (offset !in bytes.indices) return bytes
        val copy = bytes.copyOf()
        copy[offset] = (newByteValue and 0xFF).toByte()
        return copy
    }

    fun parseHexBytes(hexQuery: String): ByteArray? {
        val strippedPrefixes = hexQuery.replace(Regex("0[xX]"), "")
        val clean = strippedPrefixes.replace(Regex("[\\s,;:_-]+"), "")
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        if (!clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun formatBytesHex(bytes: ByteArray): String =
        bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    fun parseOffsetInput(input: String, maxSize: Int): Int? {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || maxSize <= 0) return null
        val parsed: Long? = when {
            trimmed.startsWith("0x", ignoreCase = true) ->
                trimmed.substring(2).toLongOrNull(16)
            trimmed.endsWith("h", ignoreCase = true) ->
                trimmed.dropLast(1).toLongOrNull(16)
            trimmed.any { it in 'a'..'f' || it in 'A'..'F' } ->
                trimmed.toLongOrNull(16)
            else ->
                trimmed.toLongOrNull(10)
        }
        return parsed?.takeIf { it in 0L until maxSize.toLong() }?.toInt()
    }

    fun findHexPattern(
        bytes: ByteArray,
        hexQuery: String,
        startOffset: Int = 0,
        wrapAround: Boolean = true
    ): Int {
        val pattern = parseHexBytes(hexQuery) ?: return -1
        return findBytePattern(bytes, pattern, startOffset, wrapAround)
    }

    fun findTextPattern(
        bytes: ByteArray,
        query: String,
        encoding: TextSearchEncoding = TextSearchEncoding.UTF8,
        startOffset: Int = 0,
        wrapAround: Boolean = true,
        caseSensitive: Boolean = false
    ): Pair<Int, Int> {
        if (query.isEmpty() || bytes.isEmpty()) return -1 to 0
        val charset = if (encoding == TextSearchEncoding.UTF16LE) Charsets.UTF_16LE else Charsets.UTF_8
        val pattern = query.toByteArray(charset)
        if (pattern.isEmpty() || pattern.size > bytes.size) return -1 to 0

        if (caseSensitive) {
            return findBytePattern(bytes, pattern, startOffset, wrapAround) to pattern.size
        }

        val lowerPattern = query.lowercase(Locale.ROOT).toByteArray(charset)
        if (lowerPattern.size != pattern.size) {
            return findBytePattern(bytes, pattern, startOffset, wrapAround) to pattern.size
        }
        val safeStart = startOffset.coerceIn(0, bytes.size - 1)
        val maxIdx = bytes.size - pattern.size

        fun matchesCaseInsensitive(at: Int): Boolean {
            if (encoding == TextSearchEncoding.UTF16LE) {
                var i = 0
                while (i + 1 < pattern.size) {
                    val b0 = bytes[at + i].toInt() and 0xFF
                    val b1 = bytes[at + i + 1].toInt() and 0xFF
                    val p0 = lowerPattern[i].toInt() and 0xFF
                    val p1 = lowerPattern[i + 1].toInt() and 0xFF
                    val foldedB0 = if (b1 == 0 && b0 in 65..90) b0 + 32 else b0
                    if (foldedB0 != p0 || b1 != p1) return false
                    i += 2
                }
                return true
            } else {
                for (i in lowerPattern.indices) {
                    val b = bytes[at + i].toInt() and 0xFF
                    val folded = if (b in 65..90) b + 32 else b
                    if (folded != (lowerPattern[i].toInt() and 0xFF)) return false
                }
                return true
            }
        }

        for (i in safeStart..maxIdx) {
            if (matchesCaseInsensitive(i)) return i to pattern.size
        }
        if (wrapAround && safeStart > 0) {
            val end = minOf(safeStart - 1, maxIdx)
            for (i in 0..end) {
                if (matchesCaseInsensitive(i)) return i to pattern.size
            }
        }
        return -1 to 0
    }

    private fun findBytePattern(
        bytes: ByteArray,
        pattern: ByteArray,
        startOffset: Int = 0,
        wrapAround: Boolean = true
    ): Int {
        if (pattern.isEmpty() || pattern.size > bytes.size) return -1
        val safeStart = startOffset.coerceIn(0, bytes.size - 1)
        val maxIdx = bytes.size - pattern.size
        outer@ for (i in safeStart..maxIdx) {
            for (j in pattern.indices) {
                if (bytes[i + j] != pattern[j]) continue@outer
            }
            return i
        }
        if (wrapAround && safeStart > 0) {
            val end = minOf(safeStart - 1, maxIdx)
            outerWrap@ for (i in 0..end) {
                for (j in pattern.indices) {
                    if (bytes[i + j] != pattern[j]) continue@outerWrap
                }
                return i
            }
        }
        return -1
    }

    /**
     * Overwrites or inserts arbitrary bytes starting at [offset].
     */
    fun patchBytes(
        bytes: ByteArray,
        offset: Int,
        newBytes: ByteArray,
        insertMode: Boolean = false
    ): PatchResult {
        if (newBytes.isEmpty()) return PatchResult.Error("Data byte baru kosong.")
        if (insertMode) {
            if (offset < 0 || offset > bytes.size) {
                return PatchResult.Error("Offset sisip di luar ukuran file.")
            }
            val out = ByteArrayOutputStream(bytes.size + newBytes.size)
            out.write(bytes, 0, offset)
            out.write(newBytes)
            out.write(bytes, offset, bytes.size - offset)
            return PatchResult.Success(
                out.toByteArray(),
                "${newBytes.size} byte disisipkan di 0x%06X.".format(offset)
            )
        } else {
            if (offset < 0 || offset + newBytes.size > bytes.size) {
                return PatchResult.Error(
                    "Rentang melebihi akhir file (tersisa ${(bytes.size - offset).coerceAtLeast(0)} byte dari 0x%06X).".format(offset)
                )
            }
            val copy = bytes.copyOf()
            System.arraycopy(newBytes, 0, copy, offset, newBytes.size)
            return PatchResult.Success(
                copy,
                "${newBytes.size} byte ditimpa di 0x%06X (ukuran file tetap).".format(offset)
            )
        }
    }

    fun deleteBytes(bytes: ByteArray, offset: Int, count: Int): PatchResult {
        if (count <= 0) return PatchResult.Error("Jumlah byte yang dihapus harus lebih dari 0.")
        if (offset < 0 || offset + count > bytes.size) {
            return PatchResult.Error("Rentang hapus melebihi akhir file.")
        }
        val out = ByteArrayOutputStream(bytes.size - count)
        out.write(bytes, 0, offset)
        out.write(bytes, offset + count, bytes.size - (offset + count))
        return PatchResult.Success(
            out.toByteArray(),
            "$count byte dihapus mulai dari 0x%06X.".format(offset)
        )
    }

    fun fillRange(bytes: ByteArray, offset: Int, count: Int, fillByte: Int, insertMode: Boolean = false): PatchResult {
        if (count <= 0 || count > 1_048_576) {
            return PatchResult.Error("Jumlah byte harus antara 1 dan 1.048.576.")
        }
        val block = ByteArray(count) { (fillByte and 0xFF).toByte() }
        return patchBytes(bytes, offset, block, insertMode)
    }

    fun replaceAllHex(
        bytes: ByteArray,
        findHex: String,
        replaceHex: String,
        allowResize: Boolean = false
    ): PatchResult {
        val findPat = parseHexBytes(findHex)
            ?: return PatchResult.Error("Pola Hex pencarian tidak valid (gunakan pasangan digit 00–FF).")
        val repPat = parseHexBytes(replaceHex)
            ?: return PatchResult.Error("Pola Hex pengganti tidak valid (gunakan pasangan digit 00–FF).")
        if (findPat.size != repPat.size && !allowResize) {
            return PatchResult.Error(
                "Panjang pola tidak sama (${findPat.size}B vs ${repPat.size}B). " +
                    "Aktifkan izin ubah ukuran jika tetap ingin mengganti."
            )
        }

        val out = ByteArrayOutputStream(bytes.size)
        var i = 0
        var count = 0
        while (i < bytes.size) {
            val match = i + findPat.size <= bytes.size &&
                findPat.indices.all { j -> bytes[i + j] == findPat[j] }
            if (match) {
                out.write(repPat)
                i += findPat.size
                count++
            } else {
                out.write(bytes[i].toInt())
                i++
            }
        }
        return if (count == 0) {
            PatchResult.Error("Pola Hex tidak ditemukan di dalam file.")
        } else {
            PatchResult.Success(
                out.toByteArray(),
                "$count kemunculan diganti (${findPat.size}B → ${repPat.size}B)."
            )
        }
    }

    fun encodeInspectorValue(
        rawValue: String,
        type: InspectorValueType,
        littleEndian: Boolean
    ): ByteArray? {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return null
        val order = if (littleEndian) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val bb = ByteBuffer.allocate(type.byteWidth).order(order)
        return runCatching {
            when (type) {
                InspectorValueType.INT8 -> {
                    val v = trimmed.toInt()
                    require(v in Byte.MIN_VALUE..Byte.MAX_VALUE)
                    bb.put(v.toByte())
                }
                InspectorValueType.UINT8 -> {
                    val v = trimmed.toInt()
                    require(v in 0..255)
                    bb.put(v.toByte())
                }
                InspectorValueType.INT16 -> {
                    val v = trimmed.toInt()
                    require(v in Short.MIN_VALUE..Short.MAX_VALUE)
                    bb.putShort(v.toShort())
                }
                InspectorValueType.UINT16 -> {
                    val v = trimmed.toInt()
                    require(v in 0..65535)
                    bb.putShort(v.toShort())
                }
                InspectorValueType.INT32 -> bb.putInt(trimmed.toInt())
                InspectorValueType.UINT32 -> {
                    val v = trimmed.toLong()
                    require(v in 0L..0xFFFFFFFFL)
                    bb.putInt(v.toInt())
                }
                InspectorValueType.INT64 -> bb.putLong(trimmed.toLong())
                InspectorValueType.FLOAT32 -> {
                    val v = trimmed.replace(',', '.').toFloat()
                    require(!v.isNaN())
                    bb.putFloat(v)
                }
                InspectorValueType.DOUBLE64 -> {
                    val v = trimmed.replace(',', '.').toDouble()
                    require(!v.isNaN())
                    bb.putDouble(v)
                }
            }
            bb.array()
        }.getOrNull()
    }

    fun reencodeTransform(decodedText: String, encoding: TransformEncoding): ByteArray {
        val raw = decodedText.toByteArray(Charsets.UTF_8)
        return when (encoding) {
            TransformEncoding.NONE -> raw
            TransformEncoding.GZIP -> ByteArrayOutputStream().use { bos ->
                GZIPOutputStream(bos).use { it.write(raw) }
                bos.toByteArray()
            }
            TransformEncoding.ZLIB -> ByteArrayOutputStream().use { bos ->
                DeflaterOutputStream(bos).use { it.write(raw) }
                bos.toByteArray()
            }
            TransformEncoding.BASE64 -> Base64.encode(raw)
        }
    }

    fun parseElfHeader(bytes: ByteArray): ElfMetadata? {
        if (bytes.size < 52 || !startsWith(bytes, 0x7F, 0x45, 0x4C, 0x46)) return null
        val is64 = bytes[4].toInt() == 2
        val isLE = bytes[5].toInt() == 1
        val order = if (isLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val bb = ByteBuffer.wrap(bytes).order(order)

        val eType = bb.getShort(16).toInt() and 0xFFFF
        val eMachine = bb.getShort(18).toInt() and 0xFFFF
        val abi = when (eMachine) {
            0xB7 -> "arm64-v8a (AArch64)"
            0x28 -> "armeabi-v7a (ARM)"
            0x3E -> "x86_64 (AMD64)"
            0x03 -> "x86 (i386)"
            0xF3 -> "riscv64 (RISC-V)"
            else -> "Machine 0x%X".format(eMachine)
        }
        val elfTypeStr = when (eType) {
            2 -> "ET_EXEC (Executable)"
            3 -> "ET_DYN (Shared Library .so)"
            1 -> "ET_REL (Relocatable)"
            else -> "Type $eType"
        }

        val entryHex: String
        val sectionCount: Int
        if (is64 && bytes.size >= 64) {
            entryHex = "0x%X".format(bb.getLong(24))
            sectionCount = bb.getShort(60).toInt() and 0xFFFF
        } else {
            entryHex = "0x%X".format(bb.getInt(24).toLong() and 0xFFFFFFFFL)
            sectionCount = bb.getShort(48).toInt() and 0xFFFF
        }

        // Heuristic scan of `.so` dependencies (`lib*.so` strings present in dynstr)
        val neededSet = linkedSetOf<String>()
        val regexSo = Regex("""lib[a-zA-Z0-9_.\-+]+\.so(\.\d+)*""")
        val asciiScanLimit = minOf(bytes.size, 512_000)
        val sb = StringBuilder()
        for (i in 0 until asciiScanLimit) {
            val b = bytes[i]
            if (isPrintableAscii(b)) {
                sb.append(b.toInt().toChar())
            } else {
                if (sb.length >= 6) {
                    regexSo.findAll(sb).forEach { match ->
                        if (neededSet.size < 40) neededSet.add(match.value)
                    }
                }
                sb.clear()
            }
        }
        val soname = neededSet.firstOrNull { !it.startsWith("libc") && !it.startsWith("libm") && !it.startsWith("libdl") && !it.startsWith("liblog") }

        return ElfMetadata(
            is64Bit = is64,
            isLittleEndian = isLE,
            machineAbi = abi,
            elfType = elfTypeStr,
            entryPointHex = entryHex,
            soName = soname,
            neededLibraries = neededSet.toList(),
            sectionCount = sectionCount
        )
    }

    private fun tryDecompressGzip(bytes: ByteArray): ByteArray? = runCatching {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytesBounded(512_000) }
    }.getOrNull()

    private fun tryDecompressZlib(bytes: ByteArray): ByteArray? = runCatching {
        InflaterInputStream(ByteArrayInputStream(bytes)).use { it.readBytesBounded(512_000) }
    }.getOrNull()

    private fun tryDecodeBase64(bytes: ByteArray): ByteArray? = runCatching {
        val cleaned = String(bytes, Charsets.US_ASCII).replace(Regex("\\s+"), "")
        if (cleaned.length < 8) return null
        Base64.decode(cleaned)
    }.getOrNull()

    private fun java.io.InputStream.readBytesBounded(maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (total < maxBytes) {
            val r = read(buf, 0, minOf(buf.size, maxBytes - total))
            if (r <= 0) break
            out.write(buf, 0, r)
            total += r
        }
        return out.toByteArray()
    }

    private fun looksMostlyReadable(bytes: ByteArray): Boolean {
        val sampleLen = minOf(bytes.size, 2048)
        if (sampleLen == 0) return true
        var printable = 0
        for (i in 0 until sampleLen) {
            val c = bytes[i].toInt() and 0xFF
            if (c in 32..126 || c == 9 || c == 10 || c == 13 || c >= 128) printable++
            if (c == 0) return false
        }
        return printable.toDouble() / sampleLen >= 0.90
    }

    private fun looksLikeBase64(sample: String): Boolean {
        val stripped = sample.replace(Regex("\\s+"), "")
        if (stripped.length < 16) return false
        val validChars = stripped.count { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
        return validChars.toDouble() / stripped.length > 0.98 && stripped.length % 4 == 0
    }

    private fun isPrintableAscii(b: Byte): Boolean {
        val v = b.toInt() and 0xFF
        return v in 32..126
    }

    private fun startsWith(bytes: ByteArray, vararg magic: Int): Boolean {
        if (bytes.size < magic.size) return false
        for (i in magic.indices) {
            if ((bytes[i].toInt() and 0xFF) != magic[i]) return false
        }
        return true
    }
}
