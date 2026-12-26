package com.example.core.tools

import java.io.File
import java.util.Locale

enum class RenameCaseMode(val label: String) {
    UNCHANGED("Tetap"),
    LOWER("kecil"),
    UPPER("BESAR"),
    TITLE("Judul")
}

data class RenameRule(
    val nameTemplate: String = "[N]",
    val extTemplate: String = "[E]",
    val findText: String = "",
    val replaceText: String = "",
    val useRegex: Boolean = false,
    val caseSensitive: Boolean = false,
    val counterStart: Int = 1,
    val counterStep: Int = 1,
    val counterDigits: Int = 2,
    val caseMode: RenameCaseMode = RenameCaseMode.UNCHANGED
)

enum class RenameItemStatus { OK, UNCHANGED, CONFLICT, INVALID }

data class RenamePreviewItem(
    val source: File,
    val oldName: String,
    val newName: String,
    val status: RenameItemStatus,
    val note: String = ""
)

/**
 * Total Commander-style Multi-Rename engine with template tokens ([N], [C], [E]),
 * literal/Regex find-replace, case transforms, live collision checks, and 2-step safe rename.
 */
object BatchRenameEngine {

    private val INVALID_CHARS = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|', '\u0000')

    fun preview(files: List<File>, rule: RenameRule): List<RenamePreviewItem> {
        val rawProposals = files.mapIndexed { idx, file ->
            val oldName = file.name
            val dot = if (!file.isDirectory) oldName.lastIndexOf('.') else -1
            val baseName = if (dot > 0) oldName.substring(0, dot) else oldName
            val ext = if (dot > 0) oldName.substring(dot + 1) else ""

            val counterVal = rule.counterStart + (idx * rule.counterStep)
            val counterStr = counterVal.toString().padStart(rule.counterDigits.coerceIn(1, 8), '0')

            var newBase = rule.nameTemplate
                .replace("[N]", baseName)
                .replace("[C]", counterStr)
                .replace("[E]", ext)

            var newExt = rule.extTemplate
                .replace("[E]", ext)
                .replace("[N]", baseName)
                .replace("[C]", counterStr)
                .trimStart('.')

            if (rule.findText.isNotEmpty()) {
                val applied = applyReplace(newBase, rule)
                if (applied.isFailure) {
                    return@mapIndexed RenamePreviewItem(
                        source = file,
                        oldName = oldName,
                        newName = oldName,
                        status = RenameItemStatus.INVALID,
                        note = "Regex tidak valid"
                    )
                }
                newBase = applied.getOrThrow()
            }

            newBase = applyCase(newBase, rule.caseMode)
            newExt = applyCase(newExt, rule.caseMode)

            val proposed = if (!file.isDirectory && newExt.isNotEmpty()) "$newBase.$newExt" else newBase
            val invalid = proposed.isBlank() || proposed == "." || proposed == ".." ||
                proposed.any { it in INVALID_CHARS }
            when {
                invalid -> RenamePreviewItem(file, oldName, proposed, RenameItemStatus.INVALID, "Nama tidak valid")
                proposed == oldName -> RenamePreviewItem(file, oldName, proposed, RenameItemStatus.UNCHANGED)
                else -> RenamePreviewItem(file, oldName, proposed, RenameItemStatus.OK)
            }
        }

        // Detect collisions inside batch (same parent + lowercase newName)
        val countsByTarget = rawProposals
            .filter { it.status != RenameItemStatus.INVALID }
            .groupingBy { "${it.source.parentFile?.absolutePath ?: ""}/${it.newName.lowercase(Locale.ROOT)}" }
            .eachCount()

        val sourceSet = files.map { it.absolutePath.lowercase(Locale.ROOT) }.toSet()

        return rawProposals.map { item ->
            if (item.status != RenameItemStatus.OK) return@map item
            val key = "${item.source.parentFile?.absolutePath ?: ""}/${item.newName.lowercase(Locale.ROOT)}"
            val targetFile = File(item.source.parentFile, item.newName)
            val collidesWithBatch = (countsByTarget[key] ?: 0) > 1
            val collidesWithExisting = targetFile.exists() && targetFile.absolutePath.lowercase(Locale.ROOT) !in sourceSet
            if (collidesWithBatch || collidesWithExisting) {
                item.copy(
                    status = RenameItemStatus.CONFLICT,
                    note = if (collidesWithBatch) "Duplikat dalam batch" else "File sudah ada"
                )
            } else {
                item
            }
        }
    }

    /**
     * Applies valid rename preview entries safely in two steps (via temp names)
     * so cyclic/shifted names (e.g. a1 -> a2, a2 -> a3) never overwrite each other.
     */
    fun apply(items: List<RenamePreviewItem>): FileOpResult<Int> {
        val blocked = items.filter { it.status == RenameItemStatus.CONFLICT || it.status == RenameItemStatus.INVALID }
        if (blocked.isNotEmpty()) {
            return FileOpResult.Error("Perbaiki ${blocked.size} nama bentrok/tidak valid sebelum menerapkan.")
        }
        val toRename = items.filter { it.status == RenameItemStatus.OK }
        if (toRename.isEmpty()) {
            return FileOpResult.Error("Tidak ada nama file yang berubah.")
        }

        val token = "aetmp_${System.currentTimeMillis()}"
        val staged = mutableListOf<Pair<File, File>>() // temp -> final
        val rollback = mutableListOf<Pair<File, File>>() // temp -> orig

        // Step 1: Move all targets to unique temporary names
        for ((idx, item) in toRename.withIndex()) {
            val parent = item.source.parentFile ?: continue
            val temp = File(parent, ".${token}_$idx")
            val finalDest = File(parent, item.newName)
            if (!item.source.renameTo(temp)) {
                rollback.forEach { (t, orig) -> t.renameTo(orig) }
                return FileOpResult.Error("Gagal rename tahap sementara untuk ${item.oldName}.")
            }
            staged.add(temp to finalDest)
            rollback.add(temp to item.source)
        }

        // Step 2: Move all temporary names to final names
        var renamed = 0
        for ((idx, pair) in staged.withIndex()) {
            val (temp, finalDest) = pair
            if (!temp.renameTo(finalDest)) {
                // Roll back remaining temp files
                temp.renameTo(rollback[idx].second)
                return FileOpResult.Error("Gagal menyelesaikan rename ke ${finalDest.name}.")
            }
            renamed++
        }
        return FileOpResult.Success(renamed, "$renamed item berhasil diubah namanya.")
    }

    private fun applyReplace(input: String, rule: RenameRule): Result<String> = runCatching {
        if (rule.useRegex) {
            val opts = if (rule.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex(rule.findText, opts).replace(input, rule.replaceText)
        } else {
            input.replace(rule.findText, rule.replaceText, ignoreCase = !rule.caseSensitive)
        }
    }

    private fun applyCase(text: String, mode: RenameCaseMode): String = when (mode) {
        RenameCaseMode.UNCHANGED -> text
        RenameCaseMode.LOWER -> text.lowercase(Locale.ROOT)
        RenameCaseMode.UPPER -> text.uppercase(Locale.ROOT)
        RenameCaseMode.TITLE -> text.split(' ').joinToString(" ") { word ->
            if (word.isEmpty()) word else word.replaceFirstChar { it.titlecase(Locale.getDefault()) }
        }
    }
}
