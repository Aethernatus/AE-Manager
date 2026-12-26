package com.example.core.network

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class FtpServerStatus(
    val running: Boolean,
    val url: String = "",
    val port: Int = 2121,
    val username: String = "ae",
    val password: String = "",
    val rootPath: String = "",
    val lastMessage: String = ""
)

/**
 * Pure Kotlin passive-mode FTP server for LAN transfers (FileZilla / Windows Explorer / Total Commander).
 * Enforces canonical anti-path-traversal on every path command.
 */
class LanFtpServerEngine {

    private var serverSocket: ServerSocket? = null
    private val running = AtomicBoolean(false)
    private var pool = Executors.newCachedThreadPool()
    private var rootCanonical: File? = null
    private var allowedUser: String = "ae"
    private var allowedPass: String = ""

    fun isRunning(): Boolean = running.get()

    fun start(
        directory: File,
        preferredPort: Int = 2121,
        username: String = "ae",
        password: String = "",
        onLog: (String) -> Unit = {}
    ): FtpServerStatus {
        stop()
        if (!directory.exists() || !directory.isDirectory) {
            return FtpServerStatus(running = false, lastMessage = "Folder FTP tidak valid.")
        }
        return try {
            val socket = try { ServerSocket(preferredPort) } catch (_: Exception) { ServerSocket(0) }
            serverSocket = socket
            rootCanonical = directory.canonicalFile
            allowedUser = username.ifBlank { "ae" }
            allowedPass = password
            running.set(true)
            pool = Executors.newCachedThreadPool()

            val ip = LanScannerEngine.getLocalIpv4Address() ?: "127.0.0.1"
            val url = "ftp://$ip:${socket.localPort}/"
            onLog("FTP Server aktif di $url")

            pool.execute {
                while (running.get()) {
                    try {
                        val client = socket.accept()
                        pool.execute { handleSession(client, onLog) }
                    } catch (_: Exception) {
                        if (!running.get()) break
                    }
                }
            }
            FtpServerStatus(
                running = true,
                url = url,
                port = socket.localPort,
                username = allowedUser,
                password = allowedPass,
                rootPath = directory.absolutePath,
                lastMessage = "Aktif di $url"
            )
        } catch (e: Exception) {
            stop()
            FtpServerStatus(running = false, lastMessage = "Gagal mulai FTP Server: ${e.message}")
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { pool.shutdownNow() }
    }

    private fun handleSession(socket: Socket, onLog: (String) -> Unit) {
        val base = rootCanonical ?: return
        var cwd = "/"
        var userOk = false
        var authed = allowedPass.isEmpty()
        var passiveSocket: ServerSocket? = null
        var renameFrom: File? = null

        socket.use { sock ->
            sock.soTimeout = 120_000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))

            fun reply(code: Int, msg: String) {
                writer.write("$code $msg\r\n")
                writer.flush()
            }

            fun resolve(arg: String): File? {
                val combined = if (arg.startsWith("/")) arg else {
                    if (cwd == "/") "/$arg" else "$cwd/$arg"
                }
                return LanHttpServerEngine.resolveSafePath(base, combined)
            }

            reply(220, "AE Manager FTP Server ready")
            while (running.get()) {
                val line = reader.readLine() ?: break
                val cmd = line.substringBefore(' ').uppercase(Locale.ROOT)
                val arg = if (line.contains(' ')) line.substringAfter(' ') else ""

                when (cmd) {
                    "USER" -> {
                        userOk = allowedPass.isEmpty() || arg == allowedUser
                        reply(331, "Password required")
                    }
                    "PASS" -> {
                        if (allowedPass.isEmpty() || (userOk && arg == allowedPass)) {
                            authed = true
                            onLog("Client login")
                            reply(230, "Logged in")
                        } else {
                            reply(530, "Login incorrect")
                        }
                    }
                    "SYST" -> reply(215, "UNIX Type: L8")
                    "FEAT" -> {
                        writer.write("211-Features:\r\n UTF8\r\n PASV\r\n SIZE\r\n211 End\r\n")
                        writer.flush()
                    }
                    "OPTS" -> reply(200, "OK")
                    "TYPE" -> reply(200, "Type set to $arg")
                    "NOOP" -> reply(200, "OK")
                    "QUIT" -> {
                        reply(221, "Bye")
                        break
                    }
                    else -> {
                        if (!authed) {
                            reply(530, "Please login")
                            continue
                        }
                        when (cmd) {
                            "PWD", "XPWD" -> reply(257, "\"$cwd\" is current directory")
                            "CWD" -> {
                                val target = resolve(arg.ifBlank { "/" })
                                if (target != null && target.isDirectory) {
                                    cwd = toVirtualPath(base, target)
                                    reply(250, "Directory changed to $cwd")
                                } else {
                                    reply(550, "Directory not found")
                                }
                            }
                            "CDUP" -> {
                                val parent = if (cwd == "/") "/" else cwd.substringBeforeLast('/').ifEmpty { "/" }
                                cwd = parent
                                reply(250, "OK")
                            }
                            "PASV" -> {
                                runCatching { passiveSocket?.close() }
                                val ps = ServerSocket(0)
                                passiveSocket = ps
                                val ip = (LanScannerEngine.getLocalIpv4Address() ?: "127.0.0.1").replace('.', ',')
                                val p1 = ps.localPort / 256
                                val p2 = ps.localPort % 256
                                reply(227, "Entering Passive Mode ($ip,$p1,$p2)")
                            }
                            "LIST", "NLST" -> {
                                val target = resolve(arg.ifBlank { cwd })
                                val ps = passiveSocket
                                if (target == null || !target.exists() || ps == null) {
                                    reply(425, "Use PASV first")
                                } else {
                                    reply(150, "Opening data connection")
                                    ps.accept().use { dataSock ->
                                        val out = BufferedWriter(OutputStreamWriter(dataSock.getOutputStream(), Charsets.UTF_8))
                                        val df = SimpleDateFormat("MMM dd HH:mm", Locale.US)
                                        val files = if (target.isDirectory) target.listFiles().orEmpty() else arrayOf(target)
                                        for (f in files) {
                                            if (cmd == "NLST") {
                                                out.write("${f.name}\r\n")
                                            } else {
                                                val perm = if (f.isDirectory) "drwxr-xr-x" else "-rw-r--r--"
                                                val date = df.format(Date(f.lastModified()))
                                                out.write("$perm 1 owner group ${f.length()} $date ${f.name}\r\n")
                                            }
                                        }
                                        out.flush()
                                    }
                                    runCatching { ps.close() }
                                    passiveSocket = null
                                    reply(226, "Transfer complete")
                                }
                            }
                            "SIZE" -> {
                                val f = resolve(arg)
                                if (f != null && f.isFile) reply(213, f.length().toString())
                                else reply(550, "File not found")
                            }
                            "RETR" -> {
                                val f = resolve(arg)
                                val ps = passiveSocket
                                if (f == null || !f.isFile || ps == null) {
                                    reply(550, "Cannot retrieve")
                                } else {
                                    reply(150, "Opening binary data connection")
                                    onLog("Unduh: ${f.name}")
                                    ps.accept().use { dataSock ->
                                        BufferedInputStream(FileInputStream(f)).use { input ->
                                            BufferedOutputStream(dataSock.getOutputStream()).use { out ->
                                                input.copyTo(out, 64 * 1024)
                                            }
                                        }
                                    }
                                    runCatching { ps.close() }
                                    passiveSocket = null
                                    reply(226, "Transfer complete")
                                }
                            }
                            "STOR" -> {
                                val f = resolve(arg)
                                val ps = passiveSocket
                                if (f == null || ps == null) {
                                    reply(550, "Cannot store")
                                } else {
                                    reply(150, "Ready to receive")
                                    onLog("Unggah: ${f.name}")
                                    f.parentFile?.mkdirs()
                                    ps.accept().use { dataSock ->
                                        BufferedInputStream(dataSock.getInputStream()).use { input ->
                                            BufferedOutputStream(FileOutputStream(f)).use { out ->
                                                input.copyTo(out, 64 * 1024)
                                            }
                                        }
                                    }
                                    runCatching { ps.close() }
                                    passiveSocket = null
                                    reply(226, "Transfer complete")
                                }
                            }
                            "MKD" -> {
                                val f = resolve(arg)
                                if (f != null && f.mkdirs()) reply(257, "\"${toVirtualPath(base, f)}\" created")
                                else reply(550, "Failed to create directory")
                            }
                            "RMD" -> {
                                val f = resolve(arg)
                                if (f != null && f.isDirectory && f.delete()) reply(250, "Removed")
                                else reply(550, "Failed to remove directory")
                            }
                            "DELE" -> {
                                val f = resolve(arg)
                                if (f != null && f.isFile && f.delete()) reply(250, "Deleted")
                                else reply(550, "Failed to delete file")
                            }
                            "RNFR" -> {
                                val f = resolve(arg)
                                if (f != null && f.exists()) {
                                    renameFrom = f
                                    reply(350, "Ready for RNTO")
                                } else reply(550, "File not found")
                            }
                            "RNTO" -> {
                                val src = renameFrom
                                val dst = resolve(arg)
                                renameFrom = null
                                if (src != null && dst != null && src.renameTo(dst)) reply(250, "Renamed")
                                else reply(550, "Rename failed")
                            }
                            else -> reply(502, "Command not implemented")
                        }
                    }
                }
            }
        }
        runCatching { passiveSocket?.close() }
    }

    private fun toVirtualPath(base: File, target: File): String {
        val b = base.canonicalPath
        val t = target.canonicalPath
        if (t == b) return "/"
        return "/" + t.removePrefix(b).trimStart(File.separatorChar).replace(File.separatorChar, '/')
    }
}
