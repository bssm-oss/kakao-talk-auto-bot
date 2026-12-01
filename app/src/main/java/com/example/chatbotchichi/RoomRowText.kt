package com.example.kakaotalkautobot

object RoomRowText {
    const val EMPTY_LOG = "아직 수집된 로그가 없습니다."

    fun build(replyOn: Boolean, personaLabel: String, memoryCount: Int): String {
        val reply = if (replyOn) "답장 켬" else "답장 끔"
        val memory = if (memoryCount > 0) "기억 ${memoryCount}개" else "기억 없음"
        return "$reply · $personaLabel · $memory"
    }

    fun logPreview(log: String, lines: Int): String {
        val last = log.lines().filter { it.isNotBlank() }.takeLast(lines)
        return if (last.isEmpty()) EMPTY_LOG else last.joinToString("\n")
    }
}
