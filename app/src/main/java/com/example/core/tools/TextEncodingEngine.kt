package com.example.core.tools

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

enum class EncodingFormat(val label: String) {
    BASE64("Base64"),
    URL("URL"),
    HEX("Hex"),
    ROT13("ROT13"),
    UUENCODE("UUencode")
}

object TextEncodingEngine {

    fun encode(input: String, format: EncodingFormat): String {
        return when (format) {
            EncodingFormat.BASE64 ->
                Base64.getEncoder().encodeToString(input.toByteArray(StandardCharsets.UTF_8))

            EncodingFormat.URL ->
                URLEncoder.encode(input, StandardCharsets.UTF_8.name())

            EncodingFormat.HEX ->
                input.toByteArray(StandardCharsets.UTF_8)
                    .joinToString("") { "%02x".format(it) }

            EncodingFormat.ROT13 -> rot13(input)

            EncodingFormat.UUENCODE -> uuEncode(input.toByteArray(StandardCharsets.UTF_8))
        }
    }

    fun decode(input: String, format: EncodingFormat): Result<String> = runCatching {
        when (format) {
            EncodingFormat.BASE64 -> {
                val cleaned = input.trim().replace("\\s+".toRegex(), "")
                String(Base64.getDecoder().decode(cleaned), StandardCharsets.UTF_8)
            }

            EncodingFormat.URL ->
                URLDecoder.decode(input, StandardCharsets.UTF_8.name())

            EncodingFormat.HEX -> {
                val cleaned = input.replace("\\s+".toRegex(), "")
                    .removePrefix("0x").removePrefix("0X")
                require(cleaned.length % 2 == 0) { "Panjang hex harus genap" }
                val bytes = ByteArray(cleaned.length / 2) { i ->
                    cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
                String(bytes, StandardCharsets.UTF_8)
            }

            EncodingFormat.ROT13 -> rot13(input)

            EncodingFormat.UUENCODE ->
                String(uuDecode(input), StandardCharsets.UTF_8)
        }
    }

    fun rot13(text: String): String = buildString(text.length) {
        for (ch in text) {
            when (ch) {
                in 'a'..'z' -> append(('a'.code + (ch.code - 'a'.code + 13) % 26).toChar())
                in 'A'..'Z' -> append(('A'.code + (ch.code - 'A'.code + 13) % 26).toChar())
                else -> append(ch)
            }
        }
    }

    fun uuEncode(data: ByteArray, fileName: String = "data.bin"): String {
        val sb = StringBuilder()
        sb.appendLine("begin 644 $fileName")
        var offset = 0
        while (offset < data.size) {
            val chunkLen = minOf(45, data.size - offset)
            sb.append(uuChar(chunkLen))
            var i = 0
            while (i < chunkLen) {
                val b0 = data[offset + i].toInt() and 0xFF
                val b1 = if (i + 1 < chunkLen) data[offset + i + 1].toInt() and 0xFF else 0
                val b2 = if (i + 2 < chunkLen) data[offset + i + 2].toInt() and 0xFF else 0
                sb.append(uuChar(b0 ushr 2))
                sb.append(uuChar(((b0 shl 4) and 0x3F) or (b1 ushr 4)))
                sb.append(uuChar(((b1 shl 2) and 0x3F) or (b2 ushr 6)))
                sb.append(uuChar(b2 and 0x3F))
                i += 3
            }
            sb.appendLine()
            offset += chunkLen
        }
        sb.appendLine("`")
        sb.append("end")
        return sb.toString()
    }

    fun uuDecode(text: String): ByteArray {
        val out = ArrayList<Byte>()
        val lines = text.lines()
        var inBody = false
        var sawHeader = false
        for (rawLine in lines) {
            val line = rawLine.trimEnd('\r')
            if (line.startsWith("begin ")) {
                inBody = true
                sawHeader = true
                continue
            }
            if (line == "end") break
            if (!inBody && sawHeader) continue
            if (!inBody && !sawHeader) {
                // Allow decoding body-only UU data
                inBody = true
            }
            if (line.isEmpty() || line == "`") continue
            val count = uuValue(line[0])
            if (count <= 0) continue
            var pos = 1
            var produced = 0
            while (produced < count && pos + 3 < line.length) {
                val c0 = uuValue(line[pos])
                val c1 = uuValue(line[pos + 1])
                val c2 = uuValue(line[pos + 2])
                val c3 = uuValue(line[pos + 3])
                if (produced < count) {
                    out.add((((c0 shl 2) or (c1 ushr 4)) and 0xFF).toByte())
                    produced++
                }
                if (produced < count) {
                    out.add((((c1 shl 4) or (c2 ushr 2)) and 0xFF).toByte())
                    produced++
                }
                if (produced < count) {
                    out.add((((c2 shl 6) or c3) and 0xFF).toByte())
                    produced++
                }
                pos += 4
            }
        }
        return out.toByteArray()
    }

    private fun uuChar(v: Int): Char {
        val masked = v and 0x3F
        return if (masked == 0) '`' else (masked + 32).toChar()
    }

    private fun uuValue(c: Char): Int = when (c) {
        '`' -> 0
        else -> (c.code - 32) and 0x3F
    }

    data class ChecksumVerification(
        val expectedNormalized: String,
        val matchedAlgorithm: String?,
        val matchedDigest: String?,
        val actualMap: Map<String, String>
    ) {
        val isMatch: Boolean get() = matchedAlgorithm != null
    }

    /**
     * Normalizes pasted checksum string (e.g. "sha256:abc...", "abc... *file.apk")
     * and compares against MD5 / SHA-1 / SHA-256 / SHA-512 digests.
     */
    fun verifyChecksum(
        pasted: String,
        digestsByAlgo: Map<String, String>
    ): ChecksumVerification {
        val token = pasted.trim()
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
            .let { line ->
                val afterColon = if (line.contains(':')) {
                    val left = line.substringBefore(':').trim().lowercase()
                    if (left in setOf("md5", "sha1", "sha-1", "sha256", "sha-256", "sha512", "sha-512", "crc32")) {
                        line.substringAfter(':').trim()
                    } else line
                } else line
                afterColon.split(Regex("\\s+")).firstOrNull().orEmpty()
            }
            .lowercase()

        val match = if (token.isNotEmpty()) {
            digestsByAlgo.entries.firstOrNull { (_, digest) ->
                digest.trim().lowercase() == token
            }
        } else null

        return ChecksumVerification(
            expectedNormalized = token,
            matchedAlgorithm = match?.key,
            matchedDigest = match?.value,
            actualMap = digestsByAlgo
        )
    }
}
