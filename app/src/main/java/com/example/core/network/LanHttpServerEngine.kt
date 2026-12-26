package com.example.core.network

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class LanServerStatus(
    val running: Boolean,
    val url: String = "",
    val port: Int = 8080,
    val rootPath: String = "",
    val pin: String = "",
    val lastMessage: String = ""
)

/**
 * Pure Kotlin lightweight Wi-Fi HTTP file server:
 * - Optional PIN authentication (via query/cookie `?pin=XXXX` or login page)
 * - Browse directories, download files, and upload files via browser
 * - Strict canonical anti-path-traversal enforcement (`resolveSafePath`)
 */
class LanHttpServerEngine {

    private var serverSocket: ServerSocket? = null
    private val running = AtomicBoolean(false)
    private var pool = Executors.newCachedThreadPool()
    private var rootDir: File? = null
    private var activePin: String = ""
    private var activePort: Int = 8080

    fun isRunning(): Boolean = running.get()

    fun start(
        directory: File,
        preferredPort: Int = 8080,
        pin: String = "",
        onLog: (String) -> Unit = {}
    ): LanServerStatus {
        stop()
        if (!directory.exists() || !directory.isDirectory) {
            return LanServerStatus(running = false, lastMessage = "Folder server tidak valid.")
        }
        return try {
            val socket = bindPort(preferredPort)
            serverSocket = socket
            rootDir = directory.canonicalFile
            activePin = pin.trim()
            activePort = socket.localPort
            running.set(true)
            pool = Executors.newCachedThreadPool()

            val ip = LanScannerEngine.getLocalIpv4Address() ?: "127.0.0.1"
            val url = "http://$ip:$activePort/"
            onLog("HTTP Server aktif di $url")

            pool.execute {
                while (running.get()) {
                    try {
                        val client = socket.accept()
                        pool.execute { handleClient(client, onLog) }
                    } catch (_: Exception) {
                        if (!running.get()) break
                    }
                }
            }
            LanServerStatus(
                running = true,
                url = url,
                port = activePort,
                rootPath = directory.absolutePath,
                pin = activePin,
                lastMessage = "Aktif di $url"
            )
        } catch (e: Exception) {
            stop()
            LanServerStatus(running = false, lastMessage = "Gagal memulai HTTP Server: ${e.message}")
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { pool.shutdownNow() }
    }

    private fun bindPort(preferred: Int): ServerSocket {
        return try {
            ServerSocket(preferred)
        } catch (_: Exception) {
            ServerSocket(0)
        }
    }

    private fun handleClient(socket: Socket, onLog: (String) -> Unit) {
        socket.use { sock ->
            sock.soTimeout = 30_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = BufferedOutputStream(sock.getOutputStream())

            val requestLine = readLineAscii(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullTarget = parts[1]

            val headers = HashMap<String, String>()
            while (true) {
                val line = readLineAscii(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            val rawPath = fullTarget.substringBefore('?')
            val query = fullTarget.substringAfter('?', "")
            val queryParams = parseQuery(query)
            val cookieHeader = headers["cookie"].orEmpty()
            val cookiePin = cookieHeader.split(';')
                .map { it.trim() }
                .firstOrNull { it.startsWith("aepin=") }
                ?.substringAfter("aepin=")
                .orEmpty()

            val providedPin = queryParams["pin"] ?: cookiePin
            var setPinCookie: String? = null
            if (activePin.isNotEmpty()) {
                if (providedPin != activePin) {
                    sendHtml(output, 401, loginHtml(rawPath), null)
                    return
                }
                if (queryParams["pin"] == activePin) {
                    setPinCookie = activePin
                }
            }

            val decodedPath = runCatching { URLDecoder.decode(rawPath, "UTF-8") }.getOrDefault("/")
            val base = rootDir ?: return
            val target = resolveSafePath(base, decodedPath)
            if (target == null) {
                sendText(output, 403, "Akses ditolak (path tidak valid).")
                return
            }

            if (method == "POST" && decodedPath.startsWith("/")) {
                handleUpload(input, output, headers, target, decodedPath, onLog, setPinCookie)
                return
            }

            if (!target.exists()) {
                sendText(output, 404, "Berkas tidak ditemukan.")
                return
            }

            if (target.isDirectory) {
                onLog("GET $decodedPath")
                sendHtml(output, 200, directoryHtml(decodedPath, target), setPinCookie)
            } else {
                onLog("Unduh: ${target.name}")
                sendFile(output, target, setPinCookie)
            }
        }
    }

    private fun handleUpload(
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>,
        targetDir: File,
        decodedPath: String,
        onLog: (String) -> Unit,
        setCookie: String?
    ) {
        val dir = if (targetDir.isDirectory) targetDir else targetDir.parentFile ?: return
        val contentType = headers["content-type"].orEmpty()
        val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
        val boundaryMatch = Regex("boundary=([^;\\s]+)").find(contentType)
        if (boundaryMatch == null || contentLength <= 0L) {
            sendText(output, 400, "Format unggah tidak didukung.")
            return
        }
        val boundary = boundaryMatch.groupValues[1].trim('"')
        val maxUpload = 200L * 1024L * 1024L
        if (contentLength > maxUpload) {
            sendText(output, 413, "Ukuran unggahan melebihi batas 200 MB.")
            return
        }

        val payload = readExactBytes(input, contentLength.toInt())
        val savedName = extractMultipartFile(payload, boundary, dir)
        if (savedName != null) {
            onLog("Unggah: $savedName")
            val redirect = "<html><head><meta http-equiv='refresh' content='0;url=${escapeHtml(decodedPath)}'></head><body>Uploaded: ${escapeHtml(savedName)}</body></html>"
            sendHtml(output, 200, redirect, setCookie)
        } else {
            sendText(output, 400, "Tidak ada file ditemukan pada unggahan.")
        }
    }

    private fun extractMultipartFile(data: ByteArray, boundary: String, destDir: File): String? {
        val delim = "--$boundary".toByteArray(Charsets.ISO_8859_1)
        val startIdx = indexOfBytes(data, delim, 0)
        if (startIdx < 0) return null
        val partStart = startIdx + delim.size + 2 // skip CRLF
        val headerEnd = indexOfBytes(data, "\r\n\r\n".toByteArray(Charsets.ISO_8859_1), partStart)
        if (headerEnd < 0) return null
        val headerText = String(data, partStart, headerEnd - partStart, Charsets.UTF_8)
        val fileName = Regex("filename=\"([^\"]+)\"").find(headerText)?.groupValues?.get(1)
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.replace(Regex("[^a-zA-Z0-9._ -]"), "_")
            ?.ifBlank { null } ?: return null

        val bodyStart = headerEnd + 4
        val nextBoundary = indexOfBytes(data, "\r\n--$boundary".toByteArray(Charsets.ISO_8859_1), bodyStart)
        if (nextBoundary < 0 || nextBoundary < bodyStart) return null

        val outFile = resolveSafePath(destDir.canonicalFile, "/$fileName") ?: return null
        FileOutputStream(outFile).use { fos ->
            fos.write(data, bodyStart, nextBoundary - bodyStart)
        }
        return outFile.name
    }

    private fun sendFile(output: OutputStream, file: File, setCookie: String?) {
        val safeName = file.name.replace("\"", "_")
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/octet-stream\r\n")
            append("Content-Disposition: attachment; filename=\"$safeName\"\r\n")
            append("Content-Length: ${file.length()}\r\n")
            if (!setCookie.isNullOrEmpty()) append("Set-Cookie: aepin=$setCookie; Path=/; HttpOnly\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.ISO_8859_1))
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                output.write(buf, 0, read)
            }
        }
        output.flush()
    }

    private fun sendHtml(output: OutputStream, code: Int, html: String, setCookie: String?) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val statusText = if (code == 200) "OK" else if (code == 401) "Unauthorized" else "Error"
        val headers = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            if (!setCookie.isNullOrEmpty()) append("Set-Cookie: aepin=$setCookie; Path=/; HttpOnly\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun sendText(output: OutputStream, code: Int, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $code Error\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        output.write(headers.toByteArray(Charsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun loginHtml(path: String): String = """
        <!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>
        <title>AE Manager Wi-Fi</title>
        <style>body{font-family:sans-serif;background:#1e1e1e;color:#eee;padding:24px}form{max-width:340px;margin:40px auto;background:#2a2a2a;padding:20px;border-radius:8px}input,button{width:100%;padding:10px;margin-top:10px;box-sizing:border-box}</style>
        </head><body><form method='get' action='${escapeHtml(path)}'><h3>AE Manager — Masukkan PIN</h3>
        <input type='password' name='pin' placeholder='PIN akses' autofocus required/>
        <button type='submit'>Masuk</button></form></body></html>
    """.trimIndent()

    private fun directoryHtml(currentPath: String, dir: File): String {
        val normPath = if (currentPath.endsWith('/')) currentPath else "$currentPath/"
        val entries = dir.listFiles().orEmpty()
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
        val rows = buildString {
            if (normPath != "/") {
                val parent = normPath.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }
                append("<tr><td><a href='${escapeHtml(parent)}'>.. (Induk)</a></td><td>-</td></tr>")
            }
            for (f in entries) {
                val encoded = URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")
                val link = normPath + encoded + if (f.isDirectory) "/" else ""
                val icon = if (f.isDirectory) "📁 " else "📄 "
                val sz = if (f.isDirectory) "Folder" else "${f.length()} B"
                append("<tr><td><a href='$link'>$icon${escapeHtml(f.name)}</a></td><td>$sz</td></tr>")
            }
        }
        return """
            <!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>
            <title>AE Manager — ${escapeHtml(normPath)}</title>
            <style>body{font-family:sans-serif;background:#1b1b1b;color:#eee;margin:0;padding:16px}
            a{color:#7cb7ff;text-decoration:none}table{width:100%;border-collapse:collapse;margin-top:12px}
            td{padding:10px;border-bottom:1px solid #333}form{background:#262626;padding:12px;border-radius:6px;margin-top:12px}
            button{padding:8px 14px;background:#4b7bb5;color:#fff;border:none;border-radius:4px}</style>
            </head><body>
            <h3>AE Manager Wi-Fi Transfer</h3>
            <div>Jalur: <code>${escapeHtml(normPath)}</code></div>
            <form method='post' action='${escapeHtml(normPath)}' enctype='multipart/form-data'>
              <input type='file' name='file' required/> <button type='submit'>Unggah</button>
            </form>
            <table>$rows</table>
            </body></html>
        """.trimIndent()
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else pair.substring(0, idx) to runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault("")
        }.toMap()
    }

    private fun readLineAscii(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (buf.size() == 0) null else buf.toString("ISO-8859-1")
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
        }
        return buf.toString("ISO-8859-1")
    }

    private fun readExactBytes(input: InputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var readTotal = 0
        while (readTotal < count) {
            val r = input.read(out, readTotal, count - readTotal)
            if (r <= 0) break
            readTotal += r
        }
        return if (readTotal == count) out else out.copyOf(readTotal)
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty() || from < 0) return -1
        outer@ for (i in from..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun escapeHtml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    companion object {
        fun generatePin(): String {
            val rng = SecureRandom()
            return (1000 + rng.nextInt(9000)).toString()
        }

        fun resolveSafePath(rootCanonical: File, rawPath: String): File? {
            return runCatching {
                val clean = rawPath.replace('\\', '/').trimStart('/')
                val candidate = File(rootCanonical, clean).canonicalFile
                val base = rootCanonical.canonicalPath
                if (candidate.canonicalPath == base || candidate.canonicalPath.startsWith(base + File.separator)) {
                    candidate
                } else {
                    null
                }
            }.getOrNull()
        }
    }
}
