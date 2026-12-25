package com.example.core.editor

import com.reandroid.arsc.chunk.TableBlock
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.value.ValueType
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipFile

data class ApkGlobalSearchHit(
    val entryPath: String,
    val kind: ApkEntryKind,
    val location: String,
    val snippet: String
)

data class ApkManifestSummary(
    val packageName: String,
    val versionName: String,
    val versionCode: Int?,
    val appName: String?
)

data class AbiStats(
    val abiName: String,
    val fileCount: Int,
    val totalBytes: Long
)

enum class DiffStatus(val label: String) {
    ADDED("Ditambah"),
    REMOVED("Dihapus"),
    CHANGED("Diubah")
}

data class ApkDiffEntry(
    val path: String,
    val status: DiffStatus,
    val oldSizeBytes: Long,
    val newSizeBytes: Long
) {
    val sizeDeltaBytes: Long get() = newSizeBytes - oldSizeBytes
}

data class ApkDiffReport(
    val baseName: String,
    val targetName: String,
    val addedCount: Int,
    val removedCount: Int,
    val changedCount: Int,
    val unchangedCount: Int,
    val totalSizeDeltaBytes: Long,
    val entries: List<ApkDiffEntry>
)

/**
 * Developer-focused APK power tools inspired by pro APK studio workflows:
 * - Global deep search across XML/AXML, ARSC, DEX strings, and code files
 * - Safe APK Cloning / Coexistence (package name, app_name, versionCode/Name)
 * - Native ABI listing & cleaner optimization stats
 * - APK Diff / Compare (CRC32 + size delta)
 * - Batch ARSC string JSON export/import for offline translation
 */
object ApkProToolsEngine {

    private const val ATTR_VERSION_CODE = 0x0101021B
    private const val ATTR_VERSION_NAME = 0x0101021C

    fun searchInsideApk(
        apkFile: File,
        overrides: Map<String, ByteArray> = emptyMap(),
        deletedPaths: Set<String> = emptySet(),
        query: String,
        maxHits: Int = 150
    ): List<ApkGlobalSearchHit> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        val needleLower = needle.lowercase(Locale.ROOT)
        val hits = mutableListOf<ApkGlobalSearchHit>()

        val arscBytes = overrides["resources.arsc"] ?: runCatching {
            ApkWorkspaceEngine.readEntryBytes(apkFile, "resources.arsc")
        }.getOrNull()

        val allEntries = ApkWorkspaceEngine.listEntries(apkFile, overrides.keys)
            .filter { it.path !in deletedPaths }

        // Include newly added override entries that aren't in source APK yet
        val existingSet = allEntries.map { it.path }.toSet()
        val addedOverrides = overrides.keys.filter { it !in existingSet && it !in deletedPaths }
            .map { path ->
                ApkEntryItem(
                    path = path,
                    sizeBytes = overrides[path]?.size?.toLong() ?: 0L,
                    compressedSizeBytes = 0L,
                    isStored = false,
                    kind = ApkWorkspaceEngine.classifyEntry(path),
                    isModified = true
                )
            }

