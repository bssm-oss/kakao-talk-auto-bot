package com.example.kakaotalkautobot

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class LoggedMessage(
    val room: String,
    val sender: String,
    val text: String,
    val incoming: Boolean,
    val timestamp: Long
)

/** 방별 메시지 JSONL 기록. 기기 안에만 저장한다. */
object MessageLog {
    const val DIR_NAME = "room_log"
    const val MAX_BYTES = 2_000_000L
    const val KEEP_LINES = 5_000

    fun encode(m: LoggedMessage): String =
        JSONObject()
            .put("room", m.room)
            .put("sender", m.sender)
            .put("text", m.text)
            .put("incoming", m.incoming)
            .put("ts", m.timestamp)
            .toString()

    fun decode(line: String): LoggedMessage? {
        if (line.isBlank()) return null
        return try {
            val json = JSONObject(line)
            if (!json.has("room") || !json.has("sender") || !json.has("text") ||
                !json.has("incoming") || !json.has("ts")
            ) return null
            LoggedMessage(
                room = json.getString("room"),
                sender = json.getString("sender"),
                text = json.getString("text"),
                incoming = json.getBoolean("incoming"),
                timestamp = json.getLong("ts")
            )
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun append(
        dir: File,
        m: LoggedMessage,
        maxBytes: Long = MAX_BYTES,
        keepLines: Int = KEEP_LINES
    ) {
        dir.mkdirs()
        val file = roomFile(dir, m.room)
        file.appendText(encode(m) + "\n")
        if (file.length() <= maxBytes) return
        val kept = file.readLines().filter { it.isNotBlank() }.takeLast(keepLines).toMutableList()
        var size = kept.sumOf { it.toByteArray().size + 1L }
        while (kept.isNotEmpty() && size > maxBytes) {
            size -= kept.removeAt(0).toByteArray().size + 1L
        }
        file.writeText(kept.joinToString("") { it + "\n" })
    }

    fun read(dir: File, room: String, limit: Int = Int.MAX_VALUE): List<LoggedMessage> {
        val file = roomFile(dir, room)
        if (!file.exists()) return emptyList()
        return file.readLines().mapNotNull { decode(it) }.takeLast(limit.coerceAtLeast(0))
    }

    fun countSince(dir: File, room: String, sinceTimestamp: Long): Int =
        read(dir, room).count { it.timestamp > sinceTimestamp }

    fun rooms(dir: File): List<String> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".jsonl") }.orEmpty().sortedBy { it.name }
            .mapNotNull { file -> file.readLines().firstNotNullOfOrNull { decode(it) }?.room }

    @Synchronized
    fun clear(dir: File, room: String) {
        roomFile(dir, room).delete()
    }

    private fun roomFile(dir: File, room: String): File {
        val safe = room.replace(Regex("[^가-힣a-zA-Z0-9]"), "_").take(40)
        val hash = MessageDigest.getInstance("SHA-256").digest(room.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(12)
        return File(dir, "${safe}_$hash.jsonl")
    }
}
