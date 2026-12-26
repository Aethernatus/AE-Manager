package com.example.core.tools

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class TransferStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class TransferJob(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val sourceLabel: String,
    val destinationLabel: String,
    val status: TransferStatus = TransferStatus.QUEUED,
    val progress: Float = 0f,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L,
    val detail: String = "",
    val startedAtMillis: Long = System.currentTimeMillis()
)

data class OperationLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMillis: Long = System.currentTimeMillis(),
    val action: String,
    val summary: String,
    val success: Boolean
)

data class RenameUndoEntry(
    val parentDirPath: String,
    val oldName: String,
    val newName: String
)

data class RenameUndoBatch(
    val createdAtMillis: Long = System.currentTimeMillis(),
    val entries: List<RenameUndoEntry>
)

/**
 * Coordinates background transfer jobs with live progress, cancellation,
 * an operation log, and last-batch Multi-Rename undo snapshots.
 */
object TransferQueueManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runningJobs = mutableMapOf<String, Job>()

    private val _jobs = MutableStateFlow<List<TransferJob>>(emptyList())
    val jobs: StateFlow<List<TransferJob>> = _jobs.asStateFlow()

    private val _logs = MutableStateFlow<List<OperationLogEntry>>(emptyList())
    val logs: StateFlow<List<OperationLogEntry>> = _logs.asStateFlow()

    private val _lastRenameUndo = MutableStateFlow<RenameUndoBatch?>(null)
    val lastRenameUndo: StateFlow<RenameUndoBatch?> = _lastRenameUndo.asStateFlow()

    fun enqueue(
        title: String,
        sourceLabel: String,
        destinationLabel: String,
        totalBytes: Long = 0L,
        action: suspend (
            updateProgress: (progress: Float, bytes: Long, detail: String) -> Unit
        ) -> String
    ): String {
        val jobId = UUID.randomUUID().toString()
        val initial = TransferJob(
            id = jobId,
            title = title,
            sourceLabel = sourceLabel,
            destinationLabel = destinationLabel,
            status = TransferStatus.QUEUED,
            totalBytes = totalBytes
        )
        _jobs.update { listOf(initial) + it.take(49) }

        val coroutineJob = scope.launch {
            updateJob(jobId) { it.copy(status = TransferStatus.RUNNING, detail = "Memulai...") }
            try {
                val resultDetail = action { progress, bytes, detail ->
                    updateJob(jobId) {
                        it.copy(
                            status = TransferStatus.RUNNING,
                            progress = progress.coerceIn(0f, 1f),
                            bytesTransferred = bytes,
                            detail = detail
                        )
                    }
                }
                updateJob(jobId) {
                    it.copy(
                        status = TransferStatus.COMPLETED,
                        progress = 1f,
                        detail = resultDetail
                    )
                }
                addLog(title, resultDetail, true)
            } catch (_: CancellationException) {
                updateJob(jobId) {
                    it.copy(status = TransferStatus.CANCELLED, detail = "Dibatalkan")
                }
                addLog(title, "Dibatalkan oleh pengguna", false)
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                updateJob(jobId) {
                    it.copy(status = TransferStatus.FAILED, detail = msg)
                }
                addLog(title, msg, false)
            } finally {
                synchronized(runningJobs) {
                    runningJobs.remove(jobId)
                }
            }
        }
        synchronized(runningJobs) {
            runningJobs[jobId] = coroutineJob
        }
        return jobId
    }

    fun cancel(jobId: String) {
        val job = synchronized(runningJobs) { runningJobs[jobId] }
        job?.cancel()
        updateJob(jobId) {
            if (it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED) {
                it.copy(status = TransferStatus.CANCELLED, detail = "Membatalkan...")
            } else it
        }
    }

    fun clearFinished() {
        _jobs.update { list ->
            list.filter { it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED }
        }
    }

    fun addLog(action: String, summary: String, success: Boolean) {
        _logs.update {
            listOf(
                OperationLogEntry(action = action, summary = summary, success = success)
            ) + it.take(199)
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun saveRenameUndo(entries: List<RenameUndoEntry>) {
        if (entries.isNotEmpty()) {
            _lastRenameUndo.value = RenameUndoBatch(entries = entries)
        }
    }

    fun undoLastRename(): Result<Int> = runCatching {
        val batch = _lastRenameUndo.value ?: error("Tidak ada riwayat Multi-Rename untuk di-undo")
        // Two-step rename using temp names to avoid collisions on swap/chain renames
        val tempPairs = mutableListOf<Pair<File, File>>()
        val suffix = ".ae_undo_${System.nanoTime()}"
        for ((index, entry) in batch.entries.withIndex()) {
            val current = File(entry.parentDirPath, entry.newName)
            if (!current.exists()) continue
            val temp = File(entry.parentDirPath, "${entry.newName}$suffix$index")
            if (current.renameTo(temp)) {
                tempPairs.add(temp to File(entry.parentDirPath, entry.oldName))
            } else {
                error("Gagal menyiapkan undo untuk ${entry.newName}")
            }
        }
        var restored = 0
        for ((temp, original) in tempPairs) {
            if (original.exists()) {
                error("Target asli sudah ada: ${original.name}")
            }
            if (temp.renameTo(original)) restored++
        }
        _lastRenameUndo.value = null
        addLog("Undo Multi-Rename", "$restored file dikembalikan ke nama awal", true)
        restored
    }

    private fun updateJob(jobId: String, transform: (TransferJob) -> TransferJob) {
        _jobs.update { list ->
            list.map { if (it.id == jobId) transform(it) else it }
        }
    }
}
