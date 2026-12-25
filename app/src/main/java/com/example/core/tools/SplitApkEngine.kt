package com.example.core.tools

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

enum class SplitPartKind(val label: String) {
    BASE("Base"),
    ABI("ABI"),
    DENSITY("Densitas"),
    LOCALE("Bahasa"),
    FEATURE("Fitur/Lainnya")
}

data class SplitApkPart(
    val entryName: String,
    val sizeBytes: Long,
    val kind: SplitPartKind,
    val selected: Boolean = true
)

data class SplitBundleInfo(
    val bundleFile: File,
    val parts: List<SplitApkPart>,
    val totalSizeBytes: Long
)

data class SplitMergeResult(
    val outputApk: File,
    val mergedPartsCount: Int,
    val totalEntriesWritten: Int,
    val manifestCleaned: Boolean
)

/**
 * Inspects `.apks`, `.xapk`, `.apkm`, or `.zip` split APK bundles and merges selected splits
 * into a single unsigned APK ready for signing inside KeyForge Studio.
 */
object SplitApkEngine {

    private val KNOWN_ABIS = listOf("arm64_v8a", "armeabi_v7a", "x86_64", "x86")
    private val KNOWN_DENSITIES = listOf("ldpi", "mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi", "tvdpi", "anydpi")

