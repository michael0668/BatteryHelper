package com.michael.chargecurve.battery

import java.io.BufferedReader
import java.io.BufferedWriter

/**
 * 常驻 root shell：一次 su 启动后复用，避免每次采样都 fork su 进程（省电）。
 */
object RootShell {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private val lock = Any()

    fun exec(cmd: String, timeoutMs: Long = 3000): String? = synchronized(lock) {
        try {
            if (process == null || !process!!.isAlive) {
                process = ProcessBuilder("su").start()
                writer = process!!.outputStream.bufferedWriter()
                reader = process!!.inputStream.bufferedReader()
                // 等待 shell 就绪并清理启动时的提示输出
                Thread.sleep(100)
                while (reader?.ready() == true) reader?.readLine()
            }
            val marker = "__DONE_${System.nanoTime()}__"
            writer?.write("$cmd; echo $marker\n")
            writer?.flush()
            val sb = StringBuilder()
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                if (reader?.ready() == true) {
                    val line = reader?.readLine() ?: run { close(); return null }
                    if (line.trim() == marker) break
                    sb.append(line).append('\n')
                } else if (System.currentTimeMillis() > deadline) {
                    close()
                    return null
                } else {
                    Thread.sleep(2)
                }
            }
            sb.toString()
        } catch (e: Exception) {
            close()
            null
        }
    }

    private fun close() {
        try { process?.destroy() } catch (_: Exception) {}
        process = null
        writer = null
        reader = null
    }
}
