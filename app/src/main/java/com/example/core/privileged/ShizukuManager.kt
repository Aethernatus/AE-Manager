package com.example.core.privileged

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.example.core.tools.FileManagerEngine
import com.example.core.tools.FileOpResult
import com.example.core.tools.ManagedFileEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

enum class ShizukuStatus(val label: String) {
    NOT_INSTALLED("Belum Terpasang"),
    NOT_RUNNING("Tidak Aktif"),
    PERMISSION_REQUIRED("Perlu Izin"),
    CONNECTING("Menghubungkan…"),
    READY("Siap")
}

/**
 * Manages Shizuku binder lifecycle, permission requests, and chunked IPC operations
 * against [AeShizukuFileService] (UID 2000 shell or UID 0 root).
 */
object ShizukuManager {

    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQ_CODE_SHIZUKU = 4102
    private const val CHUNK_SIZE = 128 * 1024

    private val _status = MutableStateFlow(ShizukuStatus.NOT_RUNNING)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    @Volatile
    private var fileService: IAeFileService? = null

    @Volatile
    private var initialized = false

    @Volatile
    private var appContext: Context? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
        if (_status.value == ShizukuStatus.READY || hasPermissionSafe()) {
            bindServiceIfReady()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        fileService = null
        refreshStatus()
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQ_CODE_SHIZUKU) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                bindServiceIfReady()
            } else {
                _status.value = ShizukuStatus.PERMISSION_REQUIRED
            }
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) {
                fileService = IAeFileService.Stub.asInterface(binder)
                _status.value = ShizukuStatus.READY
            } else {
                fileService = null
                refreshStatus()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            fileService = null
            refreshStatus()
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        if (initialized) {
            refreshStatus()
            return
        }
        initialized = true
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionListener)
        }
        refreshStatus()
    }

    fun isShizukuInstalled(context: Context): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    fun isBinderAliveSafe(): Boolean {
        return runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    }

    private fun hasPermissionSafe(): Boolean {
        return runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun refreshStatus(): ShizukuStatus {
        val ctx = appContext
        val next = when {
            ctx != null && !isShizukuInstalled(ctx) -> ShizukuStatus.NOT_INSTALLED
            !isBinderAliveSafe() -> ShizukuStatus.NOT_RUNNING
            !hasPermissionSafe() -> ShizukuStatus.PERMISSION_REQUIRED
            fileService != null && runCatching { fileService?.asBinder()?.pingBinder() == true }.getOrDefault(false) -> ShizukuStatus.READY
            else -> ShizukuStatus.CONNECTING
        }
        _status.value = next
        return next
    }

    fun requestPermissionOrConnect(): FileOpResult<Unit> {
        val ctx = appContext ?: return FileOpResult.Error("Shizuku belum diinisialisasi.")
        if (!isShizukuInstalled(ctx)) {
            return FileOpResult.Error("Aplikasi Shizuku belum terpasang. Pasang Shizuku terlebih dahulu untuk mode non-root.")
        }
        if (!isBinderAliveSafe()) {
            return FileOpResult.Error("Layanan Shizuku belum berjalan. Buka aplikasi Shizuku dan aktifkan lewat Wireless Debugging.")
        }
        return if (hasPermissionSafe()) {
            bindServiceIfReady()
            FileOpResult.Success(Unit, "Menghubungkan ke layanan Shizuku…")
        } else {
            runCatching {
                Shizuku.requestPermission(REQ_CODE_SHIZUKU)
                FileOpResult.Success(Unit, "Meminta izin Shizuku…")
            }.getOrElse { e ->
                FileOpResult.Error("Gagal meminta izin Shizuku: ${e.message}")
            }
        }
    }

    private fun buildServiceArgs(ctx: Context): Shizuku.UserServiceArgs {
        return Shizuku.UserServiceArgs(
            ComponentName(ctx.packageName, AeShizukuFileService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("ae_shizuku_fs")
            .tag("AeShizukuFileService")
            .version(1)
    }

    fun bindServiceIfReady() {
        val ctx = appContext ?: return
        if (!isBinderAliveSafe() || !hasPermissionSafe()) {
            refreshStatus()
            return
        }
        if (fileService?.asBinder()?.pingBinder() == true) {
            _status.value = ShizukuStatus.READY
            return
        }
        _status.value = ShizukuStatus.CONNECTING
        runCatching {
            Shizuku.bindUserService(buildServiceArgs(ctx), serviceConnection)
        }.onFailure {
            _status.value = ShizukuStatus.NOT_RUNNING
        }
    }

    private fun requireService(): IAeFileService? {
        val svc = fileService
        if (svc != null && runCatching { svc.asBinder().pingBinder() }.getOrDefault(false)) {
            return svc
        }
        bindServiceIfReady()
        return null
    }

    fun parseDirectoryLines(baseDir: String, lines: List<String>): List<ManagedFileEntry> {
        val normBase = baseDir.trimEnd('/').ifEmpty { "/" }
        return lines.mapNotNull { row ->
            val parts = row.split('\t')
            if (parts.size < 4) return@mapNotNull null
            val name = parts[0]
            val isDir = parts[1] == "1"
            val size = parts[2].toLongOrNull() ?: 0L
            val mod = parts[3].toLongOrNull() ?: 0L
            val fullPath = if (normBase == "/") "/$name" else "$normBase/$name"
            ManagedFileEntry(
                key = "shizuku:$fullPath",
                name = name,
                absolutePath = fullPath,
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else size,
                lastModifiedMillis = mod,
                kind = FileManagerEngine.classifyKind(name, isDir),
                accessMode = StorageAccessMode.SHIZUKU
            )
        }
    }

    fun listDirectory(path: String): FileOpResult<List<ManagedFileEntry>> {
        val svc = requireService() ?: return FileOpResult.Error(
            when (refreshStatus()) {
                ShizukuStatus.NOT_INSTALLED -> "Shizuku belum terpasang."
                ShizukuStatus.NOT_RUNNING -> "Layanan Shizuku belum berjalan."
                ShizukuStatus.PERMISSION_REQUIRED -> "Izin Shizuku belum diberikan. Ketuk 'Aktifkan Shizuku'."
                else -> "Sedang menghubungkan ke layanan Shizuku, coba lagi sesaat."
            }
        )
        return runCatching {
            val raw = svc.listDirectory(path) ?: emptyList()
            val entries = parseDirectoryLines(path, raw)
            FileOpResult.Success(entries, "${entries.size} item (Shizuku)")
        }.getOrElse { e ->
            FileOpResult.Error("Gagal membaca via Shizuku: ${e.message}")
        }
    }

    fun copy(srcPath: String, destDir: String): FileOpResult<Unit> {
        val svc = requireService() ?: return FileOpResult.Error("Layanan Shizuku belum siap.")
        val dst = "${destDir.trimEnd('/')}/${File(srcPath).name}"
        return if (runCatching { svc.copyRecursive(srcPath, dst) }.getOrDefault(false)) {
            FileOpResult.Success(Unit, "Berhasil menyalin (Shizuku).")
        } else {
            FileOpResult.Error("Gagal menyalin via Shizuku.")
        }
    }

    fun move(srcPath: String, destDir: String): FileOpResult<Unit> {
        val svc = requireService() ?: return FileOpResult.Error("Layanan Shizuku belum siap.")
        val dst = "${destDir.trimEnd('/')}/${File(srcPath).name}"
        return runCatching {
            if (svc.renameTo(srcPath, dst)) {
                FileOpResult.Success(Unit, "Berhasil memindahkan (Shizuku).")
            } else if (svc.copyRecursive(srcPath, dst) && svc.deleteRecursive(srcPath)) {
                FileOpResult.Success(Unit, "Berhasil memindahkan (Shizuku).")
            } else {
                FileOpResult.Error("Gagal memindahkan via Shizuku.")
            }
        }.getOrElse { e -> FileOpResult.Error("Gagal memindahkan via Shizuku: ${e.message}") }
    }

    fun rename(srcPath: String, newName: String): FileOpResult<String> {
        val svc = requireService() ?: return FileOpResult.Error("Layanan Shizuku belum siap.")
        val parent = StoragePermissionHelper.getParentPath(srcPath) ?: "/"
        val dst = if (parent == "/") "/$newName" else "$parent/$newName"
        return if (runCatching { svc.renameTo(srcPath, dst) }.getOrDefault(false)) {
            FileOpResult.Success(dst, "Nama diubah ke $newName (Shizuku).")
        } else {
            FileOpResult.Error("Gagal mengubah nama via Shizuku.")
        }
    }

    fun delete(path: String): FileOpResult<Unit> {
        val svc = requireService() ?: return FileOpResult.Error("Layanan Shizuku belum siap.")
        return if (runCatching { svc.deleteRecursive(path) }.getOrDefault(false)) {
            FileOpResult.Success(Unit, "Berhasil dihapus (Shizuku).")
        } else {
            FileOpResult.Error("Gagal menghapus via Shizuku.")
        }
    }

    fun mkdir(path: String): FileOpResult<Unit> {
        val svc = requireService() ?: return FileOpResult.Error("Layanan Shizuku belum siap.")
        return if (runCatching { svc.mkdirs(path) }.getOrDefault(false)) {
            FileOpResult.Success(Unit, "Folder dibuat (Shizuku).")
        } else {
            FileOpResult.Error("Gagal membuat folder via Shizuku.")
        }
    }

    fun createFile(path: String): FileOpResult<Unit> {
        val svc = requireService() ?: return FileOpResult.Error("Layanan Shizuku belum siap.")
        return if (runCatching { svc.createNewFile(path) }.getOrDefault(false)) {
            FileOpResult.Success(Unit, "File dibuat (Shizuku).")
        } else {
            FileOpResult.Error("Gagal membuat file via Shizuku.")
        }
    }

    fun stageToCache(remotePath: String, cacheFile: File): FileOpResult<File> {
        val svc = requireService() ?: return FileOpResult.Error("Layanan Shizuku belum siap.")
        return runCatching {
            val total = svc.getFileLength(remotePath)
            if (total < 0L) return FileOpResult.Error("File tidak dapat dibaca via Shizuku.")
            cacheFile.parentFile?.mkdirs()
            FileOutputStream(cacheFile).use { out ->
                var offset = 0L
                while (offset < total) {
                    val chunk = svc.readFileChunk(remotePath, offset, CHUNK_SIZE)
                    if (chunk == null || chunk.isEmpty()) break
                    out.write(chunk)
                    offset += chunk.size
                }
            }
            FileOpResult.Success(cacheFile, "File disalin dari Shizuku.")
        }.getOrElse { e ->
            FileOpResult.Error("Gagal membaca file via Shizuku: ${e.message}")
        }
    }

    fun writeBackFromCache(localFile: File, remotePath: String): FileOpResult<Unit> {
        val svc = requireService() ?: return FileOpResult.Error("Layanan Shizuku belum siap.")
        if (!localFile.isFile) return FileOpResult.Error("File lokal tidak valid.")
        return runCatching {
            val buffer = ByteArray(CHUNK_SIZE)
            var first = true
            FileInputStream(localFile).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    val payload = if (read == buffer.size) buffer else buffer.copyOf(read)
                    if (!svc.writeFileChunk(remotePath, payload, !first)) {
                        return FileOpResult.Error("Gagal menulis chunk ke Shizuku.")
                    }
                    first = false
                }
            }
            if (first) {
                if (!svc.writeFileChunk(remotePath, ByteArray(0), false)) {
                    return FileOpResult.Error("Gagal menulis file kosong ke Shizuku.")
                }
            }
            FileOpResult.Success(Unit, "Disimpan kembali via Shizuku.")
        }.getOrElse { e ->
            FileOpResult.Error("Gagal menyimpan file via Shizuku: ${e.message}")
        }
    }
}
