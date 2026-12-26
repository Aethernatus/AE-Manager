package com.example.core.network

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Properties

data class SshExecResult(
    val exitCode: Int,
    val lines: List<String>,
    val durationMs: Long,
    val cancelled: Boolean = false
)

/**
 * Lightweight SSH command console reusing `mwiede/jsch` from SFTP profiles.
 */
object SshTerminalEngine {

    fun executeCommand(
        profile: RemoteProfile,
        password: String,
        command: String,
        isCancelled: () -> Boolean = { false },
        onLine: (String) -> Unit = {}
    ): SshExecResult {
        val started = System.currentTimeMillis()
        val lines = ArrayList<String>()
        var session: Session? = null
        var channel: ChannelExec? = null
        return try {
            val jsch = JSch()
            session = jsch.getSession(profile.username, profile.host, profile.port)
            session.setPassword(password)
            session.setConfig(Properties().apply { put("StrictHostKeyChecking", "no") })
            session.timeout = 15_000
            session.connect(15_000)

            channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(command)
            channel.setErrStream(channel.outputStream)
            val input = channel.inputStream
            channel.connect(15_000)

            val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
            var cancelled = false
            while (true) {
                if (isCancelled()) {
                    cancelled = true
                    break
                }
                while (reader.ready()) {
                    val line = reader.readLine() ?: break
                    lines.add(line)
                    onLine(line)
                }
                if (channel.isClosed) {
                    while (true) {
                        val tail = reader.readLine() ?: break
                        lines.add(tail)
                        onLine(tail)
                    }
                    break
                }
                Thread.sleep(40L)
            }
            val exit = if (cancelled) -1 else channel.exitStatus
            SshExecResult(
                exitCode = exit,
                lines = lines,
                durationMs = (System.currentTimeMillis() - started).coerceAtLeast(0L),
                cancelled = cancelled
            )
        } catch (e: Exception) {
            val msg = "SSH ERROR: ${e.message ?: e::class.java.simpleName}"
            lines.add(msg)
            onLine(msg)
            SshExecResult(
                exitCode = -1,
                lines = lines,
                durationMs = (System.currentTimeMillis() - started).coerceAtLeast(0L)
            )
        } finally {
            runCatching { channel?.disconnect() }
            runCatching { session?.disconnect() }
        }
    }
}
