package com.example.kakaotalkautobot

import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** debug 빌드 전용 진단 기록: 카톡 알림의 모양만 남긴다. 메시지 본문은 넣지 않는다. */
object KakaoNotificationDiag {
    private const val MAX_LINES = 300

    @Suppress("DEPRECATION")
    fun line(sbn: StatusBarNotification, extras: Bundle, fields: KakaoNotificationFields, resolvedRoom: String?): String? =
        try {
            JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("tag", sbn.tag.orNull())
                .put("shortcutId", (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) sbn.notification.shortcutId else null).orNull())
                .put("keys", JSONArray(extras.keySet().sorted()))
                .put("title", fields.title.orNull())
                .put("conversationTitle", fields.conversationTitle.orNull())
                .put("hiddenConversationTitle", fields.hiddenConversationTitle.orNull())
                .put("subText", fields.subText.orNull())
                .put("summaryText", fields.summaryText.orNull())
                .put("isGroupConversation", fields.isGroupConversation ?: JSONObject.NULL)
                .put("shortcutLabel", fields.shortcutLabel.orNull())
                .put("lastMessageSender", fields.lastMessageSender.orNull())
                .put("resolvedRoom", resolvedRoom.orNull())
                .toString()
        } catch (error: Throwable) {
            Log.w("AutoReply-Diag", "진단 기록 생성 실패", error)
            null
        }

    fun append(filesDir: File, line: String) {
        try {
            val file = File(filesDir, "diag/kakao_notifications.jsonl")
            file.parentFile?.mkdirs()
            val previous = if (file.exists()) file.readLines() else emptyList()
            file.writeText((previous + line).takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
        } catch (error: Throwable) {
            Log.w("AutoReply-Diag", "진단 기록 저장 실패", error)
        }
    }

    private fun String?.orNull(): Any = this ?: JSONObject.NULL
}
