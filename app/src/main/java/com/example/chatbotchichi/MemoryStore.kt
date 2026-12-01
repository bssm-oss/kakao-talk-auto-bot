package com.example.kakaotalkautobot

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

enum class MemoryScope { GLOBAL, ROOM, PERSON }

data class MemoryNote(
    val id: String,
    val scope: MemoryScope,
    val room: String = "",
    val person: String = "",
    val text: String,
    val source: String,
    val pinned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

object MemoryStore {
    const val DIR_NAME = "memory"
    const val MAX_NOTE_CHARS = 200
    const val MAX_NOTES_PER_BUCKET = 30

    private val linkRegex = Regex("https?://\\S+")
    private val emailRegex = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val phoneRegex = Regex("01[016789][- ]?\\d{3,4}[- ]?\\d{4}")
    private val numberRunRegex = Regex("\\d[\\d\\- ]*\\d")

    fun redact(text: String): String {
        var out = linkRegex.replace(text, "<링크>")
        out = emailRegex.replace(out, "<이메일>")
        out = phoneRegex.replace(out, "<전화번호>")
        out = numberRunRegex.replace(out) { m ->
            if (m.value.count { it.isDigit() } >= 10) "<번호>" else m.value
        }
        return out
    }

    @Synchronized
    fun add(
        dir: File,
        scope: MemoryScope,
        room: String = "",
        person: String = "",
        text: String,
        source: String,
        pinned: Boolean = false,
        now: Long = System.currentTimeMillis(),
    ): MemoryNote {
        val clean = redact(text.trim()).take(MAX_NOTE_CHARS)
        require(clean.isNotBlank()) { "memory note text is blank" }
        val file = fileFor(dir, scope, room)
        val all = read(file).toMutableList()
        val existing = all.indexOfFirst { sameBucket(it, scope, room, person) && it.text == clean }
        val result: MemoryNote
        if (existing >= 0) {
            val old = all[existing]
            result = old.copy(updatedAt = now, pinned = old.pinned || pinned)
            all[existing] = result
        } else {
            result = MemoryNote(UUID.randomUUID().toString(), scope, room, person, clean, source, pinned, now, now)
            all.add(result)
        }
        var bucket = all.filter { sameBucket(it, scope, room, person) }
        while (bucket.size > MAX_NOTES_PER_BUCKET) {
            val victim = bucket.filter { !it.pinned }.minByOrNull { it.updatedAt } ?: break
            all.removeAll { it.id == victim.id }
            bucket = bucket.filter { it.id != victim.id }
        }
        write(file, all)
        return all.firstOrNull { it.id == result.id } ?: result
    }

    @Synchronized
    fun list(dir: File, scope: MemoryScope, room: String = "", person: String = ""): List<MemoryNote> =
        read(fileFor(dir, scope, room))
            .filter { sameBucket(it, scope, room, person) }
            .sortedWith(compareByDescending<MemoryNote> { it.pinned }.thenByDescending { it.updatedAt })

    @Synchronized
    internal fun listPeople(dir: File, room: String): List<String> =
        read(fileFor(dir, MemoryScope.ROOM, room))
            .filter { it.scope == MemoryScope.PERSON && it.room == room && it.person.isNotBlank() }
            .map { it.person }.distinct().sorted()

    @Synchronized
    fun countRoom(dir: File, room: String): Int =
        read(fileFor(dir, MemoryScope.ROOM, room)).count { it.room == room && it.scope != MemoryScope.GLOBAL }

    @Synchronized
    fun remove(dir: File, id: String): Boolean {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return false
        for (file in files) {
            val all = read(file)
            if (all.any { it.id == id }) {
                write(file, all.filter { it.id != id })
                return true
            }
        }
        return false
    }

    @Synchronized
    fun clearRoom(dir: File, room: String) {
        val file = fileFor(dir, MemoryScope.ROOM, room)
        if (file.exists()) write(file, emptyList())
    }

    fun forPrompt(dir: File, room: String, person: String, budgetChars: Int): String {
        val lines = mutableListOf<String>()
        list(dir, MemoryScope.GLOBAL).forEach { lines += "- ${it.text}" }
        list(dir, MemoryScope.ROOM, room = room).forEach { lines += "- ${it.text}" }
        list(dir, MemoryScope.PERSON, room = room, person = person).forEach { lines += "- ${it.person}: ${it.text}" }
        if (lines.isEmpty()) return ""
        val header = "기억:"
        val sb = StringBuilder(header)
        for (line in lines) {
            if (sb.length + 1 + line.length > budgetChars) break
            sb.append('\n').append(line)
        }
        return if (sb.length == header.length) "" else sb.toString()
    }

    private fun sameBucket(n: MemoryNote, scope: MemoryScope, room: String, person: String) =
        n.scope == scope && (scope == MemoryScope.GLOBAL || n.room == room) &&
            (scope != MemoryScope.PERSON || n.person == person)

    private fun fileFor(dir: File, scope: MemoryScope, room: String): File =
        if (scope == MemoryScope.GLOBAL) File(dir, "global.json")
        else File(dir, "room_${sha16(room)}.json")

    private fun sha16(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(16)

    private fun read(file: File): List<MemoryNote> = try {
        if (!file.exists()) emptyList() else {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                MemoryNote(
                    id = o.getString("id"),
                    scope = MemoryScope.valueOf(o.getString("scope")),
                    room = o.optString("room"),
                    person = o.optString("person"),
                    text = o.getString("text"),
                    source = o.optString("source"),
                    pinned = o.optBoolean("pinned"),
                    createdAt = o.getLong("createdAt"),
                    updatedAt = o.getLong("updatedAt"),
                )
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun write(file: File, notes: List<MemoryNote>) {
        file.parentFile?.mkdirs()
        val arr = JSONArray()
        notes.forEach { n ->
            arr.put(
                JSONObject().put("id", n.id).put("scope", n.scope.name).put("room", n.room)
                    .put("person", n.person).put("text", n.text).put("source", n.source)
                    .put("pinned", n.pinned).put("createdAt", n.createdAt).put("updatedAt", n.updatedAt),
            )
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