    fun inspectBundle(bundleFile: File): SplitBundleInfo {
        val parts = mutableListOf<SplitApkPart>()
        var total = 0L
        ZipFile(bundleFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val name = entry.name.replace('\\', '/')
                if (!name.lowercase(Locale.ROOT).endsWith(".apk")) continue
                val size = entry.size.coerceAtLeast(0L)
                total += size
                parts.add(
                    SplitApkPart(
                        entryName = name,
                        sizeBytes = size,
                        kind = classifySplit(name),
                        selected = true
                    )
                )
            }
        }
        val sorted = parts.sortedWith(compareBy<SplitApkPart> {
            when (it.kind) {
                SplitPartKind.BASE -> 0
                SplitPartKind.ABI -> 1
                SplitPartKind.DENSITY -> 2
                SplitPartKind.LOCALE -> 3
                SplitPartKind.FEATURE -> 4
            }
        }.thenBy { it.entryName })
        return SplitBundleInfo(bundleFile = bundleFile, parts = sorted, totalSizeBytes = total)
    }

    fun mergeSelectedSplits(
        bundleFile: File,
        selectedEntryNames: Set<String>,
        outputApk: File
    ): FileOpResult<SplitMergeResult> {
        if (selectedEntryNames.isEmpty()) {
            return FileOpResult.Error("Pilih minimal base APK untuk digabung.")
        }
        val tempDir = File(outputApk.parentFile ?: File("."), ".split_tmp_${System.nanoTime()}")
        return try {
            tempDir.mkdirs()
            val extractedApks = mutableListOf<Pair<String, File>>()
            ZipFile(bundleFile).use { bundleZip ->
                selectedEntryNames.forEachIndexed { idx, entryName ->
                    val entry = bundleZip.getEntry(entryName) ?: return@forEachIndexed
                    val target = File(tempDir, "part_${idx}_${File(entryName).name.replace('/', '_')}")
                    bundleZip.getInputStream(entry).use { input ->
                        FileOutputStream(target).use { out -> input.copyTo(out) }
                    }
                    extractedApks.add(entryName to target)
                }
            }
            if (extractedApks.isEmpty()) {
                return FileOpResult.Error("Tidak ada APK split yang cocok dalam bundle.")
            }

            // Order base.apk first so its AndroidManifest.xml and resources.arsc take priority
            val ordered = extractedApks.sortedBy { (name, _) ->
                if (classifySplit(name) == SplitPartKind.BASE) 0 else 1
            }
            val baseFile = ordered.first().second
            val baseManifestBytes = readAndCleanManifest(baseFile)
            val manifestCleaned = baseManifestBytes != null

            outputApk.parentFile?.mkdirs()
            val writtenNames = hashSetOf<String>()
            var entriesCount = 0

            ZipOutputStream(BufferedOutputStream(FileOutputStream(outputApk))).use { zos ->
                // Write cleaned AndroidManifest.xml first if ARSCLib succeeded
                if (baseManifestBytes != null) {
                    zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                    zos.write(baseManifestBytes)
                    zos.closeEntry()
                    writtenNames.add("AndroidManifest.xml")
                    entriesCount++
                }

                // Merge entries from base first, then splits (skip old META-INF signatures & duplicate manifest/arsc)
                for ((idx, pair) in ordered.withIndex()) {
                    val isBase = idx == 0
                    ZipFile(pair.second).use { partZip ->
                        val partEntries = partZip.entries()
                        while (partEntries.hasMoreElements()) {
                            val e = partEntries.nextElement()
                            if (e.isDirectory) continue
                            val name = e.name.replace('\\', '/')
                            if (shouldSkipDuringMerge(name, isBase, writtenNames)) continue

                            val outEntry = ZipEntry(name).apply {
                                time = e.time
                                if (name.endsWith(".so") || name == "resources.arsc") {
                                    // Preserve stored uncompressed layout for alignment compatibility
                                    val rawBytes = partZip.getInputStream(e).use { it.readBytes() }
                                    method = ZipEntry.STORED
                                    size = rawBytes.size.toLong()
                                    compressedSize = rawBytes.size.toLong()
                                    crc = java.util.zip.CRC32().apply { update(rawBytes) }.value
                                    zos.putNextEntry(this)
                                    zos.write(rawBytes)
                                    zos.closeEntry()
                                    writtenNames.add(name)
                                    entriesCount++
                                    continue
                                }
                            }
                            zos.putNextEntry(outEntry)
                            partZip.getInputStream(e).use { it.copyTo(zos) }
                            zos.closeEntry()
                            writtenNames.add(name)
                            entriesCount++
                        }
                    }
                }
            }

            FileOpResult.Success(
                SplitMergeResult(
                    outputApk = outputApk,
                    mergedPartsCount = ordered.size,
                    totalEntriesWritten = entriesCount,
                    manifestCleaned = manifestCleaned
                ),
                "Berhasil menggabung ${ordered.size} split APK menjadi ${outputApk.name} ($entriesCount entri)."
            )
        } catch (e: Exception) {
            outputApk.delete()
            FileOpResult.Error("Gagal menggabung split APK: ${e.message ?: e::class.java.simpleName}")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun shouldSkipDuringMerge(name: String, isBase: Boolean, writtenNames: Set<String>): Boolean {
        val upper = name.uppercase(Locale.ROOT)
        // Strip old signatures because merged APK must be re-signed
        if (upper.startsWith("META-INF/") &&
            (upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC") ||
                upper.endsWith(".SF") || upper == "META-INF/MANIFEST.MF")
        ) return true
        // Skip split-only manifests and duplicate entries
        if (!isBase && (name == "AndroidManifest.xml" || name == "resources.arsc")) return true
        return writtenNames.contains(name)
    }

    private fun readAndCleanManifest(baseApk: File): ByteArray? {
        return runCatching {
            val module = ApkModule.loadApkFile(baseApk)
            val manifest: AndroidManifestBlock = module.androidManifest
            val root = manifest.manifestElement
            // Remove split requirement metadata so merged APK behaves as standalone
            listOf("isSplitRequired", "requiredSplitTypes", "splitTypes").forEach { attrName ->
                root.searchAttributeByName(attrName)?.let { root.removeAttribute(it) }
            }
            // Also clear split-required meta-data tags if present
            val appEl = manifest.applicationElement
            if (appEl != null) {
                val metaNodes = appEl.listElements("meta-data").toList()
                metaNodes.forEach { meta ->
                    val nameAttr = meta.searchAttributeByName("name")?.valueAsString.orEmpty()
                    if (nameAttr == "com.android.vending.splits.required" ||
                        nameAttr == "com.android.stamp.type"
                    ) {
                        appEl.remove(meta)
                    }
                }
            }
            manifest.refresh()
            manifest.bytes
        }.getOrNull()
    }

    private fun classifySplit(entryName: String): SplitPartKind {
        val lower = entryName.substringAfterLast('/').lowercase(Locale.ROOT)
        return when {
            lower == "base.apk" || (!lower.contains("config.") && !lower.startsWith("split_")) -> SplitPartKind.BASE
            KNOWN_ABIS.any { lower.contains(it) || lower.contains(it.replace('_', '-')) } -> SplitPartKind.ABI
            KNOWN_DENSITIES.any { lower.contains(it) } -> SplitPartKind.DENSITY
            Regex("""config\.[a-z]{2}(?:_[a-z]{2})?\.apk$""").containsMatchIn(lower) -> SplitPartKind.LOCALE
            else -> SplitPartKind.FEATURE
        }
    }
}