        for (entry in addedOverrides + allEntries) {
            if (hits.size >= maxHits) break
            // 1. Filename hit
            if (entry.path.lowercase(Locale.ROOT).contains(needleLower)) {
                hits.add(
                    ApkGlobalSearchHit(
                        entryPath = entry.path,
                        kind = entry.kind,
                        location = "Nama file",
                        snippet = entry.path
                    )
                )
                if (hits.size >= maxHits) break
            }

            val bytes = overrides[entry.path] ?: runCatching {
                ApkWorkspaceEngine.readEntryBytes(apkFile, entry.path, maxBytes = 6 * 1024 * 1024)
            }.getOrNull() ?: continue

            when (entry.kind) {
                ApkEntryKind.ARSC -> {
                    val strings = runCatching { ApkWorkspaceEngine.readArscStrings(bytes, limit = 5000) }.getOrDefault(emptyList())
                    for (s in strings) {
                        if (hits.size >= maxHits) break
                        if (s.value.lowercase(Locale.ROOT).contains(needleLower) ||
                            s.entryName.lowercase(Locale.ROOT).contains(needleLower)
                        ) {
                            hits.add(
                                ApkGlobalSearchHit(
                                    entryPath = entry.path,
                                    kind = entry.kind,
                                    location = "${s.entryName} (${s.configQualifier})",
                                    snippet = s.value.take(120)
                                )
                            )
                        }
                    }
                }
                ApkEntryKind.AXML -> {
                    val xml = runCatching { ApkWorkspaceEngine.decodeAxmlToXml(bytes, arscBytes) }.getOrNull() ?: continue
                    scanLines(entry, xml, needleLower, maxHits, hits)
                }
                ApkEntryKind.CODE -> {
                    val text = String(bytes, Charsets.UTF_8)
                    scanLines(entry, text, needleLower, maxHits, hits)
                }
                ApkEntryKind.DEX -> {
                    val dexStrings = runCatching { DexSmaliEngine.listStrings(bytes, limit = 4000) }.getOrDefault(emptyList())
                    for (str in dexStrings) {
                        if (hits.size >= maxHits) break
                        if (str.lowercase(Locale.ROOT).contains(needleLower)) {
                            hits.add(
                                ApkGlobalSearchHit(
                                    entryPath = entry.path,
                                    kind = entry.kind,
                                    location = "String Pool DEX",
                                    snippet = str.take(120)
                                )
                            )
                        }
                    }
                }
                else -> Unit
            }
        }
        return hits
    }

    private fun scanLines(
        entry: ApkEntryItem,
        text: String,
        needleLower: String,
        maxHits: Int,
        out: MutableList<ApkGlobalSearchHit>
    ) {
        val lines = text.lineSequence()
        var lineNo = 0
        for (line in lines) {
            lineNo++
            if (out.size >= maxHits) return
            if (line.lowercase(Locale.ROOT).contains(needleLower)) {
                out.add(
                    ApkGlobalSearchHit(
                        entryPath = entry.path,
                        kind = entry.kind,
                        location = "Baris $lineNo",
                        snippet = line.trim().take(120)
                    )
                )
            }
        }
    }

    fun readManifestSummary(
        apkFile: File,
        overrides: Map<String, ByteArray> = emptyMap()
    ): ApkManifestSummary {
        val manifestBytes = overrides["AndroidManifest.xml"]
            ?: ApkWorkspaceEngine.readEntryBytes(apkFile, "AndroidManifest.xml")
        val arscBytes = overrides["resources.arsc"] ?: runCatching {
            ApkWorkspaceEngine.readEntryBytes(apkFile, "resources.arsc")
        }.getOrNull()

        var pkgName = ""
        var verName = ""
        var verCode: Int? = null
        var appName: String? = null

        val format = BinaryIntelEngine.detectFormat(manifestBytes)
        if (format == DetectedBinaryFormat.XML_TEXT || format == DetectedBinaryFormat.PLAIN_TEXT) {
            val text = String(manifestBytes, Charsets.UTF_8)
            pkgName = Regex("""package="([^"]+)"""").find(text)?.groupValues?.get(1).orEmpty()
            verName = Regex("""versionName="([^"]+)"""").find(text)?.groupValues?.get(1).orEmpty()
            verCode = Regex("""versionCode="(\d+)"""").find(text)?.groupValues?.get(1)?.toIntOrNull()
        } else {
            val doc = ResXmlDocument()
            doc.readBytes(ByteArrayInputStream(manifestBytes))
            val root = doc.documentElement
            if (root != null) {
                pkgName = root.searchAttributeByName("package")?.valueAsString.orEmpty()
                val vnAttr = root.searchAttributeByResourceId(ATTR_VERSION_NAME)
                    ?: root.searchAttributeByName("versionName")
                verName = vnAttr?.valueAsString.orEmpty()
                val vcAttr = root.searchAttributeByResourceId(ATTR_VERSION_CODE)
                    ?: root.searchAttributeByName("versionCode")
                verCode = vcAttr?.data
            }
        }

        if (arscBytes != null && arscBytes.isNotEmpty()) {
            appName = runCatching {
                val strings = ApkWorkspaceEngine.readArscStrings(arscBytes, limit = 1000)
                strings.firstOrNull { it.entryName == "app_name" && it.configQualifier == "default" }?.value
                    ?: strings.firstOrNull { it.entryName == "app_name" }?.value
            }.getOrNull()
        }
        return ApkManifestSummary(pkgName, verName, verCode, appName)
    }

    /**
     * Generates updated `AndroidManifest.xml` (and optionally `resources.arsc` for `app_name`)
     * so developers can install a cloned build side-by-side without editing raw AXML.
     */
    fun applyApkClone(
        apkFile: File,
        overrides: Map<String, ByteArray> = emptyMap(),
        newPackageName: String,
        newAppName: String? = null,
        newVersionName: String? = null,
        newVersionCode: Int? = null
    ): Map<String, ByteArray> {
        val cleanedPkg = newPackageName.trim()
        require(Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$""").matches(cleanedPkg)) {
            "Nama paket tidak valid (contoh: com.example.app.dev)."
        }

        val manifestBytes = overrides["AndroidManifest.xml"]
            ?: ApkWorkspaceEngine.readEntryBytes(apkFile, "AndroidManifest.xml")
        val arscBytes = overrides["resources.arsc"] ?: runCatching {
            ApkWorkspaceEngine.readEntryBytes(apkFile, "resources.arsc")
        }.getOrNull()

        val result = mutableMapOf<String, ByteArray>()

        // Update binary AndroidManifest.xml via ARSCLib
        val doc = ResXmlDocument()
        doc.readBytes(ByteArrayInputStream(manifestBytes))
        val pkgBlock = if (arscBytes != null && arscBytes.isNotEmpty()) {
            runCatching { TableBlock().apply { readBytes(ByteArrayInputStream(arscBytes)) }.pickOne() }.getOrNull()
        } else null
        doc.packageBlock = pkgBlock ?: TableBlock().newPackage(0x7F, cleanedPkg)

        val root = doc.documentElement ?: error("Element <manifest> tidak ditemukan.")
        val pkgAttr = root.searchAttributeByName("package") ?: root.newAttribute().apply { name = "package" }
        pkgAttr.setValueAsString(cleanedPkg)

        if (!newVersionName.isNullOrBlank()) {
            val vnAttr = root.searchAttributeByResourceId(ATTR_VERSION_NAME)
                ?: root.searchAttributeByName("versionName")
                ?: root.newAttribute().apply { setName("versionName", ATTR_VERSION_NAME) }
            vnAttr.setValueAsString(newVersionName.trim())
        }
        if (newVersionCode != null && newVersionCode > 0) {
            val vcAttr = root.searchAttributeByResourceId(ATTR_VERSION_CODE)
                ?: root.searchAttributeByName("versionCode")
                ?: root.newAttribute().apply { setName("versionCode", ATTR_VERSION_CODE) }
            vcAttr.setValueType(ValueType.DEC)
            vcAttr.data = newVersionCode
        }

        doc.refresh()
        result["AndroidManifest.xml"] = doc.bytes

        // Optionally update app_name string inside resources.arsc
        if (!newAppName.isNullOrBlank() && arscBytes != null && arscBytes.isNotEmpty()) {
            val trimmedAppName = newAppName.trim()
            val arscStrings = runCatching { ApkWorkspaceEngine.readArscStrings(arscBytes, limit = 1500) }
                .getOrDefault(emptyList())
            val updates = arscStrings
                .filter { it.entryName == "app_name" }
                .associate { (it.resourceIdHex to it.configQualifier) to trimmedAppName }
            if (updates.isNotEmpty()) {
                result["resources.arsc"] = ApkWorkspaceEngine.updateArscStrings(arscBytes, updates)
            }
        }
        return result
    }

    fun listNativeAbis(
        apkFile: File,
        overrides: Map<String, ByteArray> = emptyMap(),
        deletedPaths: Set<String> = emptySet()
    ): List<AbiStats> {
        val map = linkedMapOf<String, Pair<Int, Long>>()
        val baseEntries = ApkWorkspaceEngine.listEntries(apkFile, overrides.keys)
            .filter { it.path !in deletedPaths }
        val existingSet = baseEntries.map { it.path }.toSet()
        val addedEntries = overrides.keys
            .filter { it !in existingSet && it !in deletedPaths }
            .map { path ->
                ApkEntryItem(
                    path = path,
                    sizeBytes = overrides[path]?.size?.toLong() ?: 0L,
                    compressedSizeBytes = 0L,
                    isStored = false,
                    kind = ApkWorkspaceEngine.classifyEntry(path),
                    isModified = true
                )
            }
        for (entry in addedEntries + baseEntries) {
            if (!entry.path.startsWith("lib/") || !entry.path.endsWith(".so", ignoreCase = true)) continue
            val abi = entry.path.removePrefix("lib/").substringBefore('/')
            if (abi.isBlank() || abi == entry.path) continue
            val size = overrides[entry.path]?.size?.toLong() ?: entry.sizeBytes
            val (c, s) = map[abi] ?: (0 to 0L)
            map[abi] = (c + 1) to (s + size)
        }
        return map.entries.map { (abi, pair) -> AbiStats(abi, pair.first, pair.second) }
            .sortedByDescending { it.totalBytes }
    }

    fun compareApks(
        baseApk: File,
        baseName: String,
        targetApk: File,
        targetName: String,
        targetOverrides: Map<String, ByteArray> = emptyMap(),
        targetDeleted: Set<String> = emptySet()
    ): ApkDiffReport {
        val baseMap = readZipFingerprintMap(baseApk)
        val targetMap = readZipFingerprintMap(targetApk).toMutableMap()
        targetDeleted.forEach { targetMap.remove(it) }
        for ((path, data) in targetOverrides) {
            if (path in targetDeleted) continue
            targetMap[path] = data.size.toLong() to crcOf(data)
        }

        val diffEntries = mutableListOf<ApkDiffEntry>()
        var added = 0
        var removed = 0
        var changed = 0
        var unchanged = 0
        var totalDelta = 0L

        val allKeys = (baseMap.keys + targetMap.keys).sorted()
        for (key in allKeys) {
            val b = baseMap[key]
            val t = targetMap[key]
            when {
                b == null && t != null -> {
                    added++
                    totalDelta += t.first
                    diffEntries.add(ApkDiffEntry(key, DiffStatus.ADDED, 0L, t.first))
                }
                b != null && t == null -> {
                    removed++
                    totalDelta -= b.first
                    diffEntries.add(ApkDiffEntry(key, DiffStatus.REMOVED, b.first, 0L))
                }
                b != null && t != null -> {
                    if (b.first != t.first || b.second != t.second) {
                        changed++
                        totalDelta += (t.first - b.first)
                        diffEntries.add(ApkDiffEntry(key, DiffStatus.CHANGED, b.first, t.first))
                    } else {
                        unchanged++
                    }
                }
            }
        }
        return ApkDiffReport(
            baseName = baseName,
            targetName = targetName,
            addedCount = added,
            removedCount = removed,
            changedCount = changed,
            unchangedCount = unchanged,
            totalSizeDeltaBytes = totalDelta,
            entries = diffEntries
        )
    }

    private fun readZipFingerprintMap(apkFile: File): Map<String, Pair<Long, Long>> {
        val map = linkedMapOf<String, Pair<Long, Long>>()
        ZipFile(apkFile).use { zip ->
            val en = zip.entries()
            while (en.hasMoreElements()) {
                val entry = en.nextElement()
                if (entry.isDirectory) continue
                map[entry.name] = entry.size.coerceAtLeast(0L) to entry.crc
            }
        }
        return map
    }

    private fun crcOf(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value

    fun exportArscStringsJson(entries: List<ArscStringEntry>): String {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().apply {
                    put("id", e.resourceIdHex)
                    put("config", e.configQualifier)
                    put("name", e.entryName)
                    put("value", e.value)
                }
            )
        }
        return arr.toString(2)
    }

    fun importArscStringsJson(jsonText: String): Map<Pair<String, String>, String> {
        val arr = JSONArray(jsonText)
        val updates = linkedMapOf<Pair<String, String>, String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val config = obj.optString("config", "default").ifBlank { "default" }
            if (id.isNotEmpty() && obj.has("value")) {
                updates[id to config] = obj.optString("value")
            }
        }
        return updates
    }
}
