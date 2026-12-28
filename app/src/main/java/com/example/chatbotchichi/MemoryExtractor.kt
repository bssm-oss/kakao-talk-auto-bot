package com.example.kakaotalkautobot

import org.json.JSONObject
import java.io.File

/** 쌓인 대화에서 방·사람 기억을 자동으로 뽑는다. 호출자가 generate 로 모델을 정한다. */
object MemoryExtractor {
    const val TRIGGER_COUNT = 20
    const val WINDOW = 40
    const val MAX_FACTS = 5
    /** 호출이 실패한 방은 이 시간 동안 다시 부르지 않는다. */
    const val RETRY_AFTER_FAILURE_MS = 10 * 60 * 1000L
    private const val KEY_FAILED_AT = "_failedAt"
    private const val MAX_TEXT = 200

    data class Extracted(val scope: MemoryScope, val person: String, val text: String)

    fun buildPrompt(room: String, messages: List<LoggedMessage>): String = buildString {
        appendLine("아래 카톡 대화에서 시간이 지나도 쓸모 있는 사실(일정·약속·취향·관계·방 규칙)만 최대 ${MAX_FACTS}개 뽑아라.")
        appendLine("잡담·감정·일회성 내용은 빼고, 전화번호·주소·계좌 같은 개인정보는 쓰지 마라.")
        appendLine("출력 형식: 한 줄에 하나씩 \"ROOM: 사실\" 또는 \"PERSON 이름: 사실\". 뽑을 것이 없으면 \"없음\".")
        appendLine()
        appendLine("대화:")
        messages.forEach { m -> appendLine("${if (m.incoming) m.sender else "나"}: ${m.text}") }
    }.trimEnd()

    fun parse(output: String, knownSenders: Set<String>): List<Extracted> {
        val out = mutableListOf<Extracted>()
        for (raw in output.lines()) {
            val line = raw.trim()
            val item = when {
                line.startsWith("ROOM:") -> Extracted(MemoryScope.ROOM, "", line.removePrefix("ROOM:").trim())
                line.startsWith("PERSON ") && line.contains(':') -> {
                    val name = line.substringBefore(':').removePrefix("PERSON").trim()
                    if (name !in knownSenders) continue
                    Extracted(MemoryScope.PERSON, name, line.substringAfter(':').trim())
                }
                else -> continue
            }
            if (item.text.isBlank() || item.text.length > MAX_TEXT) continue
            out += item
            if (out.size >= MAX_FACTS) break
        }
        return out
    }

    @Synchronized
    fun run(
        logDir: File,
        memoryDir: File,
        stateFile: File,
        room: String,
        now: Long = System.currentTimeMillis(),
        generate: (String) -> String?
    ): Int {
        val state = readState(stateFile)
        val failedAt = state.optJSONObject(KEY_FAILED_AT)?.takeIf { it.has(room) }?.optLong(room, 0L)
        if (failedAt != null && now - failedAt < RETRY_AFTER_FAILURE_MS) return 0
        val lastTs = state.optLong(room, 0L)
        if (MessageLog.readSince(logDir, room, lastTs).count { it.incoming } < TRIGGER_COUNT) return 0
        val window = MessageLog.readLast(logDir, room, WINDOW)
        val output = generate(buildPrompt(room, window))
        if (output == null) {
            val failed = state.optJSONObject(KEY_FAILED_AT) ?: JSONObject().also { state.put(KEY_FAILED_AT, it) }
            failed.put(room, now)
            writeState(stateFile, state)
            return 0
        }
        val senders = window.filter { it.incoming }.map { it.sender }.toSet()
        var added = 0
        for (f in parse(output, senders)) {
            try {
                MemoryStore.add(memoryDir, f.scope, room, f.person, f.text, source = "summary", now = now)
                added++
            } catch (_: IllegalArgumentException) {
            }
        }
        state.put(room, window.last().timestamp)
        state.optJSONObject(KEY_FAILED_AT)?.remove(room)
        writeState(stateFile, state)
        return added
    }

    private fun writeState(file: File, state: JSONObject) {
        file.parentFile?.mkdirs()
        file.writeText(state.toString())
    }

    private fun readState(file: File): JSONObject =
        try {
            if (file.exists()) JSONObject(file.readText()) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
}
