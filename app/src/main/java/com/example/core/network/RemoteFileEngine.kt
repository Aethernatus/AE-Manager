package com.example.core.network

import com.example.core.tools.FileManagerEngine
import com.example.core.tools.FileOpResult
import com.example.core.tools.ManagedFileEntry
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPSClient
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.EnumSet
import java.util.Locale
import java.util.Properties
import java.util.concurrent.TimeUnit

data class WebDavEntry(
    val href: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long
)

/**
 * Unified pure-JVM network file client supporting:
 * - FTP / FTPS (`commons-net`)
 * - SFTP (`mwiede/jsch` with modern RSA-SHA2 & Ed25519 support)
 * - SMB2 / SMB3 (`smbj`)
 * - WebDAV (`OkHttp` + pure Kotlin XML PROPFIND parser)
 */
object RemoteFileEngine {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    fun listDirectory(
        profile: RemoteProfile,
        password: String,
        remotePath: String
    ): FileOpResult<List<ManagedFileEntry>> {
        val norm = normalizeRemotePath(remotePath)
        return try {
            val entries = when (profile.protocol) {
                RemoteProtocol.FTP, RemoteProtocol.FTPS -> listFtp(profile, password, norm)
                RemoteProtocol.SFTP -> listSftp(profile, password, norm)
                RemoteProtocol.SMB -> listSmb(profile, password, norm)
                RemoteProtocol.WEBDAV -> listWebDav(profile, password, norm)
            }
            FileOpResult.Success(entries, "${entries.size} item dimuat.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal memuat ${profile.protocol.label}: ${e.message ?: e::class.java.simpleName}")
        }
    }

    fun testConnection(profile: RemoteProfile, password: String): FileOpResult<String> {
        return when (val r = listDirectory(profile, password, profile.basePath)) {
            is FileOpResult.Success -> FileOpResult.Success("OK", "Koneksi ${profile.protocol.label} berhasil (${r.value.size} item).")
            is FileOpResult.Error -> r
        }
    }

    fun downloadFile(
        profile: RemoteProfile,
        password: String,
        remotePath: String,
        destFile: File,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): FileOpResult<File> {
        return try {
            destFile.parentFile?.mkdirs()
            when (profile.protocol) {
                RemoteProtocol.FTP, RemoteProtocol.FTPS -> downloadFtp(profile, password, remotePath, destFile, onProgress)
                RemoteProtocol.SFTP -> downloadSftp(profile, password, remotePath, destFile, onProgress)
                RemoteProtocol.SMB -> downloadSmb(profile, password, remotePath, destFile, onProgress)
                RemoteProtocol.WEBDAV -> downloadWebDav(profile, password, remotePath, destFile, onProgress)
            }
            FileOpResult.Success(destFile, "Diunduh: ${destFile.name}")
        } catch (e: Exception) {
            destFile.delete()
            FileOpResult.Error("Gagal mengunduh: ${e.message ?: e::class.java.simpleName}")
        }
    }

    fun uploadFile(
        profile: RemoteProfile,
        password: String,
        localFile: File,
        remoteDir: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): FileOpResult<Unit> {
        if (!localFile.exists() || !localFile.isFile) return FileOpResult.Error("File lokal tidak ditemukan.")
        val targetPath = joinRemotePath(remoteDir, localFile.name)
        return try {
            when (profile.protocol) {
                RemoteProtocol.FTP, RemoteProtocol.FTPS -> uploadFtp(profile, password, localFile, targetPath, onProgress)
                RemoteProtocol.SFTP -> uploadSftp(profile, password, localFile, targetPath, onProgress)
                RemoteProtocol.SMB -> uploadSmb(profile, password, localFile, targetPath, onProgress)
                RemoteProtocol.WEBDAV -> uploadWebDav(profile, password, localFile, targetPath)
            }
            onProgress(localFile.length(), localFile.length())
            FileOpResult.Success(Unit, "Diunggah: ${localFile.name}")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal mengunggah: ${e.message ?: e::class.java.simpleName}")
        }
    }

