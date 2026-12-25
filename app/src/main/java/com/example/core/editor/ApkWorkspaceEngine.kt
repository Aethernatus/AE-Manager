package com.example.core.editor

import com.example.core.crypto.ApkSigningEngine
import com.reandroid.arsc.chunk.TableBlock
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.value.ValueType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

enum class ApkEntryKind(val label: String) {
    AXML("AXML"),
    ARSC("ARSC"),
    DEX("DEX"),
    SO_NATIVE("ELF .so"),
    CODE("Code"),
    IMAGE("Image"),
    ARCHIVE("Archive"),
    BINARY("Binary")
}

data class ApkEntryItem(
    val path: String,
    val sizeBytes: Long,
    val compressedSizeBytes: Long,
    val isStored: Boolean,
    val kind: ApkEntryKind,
    val isModified: Boolean = false
)

data class ArscStringEntry(
    val packageName: String,
    val typeName: String,
    val entryName: String,
    val resourceIdHex: String,
    val configQualifier: String,
    val value: String
)

/**
 * Safe APK ZIP workspace & REAndroid ARSCLib engine for decoding/re-encoding
 * Android binary XML (AXML) and `resources.arsc` string tables, plus rebuilding
 * APKs with strict anti-Zip-Slip protection and 4KB/16KB page alignment.
 */
object ApkWorkspaceEngine {

