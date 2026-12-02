package com.example.kakaotalkautobot

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ConversationRow(val sender: String, val text: String, val outgoing: Boolean, val time: String)

/** 대화 보기 화면용 순수 로직. room_log 를 읽기만 한다. */
object ConversationRows {
    const val EMPTY_HINT = "아직 주고받은 메시지가 없습니다. 이 방에 카톡이 오면 여기에 쌓입니다."

    fun build(
        messages: List<LoggedMessage>,
        limit: Int = 200,
        zone: TimeZone = TimeZone.getDefault()
    ): List<ConversationRow> {
        val fmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = zone }
        return messages.takeLast(limit.coerceAtLeast(0)).map {
            ConversationRow(it.sender, it.text, !it.incoming, fmt.format(Date(it.timestamp)))
        }
    }

    fun minutesBetween(a: String, b: String): Int = toMinutes(b) - toMinutes(a)

    fun typingLabel(personaName: String?): String {
        val name = personaName?.trim().orEmpty()
        return if (name.isEmpty()) "AI가 답장 만드는 중…" else "AI가 답장 만드는 중… ($name)"
    }

    private fun toMinutes(hhmm: String): Int {
        val (h, m) = hhmm.split(":")
        return h.toInt() * 60 + m.toInt()
    }
}

data class ReplyState(val room: String, val generating: Boolean, val personaName: String? = null) {
    companion object {
        const val ACTION = "com.example.kakaotalkautobot.REPLY_STATE"

        fun toExtras(s: ReplyState): Map<String, Any?> =
            mapOf("room" to s.room, "generating" to s.generating, "persona" to s.personaName)

        fun fromExtras(m: Map<String, Any?>): ReplyState? {
            val room = (m["room"] as? String)?.takeIf { it.isNotBlank() } ?: return null
            return ReplyState(room, m["generating"] as? Boolean ?: false, m["persona"] as? String)
        }
    }
}
