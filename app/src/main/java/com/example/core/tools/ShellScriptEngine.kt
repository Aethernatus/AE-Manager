package com.example.core.tools

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

enum class ScriptExecMode(val label: String) {
    STANDARD("sh (Standar)"),
    ROOT("su (Root)")
}

data class ScriptResult(
    val exitCode: Int,
    val outputLines: List<String>,
    val durationMs: Long,
    val cancelled: Boolean = false
)

object ShellScriptEngine {

    fun runScript(
        scriptText: String,
        workingDir: File? = null,
        mode: ScriptExecMode = ScriptExecMode.STANDARD,
        isCancelled: () -> Boolean = { false },
        onLine: (String) -> Unit = {}
    ): ScriptResult {
        val started = System.currentTimeMillis()
        val lines = ArrayList<String>()

        val command = when (mode) {
            ScriptExecMode.STANDARD -> listOf("sh", "-c", scriptText)
            ScriptExecMode.ROOT -> listOf("su", "-c", scriptText)
        }

        var process: Process? = null
        return try {
            val pb = ProcessBuilder(command).redirectErrorStream(true)
            if (workingDir != null && workingDir.exists() && workingDir.isDirectory) {
                pb.directory(workingDir)
            }
            process = pb.start()

            val reader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8))
            var cancelled = false

            while (true) {
                if (isCancelled()) {
                    cancelled = true
                    process.destroy()
                    break
                }
                if (reader.ready()) {
                    val line = reader.readLine() ?: break
                    lines.add(line)
                    onLine(line)
                } else {
                    val finished = runCatching {
                        process.exitValue()
                        true
                    }.getOrDefault(false)
                    if (finished) {
                        while (true) {
                            val tail = reader.readLine() ?: break
                            lines.add(tail)
                            onLine(tail)
                        }
                        break
                    }
                    Thread.sleep(30L)
                }
            }

            val exit = if (cancelled) -1 else process.waitFor()
            ScriptResult(
                exitCode = exit,
                outputLines = lines,
                durationMs = (System.currentTimeMillis() - started).coerceAtLeast(0L),
                cancelled = cancelled
            )
        } catch (e: Exception) {
            val msg = "ERROR: ${e.message ?: e::class.java.simpleName}"
            lines.add(msg)
            onLine(msg)
            ScriptResult(
                exitCode = -1,
                outputLines = lines,
                durationMs = (System.currentTimeMillis() - started).coerceAtLeast(0L),
                cancelled = false
            )
        } finally {
            runCatching { process?.destroy() }
        }
    }

    fun runScriptFile(
        file: File,
        mode: ScriptExecMode = ScriptExecMode.STANDARD,
        isCancelled: () -> Boolean = { false },
        onLine: (String) -> Unit = {}
    ): ScriptResult {
        if (!file.exists() || !file.canRead()) {
            val msg = "ERROR: Berkas skrip tidak dapat dibaca: ${file.absolutePath}"
            onLine(msg)
            return ScriptResult(exitCode = -1, outputLines = listOf(msg), durationMs = 0L)
        }
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrElse {
            val msg = "ERROR: Gagal membaca skrip: ${it.message}"
            onLine(msg)
            return ScriptResult(exitCode = -1, outputLines = listOf(msg), durationMs = 0L)
        }
        return runScript(
            scriptText = text,
            workingDir = file.parentFile,
            mode = mode,
            isCancelled = isCancelled,
            onLine = onLine
        )
    }
}