    fun classifyEntry(entryPath: String): ApkEntryKind {
        val lower = entryPath.lowercase(Locale.ROOT)
        return when {
            lower == "resources.arsc" -> ApkEntryKind.ARSC
            lower.endsWith(".dex") -> ApkEntryKind.DEX
            lower.endsWith(".so") -> ApkEntryKind.SO_NATIVE
            lower == "androidmanifest.xml" || (lower.startsWith("res/") && lower.endsWith(".xml")) -> ApkEntryKind.AXML
            lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".gif") -> ApkEntryKind.IMAGE
            lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".apk") -> ApkEntryKind.ARCHIVE
            lower.endsWith(".xml") || lower.endsWith(".json") || lower.endsWith(".js") || lower.endsWith(".ts") ||
                lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".css") || lower.endsWith(".smali") ||
                lower.endsWith(".txt") || lower.endsWith(".properties") || lower.endsWith(".ini") || lower.endsWith(".lua") ||
                lower.endsWith(".py") || lower.endsWith(".c") || lower.endsWith(".cpp") || lower.endsWith(".h") ||
                lower.endsWith(".kt") || lower.endsWith(".java") || lower.endsWith(".glsl") || lower.endsWith(".cfg") ||
                lower.endsWith(".mf") || lower.endsWith(".pro") -> ApkEntryKind.CODE
            else -> ApkEntryKind.BINARY
        }
    }

    /**
     * Validates that a ZIP entry path cannot escape `baseDir` (blocks Zip Slip).
     */
    fun safeResolveEntry(baseDir: File, entryPath: String): File {
        val normalized = entryPath.replace('\\', '/').trimStart('/')
        require(normalized.isNotEmpty() && !normalized.contains('\u0000')) {
            "Nama entri arsip tidak valid: $entryPath"
        }
        val baseCanonical = baseDir.canonicalPath
        val target = File(baseDir, normalized)
        val targetCanonical = target.canonicalPath
        require(targetCanonical.startsWith(baseCanonical + File.separator)) {
            "Jalur file tidak aman terdeteksi (path traversal): $entryPath"
        }
        return target
    }

    fun listEntries(apkFile: File, modifiedPaths: Set<String> = emptySet()): List<ApkEntryItem> {
        val list = mutableListOf<ApkEntryItem>()
        ZipFile(apkFile).use { zip ->
            val enum = zip.entries()
            while (enum.hasMoreElements()) {
                val entry = enum.nextElement()
                if (entry.isDirectory) continue
                val name = entry.name
                if (name.contains("..") || name.startsWith("/")) continue
                list.add(
                    ApkEntryItem(
                        path = name,
                        sizeBytes = entry.size.coerceAtLeast(0L),
                        compressedSizeBytes = entry.compressedSize.coerceAtLeast(0L),
                        isStored = entry.method == ZipEntry.STORED,
                        kind = classifyEntry(name),
                        isModified = name in modifiedPaths
                    )
                )
            }
        }
        return list.sortedWith(
            compareBy<ApkEntryItem>(
                {
                    when (it.path) {
                        "AndroidManifest.xml" -> 0
                        "resources.arsc" -> 1
                        else -> if (it.kind == ApkEntryKind.DEX) 2 else 3
                    }
                },
                { it.path.lowercase(Locale.ROOT) }
            )
        )
    }

    fun readEntryBytes(apkFile: File, entryPath: String, maxBytes: Int = 16 * 1024 * 1024): ByteArray {
        ZipFile(apkFile).use { zip ->
            val entry = zip.getEntry(entryPath)
                ?: throw IllegalArgumentException("Entri tidak ditemukan: $entryPath")
            zip.getInputStream(entry).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalStateException("Ukuran file melebihi batas aman editor (${maxBytes / (1024 * 1024)} MB).")
                    }
                    out.write(buf, 0, read)
                }
                return out.toByteArray()
            }
        }
    }

    /**
     * Decodes Android binary XML (AXML) into human-readable XML text using ARSCLib.
     * If bytes are already plain text XML, returns them directly.
     */
    fun decodeAxmlToXml(bytes: ByteArray, arscBytes: ByteArray? = null): String {
        val format = BinaryIntelEngine.detectFormat(bytes)
        if (format == DetectedBinaryFormat.XML_TEXT || format == DetectedBinaryFormat.PLAIN_TEXT) {
            return String(bytes, Charsets.UTF_8)
        }
        val doc = ResXmlDocument()
        doc.readBytes(ByteArrayInputStream(bytes))
        val pkgBlock = if (arscBytes != null && arscBytes.isNotEmpty()) {
            runCatching {
                TableBlock().apply { readBytes(ByteArrayInputStream(arscBytes)) }.pickOne()
            }.getOrNull()
        } else null
        doc.packageBlock = pkgBlock ?: TableBlock().newPackage(0x7F, "app.keyforge")
        return doc.serializeToXml()
    }

    /**
     * Compiles human-readable XML text back into Android binary XML (AXML) using ARSCLib.
     * Attaches a [com.reandroid.arsc.chunk.PackageBlock] (from `arscBytes` if available,
     * or a minimal default package block for standalone XML files).
     */
    fun encodeXmlToAxml(xmlText: String, arscBytes: ByteArray? = null): ByteArray {
        val doc = ResXmlDocument()
        val pkgBlock = if (arscBytes != null && arscBytes.isNotEmpty()) {
            runCatching {
                TableBlock().apply { readBytes(ByteArrayInputStream(arscBytes)) }.pickOne()
            }.getOrNull()
        } else null
        doc.packageBlock = pkgBlock ?: TableBlock().newPackage(0x7F, "app.keyforge")
        val parser = org.xmlpull.v1.XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }.newPullParser()
        parser.setInput(java.io.StringReader(xmlText))
        doc.parse(parser)
        doc.refresh()
        return doc.bytes
    }

    /**
     * Reads string resources from `resources.arsc` using ARSCLib.
     */
    fun readArscStrings(arscBytes: ByteArray, limit: Int = 1500): List<ArscStringEntry> {
        val table = TableBlock()
        table.readBytes(ByteArrayInputStream(arscBytes))
        val results = mutableListOf<ArscStringEntry>()
        for (pkg in table.listPackages()) {
            val pkgName = pkg.name ?: ""
            val specPair = pkg.getSpecTypePair("string") ?: continue
            val typeIter = specPair.typeBlocks
            while (typeIter.hasNext()) {
                val typeBlock = typeIter.next()
                val config = typeBlock.resConfig?.qualifiers?.ifBlank { "default" } ?: "default"
                for (entry in typeBlock.listEntries(true)) {
                    if (results.size >= limit) return results
                    val resValue = entry.resValue ?: continue
                    if (resValue.valueType == ValueType.STRING) {
                        val strVal = resValue.valueAsString ?: continue
                        results.add(
                            ArscStringEntry(
                                packageName = pkgName,
                                typeName = "string",
                                entryName = entry.name ?: "res_${entry.id}",
                                resourceIdHex = "0x%08X".format(entry.resourceId),
                                configQualifier = config,
                                value = strVal
                            )
                        )
                    }
                }
            }
        }
        return results
    }

    /**
     * Applies string edits back to `resources.arsc` and returns valid serialized ARSC bytes.
     */
    fun updateArscStrings(
        arscBytes: ByteArray,
        updates: Map<Pair<String, String>, String> // (resourceIdHex, configQualifier) -> newValue
    ): ByteArray {
        val table = TableBlock()
        table.readBytes(ByteArrayInputStream(arscBytes))
        for (pkg in table.listPackages()) {
            val specPair = pkg.getSpecTypePair("string") ?: continue
            val typeIter = specPair.typeBlocks
            while (typeIter.hasNext()) {
                val typeBlock = typeIter.next()
                val config = typeBlock.resConfig?.qualifiers?.ifBlank { "default" } ?: "default"
                for (entry in typeBlock.listEntries(true)) {
                    val key = "0x%08X".format(entry.resourceId) to config
                    val newValue = updates[key] ?: continue
                    val resValue = entry.resValue ?: continue
                    if (resValue.valueType == ValueType.STRING) {
                        resValue.setValueAsString(newValue)
                    }
                }
            }
        }
        table.refresh()
        return table.bytes
    }

    /**
     * Rebuilds an APK with in-memory overrides, additions, and deletions,
     * followed by clean 4KB/16KB page alignment.
     */
    fun rebuildApk(
        sourceApk: File,
        outputApk: File,
        overrides: Map<String, ByteArray>,
        deletedPaths: Set<String>,
        alignSoPage16Kb: Boolean = true
    ) {
        val tempRaw = File.createTempFile("kf_rebuild_raw_", ".apk", outputApk.parentFile)
        try {
            val written = mutableSetOf<String>()
            ZipFile(sourceApk).use { zip ->
                FileOutputStream(tempRaw).use { fos ->
                    ZipOutputStream(fos).use { zos ->
                        val enum = zip.entries()
                        while (enum.hasMoreElements()) {
                            val entry = enum.nextElement()
                            val name = entry.name
                            if (entry.isDirectory || name in deletedPaths) continue
                            if (name.contains("..") || name.startsWith("/")) continue

                            val data = overrides[name] ?: zip.getInputStream(entry).use { it.readBytes() }
                            val keepStored = name.equals("resources.arsc", ignoreCase = true) ||
                                (entry.method == ZipEntry.STORED && !overrides.containsKey(name)) ||
                                (name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true) && entry.method == ZipEntry.STORED)

                            val outEntry = ZipEntry(name)
                            if (keepStored) {
                                outEntry.method = ZipEntry.STORED
                                outEntry.size = data.size.toLong()
                                outEntry.compressedSize = data.size.toLong()
                                outEntry.crc = CRC32().apply { update(data) }.value
                            } else {
                                outEntry.method = ZipEntry.DEFLATED
                                zos.setLevel(6)
                            }
                            zos.putNextEntry(outEntry)
                            zos.write(data)
                            zos.closeEntry()
                            written.add(name)
                        }

                        // Write brand-new added entries
                        for ((name, data) in overrides) {
                            if (name in written || name in deletedPaths) continue
                            if (name.contains("..") || name.startsWith("/")) continue
                            val outEntry = ZipEntry(name)
                            if (name.equals("resources.arsc", ignoreCase = true)) {
                                outEntry.method = ZipEntry.STORED
                                outEntry.size = data.size.toLong()
                                outEntry.compressedSize = data.size.toLong()
                                outEntry.crc = CRC32().apply { update(data) }.value
                            } else {
                                outEntry.method = ZipEntry.DEFLATED
                                zos.setLevel(6)
                            }
                            zos.putNextEntry(outEntry)
                            zos.write(data)
                            zos.closeEntry()
                        }
                    }
                }
            }
            ApkSigningEngine.alignApk(tempRaw, outputApk, pageAlignSo16Kb = alignSoPage16Kb)
        } finally {
            if (tempRaw.exists()) tempRaw.delete()
        }
    }
}
