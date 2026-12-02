package com.example.kakaotalkautobot

/** 알림에서 읽은 원본 값. 안드로이드 클래스에 의존하지 않는다. */
data class KakaoNotificationFields(
    val title: String?,
    val text: String?,
    val bigText: String?,
    val conversationTitle: String?,
    val hiddenConversationTitle: String?,
    val subText: String?,
    val summaryText: String?,
    val isGroupConversation: Boolean?,
    val lastMessageSender: String?,
    val lastMessageText: String?,
    val shortcutLabel: String?
)

data class ParsedIncoming(val room: String, val sender: String, val message: String, val isGroup: Boolean)

object KakaoNotificationParser {
    /** 메시지 본문이 없으면 null. */
    fun parse(f: KakaoNotificationFields): ParsedIncoming? {
        var message = firstPresent(f.lastMessageText, f.text, f.bigText) ?: return null
        var sender = firstPresent(f.lastMessageSender, f.title) ?: "알수없음"
        val room = firstPresent(
            f.conversationTitle,
            f.hiddenConversationTitle,
            f.subText,
            f.summaryText,
            f.shortcutLabel,
            f.title
        ) ?: sender

        if (room == sender) {
            val idx = message.indexOf(": ")
            if (idx in 1..40) {
                val possibleSender = message.substring(0, idx).trim()
                val possibleMessage = message.substring(idx + 2).trim()
                if (possibleSender.isNotEmpty() && possibleMessage.isNotEmpty()) {
                    sender = possibleSender
                    message = possibleMessage
                }
            }
        }
        return ParsedIncoming(room, sender, message, f.isGroupConversation == true || room != sender)
    }

    private fun firstPresent(vararg values: String?): String? =
        values.firstNotNullOfOrNull { value -> value?.trim()?.takeIf { it.isNotEmpty() } }
}
