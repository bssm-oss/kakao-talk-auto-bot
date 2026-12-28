package com.example.kakaotalkautobot

import android.content.Context
import java.io.File

object LogStore {
    private const val LOG_DIR = "logs"
    private const val LOG_FILE = "app.log"
    private const val MAX_LINES = 100
    internal const val TRIM_BYTES = 64 * 1024
    const val DEFAULT_RETENTION_DAYS = 7
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    @Synchronized
    fun append(context: Context, line: String) {
        val file = logFile(context)
        pruneIfExpired(file)
        appendTo(file, line)
    }

    fun appendWithTimestamp(context: Context, message: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
            .format(java.util.Date())
        append(context, "[$time] $message")
    }

    fun getAll(context: Context): String {
        val file = logFile(context)
        pruneIfExpired(file)
        return readLast(file)
    }

    /** 줄을 덧붙이기만 하고, 파일이 TRIM_BYTES 를 넘을 때만 마지막 MAX_LINES 줄로 줄인다. */
    internal fun appendTo(file: File, line: String) {
        file.appendText(line + "\n")
        if (file.length() > TRIM_BYTES) {
            file.writeText(file.readLines().takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
        }
    }

    internal fun readLast(file: File): String {
        if (!file.exists()) return ""
        val lines = file.readLines().takeLast(MAX_LINES)
        return if (lines.isEmpty()) "" else lines.joinToString("\n", postfix = "\n")
    }

    fun clear(context: Context) {
        val file = logFile(context)
        if (file.exists()) file.delete()
    }

    private fun logFile(context: Context): File {
        val dir = File(context.filesDir, LOG_DIR)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, LOG_FILE)
    }

    internal fun pruneIfExpired(
        file: File,
        nowMs: Long = System.currentTimeMillis(),
        retentionDays: Int = DEFAULT_RETENTION_DAYS
    ): Boolean {
        if (!file.exists()) return false
        val retentionMs = retentionDays.coerceAtLeast(1) * DAY_MS
        val ageMs = nowMs - file.lastModified()
        return if (ageMs > retentionMs) {
            file.delete()
        } else {
            false
        }
    }
}
