package com.example.kakaotalkautobot

import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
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
    private const val TAIL_BLOCK = 8192
    private const val NEWLINE = '\n'.code.toByte()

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

    /** ts > sinceTimestamp 인 메시지를 시간순으로. 파일 끝에서부터 읽다가 ts <= since 를 만나면 멈춘다. */
    @Synchronized
    fun readSince(dir: File, room: String, sinceTimestamp: Long): List<LoggedMessage> {
        val out = ArrayList<LoggedMessage>()
        forEachLineFromEnd(roomFile(dir, room)) { line ->
            val m = decode(line) ?: return@forEachLineFromEnd true
            if (m.timestamp <= sinceTimestamp) return@forEachLineFromEnd false
            out.add(m)
            true
        }
        return out.asReversed().toList()
    }

    /** read(...).takeLast(n) 과 같은 결과를 끝에서부터 n 개만 읽어 만든다. */
    @Synchronized
    fun readLast(dir: File, room: String, n: Int): List<LoggedMessage> {
        if (n <= 0) return emptyList()
        val out = ArrayList<LoggedMessage>(n)
        forEachLineFromEnd(roomFile(dir, room)) { line ->
            decode(line)?.let { out.add(it) }
            out.size < n
        }
        return out.asReversed().toList()
    }

    fun countSince(dir: File, room: String, sinceTimestamp: Long): Int =
        readSince(dir, room, sinceTimestamp).size

    /** 줄을 끝에서부터 넘겨준다. 바이트로 줄을 모은 뒤 디코딩하므로 블록 경계에 걸린 글자도 깨지지 않는다. visit 가 false 면 멈춘다. */
    private fun forEachLineFromEnd(file: File, visit: (String) -> Boolean) {
        if (!file.exists()) return
        RandomAccessFile(file, "r").use { raf ->
            var pos = raf.length()
            var carry = ByteArray(0)
            while (pos > 0) {
                val size = minOf(TAIL_BLOCK.toLong(), pos).toInt()
                pos -= size
                val buf = ByteArray(size + carry.size)
                raf.seek(pos)
                raf.readFully(buf, 0, size)
                carry.copyInto(buf, size)
                var end = buf.size
                for (i in buf.indices.reversed()) {
                    if (buf[i] != NEWLINE) continue
                    if (i + 1 < end && !visit(String(buf, i + 1, end - i - 1, Charsets.UTF_8))) return
                    end = i
                }
                carry = buf.copyOfRange(0, end)
            }
            if (carry.isNotEmpty()) visit(String(carry, Charsets.UTF_8))
        }
    }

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