    fun createDirectory(profile: RemoteProfile, password: String, parentDir: String, name: String): FileOpResult<Unit> {
        val target = joinRemotePath(parentDir, FileManagerEngine.sanitizeName(name))
        return try {
            when (profile.protocol) {
                RemoteProtocol.FTP, RemoteProtocol.FTPS -> withFtp(profile, password) { ftp ->
                    if (!ftp.makeDirectory(target)) throw IllegalStateException(ftp.replyString)
                }
                RemoteProtocol.SFTP -> withSftp(profile, password) { sftp -> sftp.mkdir(target) }
                RemoteProtocol.SMB -> withSmbShare(profile, password) { share ->
                    share.mkdir(toSmbPath(target))
                }
                RemoteProtocol.WEBDAV -> {
                    val req = webDavRequest(profile, password, target)
                        .method("MKCOL", null)
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful && resp.code != 201) {
                            throw IllegalStateException("HTTP ${resp.code}")
                        }
                    }
                }
            }
            FileOpResult.Success(Unit, "Folder dibuat: $name")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal buat folder remote: ${e.message ?: e::class.java.simpleName}")
        }
    }

    fun deleteEntry(profile: RemoteProfile, password: String, remotePath: String, isDirectory: Boolean): FileOpResult<Unit> {
        return try {
            when (profile.protocol) {
                RemoteProtocol.FTP, RemoteProtocol.FTPS -> withFtp(profile, password) { ftp ->
                    val ok = if (isDirectory) ftp.removeDirectory(remotePath) else ftp.deleteFile(remotePath)
                    if (!ok) throw IllegalStateException(ftp.replyString)
                }
                RemoteProtocol.SFTP -> withSftp(profile, password) { sftp ->
                    if (isDirectory) sftp.rmdir(remotePath) else sftp.rm(remotePath)
                }
                RemoteProtocol.SMB -> withSmbShare(profile, password) { share ->
                    val sp = toSmbPath(remotePath)
                    if (isDirectory) share.rmdir(sp, true) else share.rm(sp)
                }
                RemoteProtocol.WEBDAV -> {
                    val req = webDavRequest(profile, password, remotePath).delete().build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful && resp.code != 204) throw IllegalStateException("HTTP ${resp.code}")
                    }
                }
            }
            FileOpResult.Success(Unit, "Item remote dihapus.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal hapus remote: ${e.message ?: e::class.java.simpleName}")
        }
    }

    fun renameEntry(profile: RemoteProfile, password: String, remotePath: String, newName: String): FileOpResult<Unit> {
        val parent = getParentRemotePath(remotePath) ?: "/"
        val newPath = joinRemotePath(parent, FileManagerEngine.sanitizeName(newName))
        return try {
            when (profile.protocol) {
                RemoteProtocol.FTP, RemoteProtocol.FTPS -> withFtp(profile, password) { ftp ->
                    if (!ftp.rename(remotePath, newPath)) throw IllegalStateException(ftp.replyString)
                }
                RemoteProtocol.SFTP -> withSftp(profile, password) { sftp -> sftp.rename(remotePath, newPath) }
                RemoteProtocol.SMB -> withSmbShare(profile, password) { share ->
                    share.openFile(
                        toSmbPath(remotePath),
                        EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_WRITE),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null
                    ).use { f -> f.rename(toSmbPath(newPath), false) }
                }
                RemoteProtocol.WEBDAV -> {
                    val destUrl = buildWebDavUrl(profile, newPath)
                    val req = webDavRequest(profile, password, remotePath)
                        .method("MOVE", null)
                        .header("Destination", destUrl)
                        .header("Overwrite", "F")
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful && resp.code != 201 && resp.code != 204) {
                            throw IllegalStateException("HTTP ${resp.code}")
                        }
                    }
                }
            }
            FileOpResult.Success(Unit, "Berhasil diganti menjadi $newName")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal rename remote: ${e.message ?: e::class.java.simpleName}")
        }
    }

    // --- FTP / FTPS ---
    private fun <T> withFtp(profile: RemoteProfile, password: String, block: (FTPClient) -> T): T {
        val ftp: FTPClient = if (profile.protocol == RemoteProtocol.FTPS) {
            FTPSClient("TLS", false)
        } else {
            FTPClient()
        }
        ftp.connectTimeout = 15_000
        ftp.defaultTimeout = 30_000
        ftp.controlEncoding = "UTF-8"
        try {
            ftp.connect(profile.host, profile.port)
            val user = profile.username.ifBlank { "anonymous" }
            val pass = if (profile.username.isBlank()) "guest@local" else password
            if (!ftp.login(user, pass)) {
                throw IllegalStateException("Login FTP gagal: ${ftp.replyString}")
            }
            if (ftp is FTPSClient) {
                ftp.execPBSZ(0)
                ftp.execPROT("P")
            }
            ftp.setFileType(FTP.BINARY_FILE_TYPE)
            if (profile.passiveMode) ftp.enterLocalPassiveMode() else ftp.enterLocalActiveMode()
            return block(ftp)
        } finally {
            runCatching { if (ftp.isConnected) { ftp.logout(); ftp.disconnect() } }
        }
    }

    private fun listFtp(profile: RemoteProfile, password: String, path: String): List<ManagedFileEntry> =
        withFtp(profile, password) { ftp ->
            ftp.listFiles(path).orEmpty()
                .filter { it.name != "." && it.name != ".." }
                .map { f ->
                    val full = joinRemotePath(path, f.name)
                    ManagedFileEntry(
                        key = "remote:${profile.id}:$full",
                        name = f.name,
                        absolutePath = full,
                        isDirectory = f.isDirectory,
                        sizeBytes = f.size.coerceAtLeast(0L),
                        lastModifiedMillis = f.timestamp?.timeInMillis ?: 0L,
                        kind = FileManagerEngine.classifyKind(f.name, f.isDirectory)
                    )
                }
        }

    private fun downloadFtp(profile: RemoteProfile, password: String, remotePath: String, dest: File, onProgress: (Long, Long) -> Unit) {
        withFtp(profile, password) { ftp ->
            val input = ftp.retrieveFileStream(remotePath)
                ?: throw IllegalStateException("Gagal membuka stream FTP: ${ftp.replyString}")
            copyStreamWithProgress(input, dest, -1L, onProgress)
            if (!ftp.completePendingCommand()) {
                throw IllegalStateException("Transfer FTP tidak tuntas.")
            }
        }
    }

    private fun uploadFtp(profile: RemoteProfile, password: String, src: File, targetPath: String, onProgress: (Long, Long) -> Unit) {
        withFtp(profile, password) { ftp ->
            BufferedInputStream(FileInputStream(src)).use { input ->
                if (!ftp.storeFile(targetPath, input)) {
                    throw IllegalStateException("Upload FTP gagal: ${ftp.replyString}")
                }
            }
            onProgress(src.length(), src.length())
        }
    }

    // --- SFTP ---
    private fun <T> withSftp(profile: RemoteProfile, password: String, block: (ChannelSftp) -> T): T {
        val jsch = JSch()
        val session: Session = jsch.getSession(profile.username, profile.host, profile.port)
        session.setPassword(password)
        val config = Properties().apply {
            put("StrictHostKeyChecking", "no")
        }
        session.setConfig(config)
        session.timeout = 15_000
        var channel: ChannelSftp? = null
        try {
            session.connect(15_000)
            channel = session.openChannel("sftp") as ChannelSftp
            channel.connect(15_000)
            return block(channel)
        } finally {
            runCatching { channel?.disconnect() }
            runCatching { session.disconnect() }
        }
    }

    private fun listSftp(profile: RemoteProfile, password: String, path: String): List<ManagedFileEntry> =
        withSftp(profile, password) { sftp ->
            @Suppress("UNCHECKED_CAST")
            val raw = sftp.ls(path) as java.util.Vector<ChannelSftp.LsEntry>
            raw.filter { it.filename != "." && it.filename != ".." }.map { e ->
                val full = joinRemotePath(path, e.filename)
                val isDir = e.attrs.isDir
                ManagedFileEntry(
                    key = "remote:${profile.id}:$full",
                    name = e.filename,
                    absolutePath = full,
                    isDirectory = isDir,
                    sizeBytes = e.attrs.size.coerceAtLeast(0L),
                    lastModifiedMillis = e.attrs.mTime.toLong() * 1000L,
                    kind = FileManagerEngine.classifyKind(e.filename, isDir)
                )
            }
        }

    private fun downloadSftp(profile: RemoteProfile, password: String, remotePath: String, dest: File, onProgress: (Long, Long) -> Unit) {
        withSftp(profile, password) { sftp ->
            val total = runCatching { sftp.lstat(remotePath).size }.getOrDefault(-1L)
            val input = sftp.get(remotePath)
            copyStreamWithProgress(input, dest, total, onProgress)
        }
    }

    private fun uploadSftp(profile: RemoteProfile, password: String, src: File, targetPath: String, onProgress: (Long, Long) -> Unit) {
        withSftp(profile, password) { sftp ->
            BufferedInputStream(FileInputStream(src)).use { input ->
                sftp.put(input, targetPath)
            }
            onProgress(src.length(), src.length())
        }
    }

    // --- SMB2/3 ---
    private fun <T> withSmbShare(profile: RemoteProfile, password: String, block: (DiskShare) -> T): T {
        val shareName = profile.smbShare.trim().trim('/')
        require(shareName.isNotEmpty()) { "Nama share SMB wajib diisi (contoh: Users atau Public)." }
        val client = SMBClient()
        client.use { c ->
            c.connect(profile.host, profile.port).use { conn ->
                val auth = if (profile.username.isBlank()) {
                    AuthenticationContext.guest()
                } else {
                    AuthenticationContext(profile.username, password.toCharArray(), profile.smbDomain.ifBlank { null })
                }
                conn.authenticate(auth).use { session ->
                    val share = session.connectShare(shareName) as DiskShare
                    return share.use { block(it) }
                }
            }
        }
    }

    private fun listSmb(profile: RemoteProfile, password: String, path: String): List<ManagedFileEntry> =
        withSmbShare(profile, password) { share ->
            val sp = toSmbPath(path)
            share.list(sp).filter { it.fileName != "." && it.fileName != ".." }.map { info ->
                val full = joinRemotePath(path, info.fileName)
                val isDir = (info.fileAttributes and 0x10L) != 0L
                val modMillis = runCatching { info.lastWriteTime.toEpochMillis() }.getOrDefault(0L)
                ManagedFileEntry(
                    key = "remote:${profile.id}:$full",
                    name = info.fileName,
                    absolutePath = full,
                    isDirectory = isDir,
                    sizeBytes = info.endOfFile.coerceAtLeast(0L),
                    lastModifiedMillis = modMillis,
                    kind = FileManagerEngine.classifyKind(info.fileName, isDir)
                )
            }
        }

    private fun downloadSmb(profile: RemoteProfile, password: String, remotePath: String, dest: File, onProgress: (Long, Long) -> Unit) {
        withSmbShare(profile, password) { share ->
            share.openFile(
                toSmbPath(remotePath),
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null
            ).use { f ->
                val total = f.fileInformation.standardInformation.endOfFile
                copyStreamWithProgress(f.inputStream, dest, total, onProgress)
            }
        }
    }

    private fun uploadSmb(profile: RemoteProfile, password: String, src: File, targetPath: String, onProgress: (Long, Long) -> Unit) {
        withSmbShare(profile, password) { share ->
            share.openFile(
                toSmbPath(targetPath),
                EnumSet.of(AccessMask.GENERIC_WRITE),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                null
            ).use { f ->
                f.outputStream.use { out ->
                    BufferedInputStream(FileInputStream(src)).use { input ->
                        input.copyTo(out, 64 * 1024)
                    }
                }
            }
            onProgress(src.length(), src.length())
        }
    }

    private fun toSmbPath(path: String): String =
        path.replace('/', '\\').trim('\\')

    // --- WebDAV ---
    private fun buildWebDavUrl(profile: RemoteProfile, remotePath: String): String {
        val scheme = if (profile.useHttps) "https" else "http"
        val clean = normalizeRemotePath(remotePath)
        return "$scheme://${profile.host}:${profile.port}$clean"
    }

    private fun webDavRequest(profile: RemoteProfile, password: String, remotePath: String): Request.Builder {
        val b = Request.Builder().url(buildWebDavUrl(profile, remotePath))
        if (profile.username.isNotBlank()) {
            b.header("Authorization", Credentials.basic(profile.username, password))
        }
        return b
    }

    private fun listWebDav(profile: RemoteProfile, password: String, path: String): List<ManagedFileEntry> {
        val xmlBody = """
            <?xml version="1.0" encoding="utf-8" ?>
            <D:propfind xmlns:D="DAV:">
              <D:prop><D:displayname/><D:getcontentlength/><D:getlastmodified/><D:resourcetype/></D:prop>
            </D:propfind>
        """.trimIndent()
        val req = webDavRequest(profile, password, path)
            .method("PROPFIND", xmlBody.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Depth", "1")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 207) {
                throw IllegalStateException("HTTP ${resp.code}: ${resp.message}")
            }
            val body = resp.body?.string().orEmpty()
            return parsePropFindXml(body, path).map { item ->
                val full = joinRemotePath(path, item.name)
                ManagedFileEntry(
                    key = "remote:${profile.id}:$full",
                    name = item.name,
                    absolutePath = full,
                    isDirectory = item.isDirectory,
                    sizeBytes = item.sizeBytes,
                    lastModifiedMillis = item.lastModifiedMillis,
                    kind = FileManagerEngine.classifyKind(item.name, item.isDirectory)
                )
            }
        }
    }

    private fun downloadWebDav(profile: RemoteProfile, password: String, remotePath: String, dest: File, onProgress: (Long, Long) -> Unit) {
        val req = webDavRequest(profile, password, remotePath).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body ?: throw IllegalStateException("Respons kosong.")
            copyStreamWithProgress(body.byteStream(), dest, body.contentLength(), onProgress)
        }
    }

    private fun uploadWebDav(profile: RemoteProfile, password: String, src: File, targetPath: String) {
        val req = webDavRequest(profile, password, targetPath)
            .put(src.asRequestBody("application/octet-stream".toMediaType()))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 201 && resp.code != 204) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
        }
    }

    /**
     * Pure Kotlin XML PROPFIND parser (no Android XmlPullParser dependency so it runs cleanly in JVM unit tests).
     */
    internal fun parsePropFindXml(xml: String, requestedPath: String): List<WebDavEntry> {
        val normRequested = normalizeRemotePath(requestedPath).trimEnd('/')
        val responseRegex = Regex("(?is)<(?:[a-zA-Z0-9_-]+:)?response\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?response>")
        val hrefRegex = Regex("(?is)<(?:[a-zA-Z0-9_-]+:)?href\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?href>")
        val lenRegex = Regex("(?is)<(?:[a-zA-Z0-9_-]+:)?getcontentlength\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?getcontentlength>")
        val modRegex = Regex("(?is)<(?:[a-zA-Z0-9_-]+:)?getlastmodified\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?getlastmodified>")
        val collectionRegex = Regex("(?is)<(?:[a-zA-Z0-9_-]+:)?collection\\s*/?>")
        val httpDateFmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)

        val items = ArrayList<WebDavEntry>()
        for (match in responseRegex.findAll(xml)) {
            val block = match.groupValues[1]
            val rawHref = hrefRegex.find(block)?.groupValues?.get(1)?.trim() ?: continue
            val decodedHref = runCatching { URLDecoder.decode(rawHref, "UTF-8") }.getOrDefault(rawHref)
            val pathPart = decodedHref.substringAfter("://", decodedHref).let {
                if (decodedHref.contains("://")) "/" + it.substringAfter('/', "") else it
            }.trimEnd('/')

            if (pathPart == normRequested || pathPart.isEmpty()) continue
            val name = pathPart.substringAfterLast('/')
            if (name.isEmpty()) continue

            val isDir = collectionRegex.containsMatchIn(block) || rawHref.endsWith("/")
            val size = lenRegex.find(block)?.groupValues?.get(1)?.trim()?.toLongOrNull() ?: 0L
            val modStr = modRegex.find(block)?.groupValues?.get(1)?.trim()
            val modMillis = if (!modStr.isNullOrEmpty()) {
                runCatching { httpDateFmt.parse(modStr)?.time ?: 0L }.getOrDefault(0L)
            } else 0L

            items.add(WebDavEntry(decodedHref, name, isDir, size, modMillis))
        }
        return items
    }

    private fun copyStreamWithProgress(
        input: java.io.InputStream,
        dest: File,
        totalBytes: Long,
        onProgress: (Long, Long) -> Unit
    ) {
        val buf = ByteArray(64 * 1024)
        var done = 0L
        input.use { src ->
            BufferedOutputStream(FileOutputStream(dest)).use { out ->
                while (true) {
                    val read = src.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    done += read
                    onProgress(done, totalBytes)
                }
            }
        }
    }

    fun normalizeRemotePath(path: String): String {
        val trimmed = path.replace('\\', '/').trim()
        if (trimmed.isEmpty() || trimmed == "/") return "/"
        return "/" + trimmed.trim('/')
    }

    fun joinRemotePath(parent: String, child: String): String {
        val p = normalizeRemotePath(parent).trimEnd('/')
        val c = child.replace('\\', '/').trim('/')
        return if (p.isEmpty()) "/$c" else "$p/$c"
    }

    fun getParentRemotePath(path: String): String? {
        val norm = normalizeRemotePath(path)
        if (norm == "/") return null
        val up = norm.substringBeforeLast('/')
        return up.ifEmpty { "/" }
    }
}
