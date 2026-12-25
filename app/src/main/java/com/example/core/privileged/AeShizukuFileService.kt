package com.example.core.privileged

import android.os.Process
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.system.exitProcess

/**
 * Remote service executed inside the Shizuku process (UID 2000 shell or UID 0 root).
 * Do NOT use Android Context APIs inside this class.
 */
class AeShizukuFileService : IAeFileService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun getUid(): Int = Process.myUid()

    override fun listDirectory(path: String?): List<String> {
        if (path.isNullOrBlank()) return emptyList()
        val dir = File(path)
        val children = dir.listFiles() ?: return emptyList()
        return children.map { child ->
            val safeName = child.name.replace('\t', ' ').replace('\n', ' ')
            val isDirFlag = if (child.isDirectory) "1" else "0"
            val size = if (child.isDirectory) 0L else child.length()
            val mod = child.lastModified()
            "$safeName\t$isDirFlag\t$size\t$mod"
        }
    }

    override fun exists(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return File(path).exists()
    }

    override fun isDirectory(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return File(path).isDirectory
    }

    override fun mkdirs(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val dir = File(path)
        return dir.exists() || dir.mkdirs()
    }

    override fun createNewFile(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        file.parentFile?.mkdirs()
        return file.exists() || file.createNewFile()
    }

    override fun renameTo(srcPath: String?, dstPath: String?): Boolean {
        if (srcPath.isNullOrBlank() || dstPath.isNullOrBlank()) return false
        return File(srcPath).renameTo(File(dstPath))
    }

    override fun deleteRecursive(path: String?): Boolean {
        if (path.isNullOrBlank() || path.trimEnd('/') == "") return false
        val target = File(path)
        return if (!target.exists()) true else target.deleteRecursively()
    }

    override fun copyRecursive(srcPath: String?, dstPath: String?): Boolean {
        if (srcPath.isNullOrBlank() || dstPath.isNullOrBlank()) return false
        return runCatching {
            val src = File(srcPath)
            val dst = File(dstPath)
            if (!src.exists()) return false
            if (src.isDirectory) {
                src.copyRecursively(dst, overwrite = true)
            } else {
                dst.parentFile?.mkdirs()
                FileInputStream(src).use { input ->
                    FileOutputStream(dst).use { out ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    override fun getFileLength(path: String?): Long {
        if (path.isNullOrBlank()) return -1L
        val file = File(path)
        return if (file.isFile) file.length() else -1L
    }

    override fun readFileChunk(path: String?, offset: Long, maxBytes: Int): ByteArray {
        if (path.isNullOrBlank() || maxBytes <= 0) return ByteArray(0)
        val file = File(path)
        if (!file.isFile) return ByteArray(0)
        val safeLen = maxBytes.coerceAtMost(256 * 1024)
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                if (offset >= raf.length()) return ByteArray(0)
                raf.seek(offset.coerceAtLeast(0L))
                val toRead = minOf(safeLen.toLong(), raf.length() - offset.coerceAtLeast(0L)).toInt()
                val buffer = ByteArray(toRead)
                val read = raf.read(buffer)
                if (read <= 0) ByteArray(0) else if (read == toRead) buffer else buffer.copyOf(read)
            }
        }.getOrDefault(ByteArray(0))
    }

    override fun writeFileChunk(path: String?, data: ByteArray?, append: Boolean): Boolean {
        if (path.isNullOrBlank() || data == null) return false
        return runCatching {
            val file = File(path)
            file.parentFile?.mkdirs()
            FileOutputStream(file, append).use { out ->
                out.write(data)
            }
            true
        }.getOrDefault(false)
    }
}
