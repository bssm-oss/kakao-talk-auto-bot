package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 카카오톡 알림 → (방, 발화자, 메시지, 단톡 여부).
 * 1번은 실제 폰(갤럭시 S23, 안드로이드 16, 2026-12-03)에서 잡은 카톡 1:1 알림 모양 그대로다:
 * title=보낸 사람, conversationTitle 키 없음, hiddenConversationTitle=null, subText=null,
 * isGroupConversation=false, MessagingStyle 마지막 메시지의 sender=보낸 사람.
 */
class KakaoNotificationParserTest {

    private fun fields(
        title: String? = null,
        text: String? = null,
        bigText: String? = null,
        conversationTitle: String? = null,
        hiddenConversationTitle: String? = null,
        subText: String? = null,
        summaryText: String? = null,
        isGroupConversation: Boolean? = null,
        lastMessageSender: String? = null,
        lastMessageText: String? = null,
        shortcutLabel: String? = null
    ) = KakaoNotificationFields(
        title = title,
        text = text,
        bigText = bigText,
        conversationTitle = conversationTitle,
        hiddenConversationTitle = hiddenConversationTitle,
        subText = subText,
        summaryText = summaryText,
        isGroupConversation = isGroupConversation,
        lastMessageSender = lastMessageSender,
        lastMessageText = lastMessageText,
        shortcutLabel = shortcutLabel
    )

    @Test
    fun realOneToOneShapeFromPhone() {
        val p = KakaoNotificationParser.parse(
            fields(
                title = "카카오톡",
                text = "기기 로그인 알림",
                isGroupConversation = false,
                lastMessageSender = "카카오톡",
                lastMessageText = "기기 로그인 알림"
            )
        )!!
        assertEquals("카카오톡", p.room)
        assertEquals("카카오톡", p.sender)
        assertEquals("기기 로그인 알림", p.message)
        assertFalse(p.isGroup)
    }

    @Test
    fun oneToOneWithShortcutLabelSameAsSender() {
        val p = KakaoNotificationParser.parse(
            fields(
                title = "나영",
                text = "내일 봐",
                isGroupConversation = false,
                lastMessageSender = "나영",
                lastMessageText = "내일 봐",
                shortcutLabel = "나영"
            )
        )!!
        assertEquals("나영", p.room)
        assertEquals("나영", p.sender)
        assertFalse(p.isGroup)
    }

    /** 신고된 버그: 엔비디아 단톡 메시지가 방 = 김태현(보낸 사람)으로 기록됐다. */
    @Test
    fun groupRoomFromConversationShortcutLabel() {
        val p = KakaoNotificationParser.parse(
            fields(
                title = "김태현",
                text = "오늘 발표 자료 올렸어",
                lastMessageSender = "김태현",
                lastMessageText = "오늘 발표 자료 올렸어",
                shortcutLabel = "엔비디아"
            )
        )!!
        assertEquals("엔비디아", p.room)
        assertEquals("김태현", p.sender)
        assertEquals("오늘 발표 자료 올렸어", p.message)
        assertTrue(p.isGroup)
    }

    @Test
    fun groupRoomFromHiddenConversationTitle() {
        val p = KakaoNotificationParser.parse(
            fields(
                title = "김태현",
                text = "ㅇㅋ",
                hiddenConversationTitle = "엔비디아",
                isGroupConversation = true,
                lastMessageSender = "김태현",
                lastMessageText = "ㅇㅋ"
            )
        )!!
        assertEquals("엔비디아", p.room)
        assertEquals("김태현", p.sender)
        assertTrue(p.isGroup)
    }

    @Test
    fun groupFlagTrueEvenWhenNamesMatch() {
        val p = KakaoNotificationParser.parse(
            fields(title = "민수", text = "안녕", conversationTitle = "민수", isGroupConversation = true, lastMessageSender = "민수", lastMessageText = "안녕")
        )!!
        assertTrue(p.isGroup)
    }

    @Test
    fun conversationTitleWinsOverOtherSources() {
        val p = KakaoNotificationParser.parse(
            fields(
                title = "민수",
                text = "안녕",
                conversationTitle = "스터디방",
                hiddenConversationTitle = "다른방",
                subText = "또다른방",
                summaryText = "요약방",
                shortcutLabel = "바로가기방",
                lastMessageSender = "민수",
                lastMessageText = "안녕"
            )
        )!!
        assertEquals("스터디방", p.room)
    }

    @Test
    fun sourceOrderAfterConversationTitle() {
        fun room(vararg pairs: Pair<String, String>): String {
            val m = pairs.toMap()
            return KakaoNotificationParser.parse(
                fields(
                    title = "민수",
                    text = "안녕",
                    hiddenConversationTitle = m["hidden"],
                    subText = m["sub"],
                    summaryText = m["summary"],
                    shortcutLabel = m["shortcut"]
                )
            )!!.room
        }
        assertEquals("H", room("hidden" to "H", "sub" to "S", "summary" to "Y", "shortcut" to "C"))
        assertEquals("S", room("sub" to "S", "summary" to "Y", "shortcut" to "C"))
        assertEquals("Y", room("summary" to "Y", "shortcut" to "C"))
        assertEquals("C", room("shortcut" to "C"))
        assertEquals("민수", room())
    }

    @Test
    fun blankSourcesAreSkippedAndTrimmed() {
        val p = KakaoNotificationParser.parse(
            fields(title = "민수", text = "안녕", conversationTitle = "  ", subText = "", shortcutLabel = "  스터디방  ")
        )!!
        assertEquals("스터디방", p.room)
    }

    @Test
    fun classicSubTextGroupWithoutMessagingStyle() {
        val p = KakaoNotificationParser.parse(fields(title = "민수", text = "오늘 저녁 뭐 먹을래?", subText = "스터디방"))!!
        assertEquals("스터디방", p.room)
        assertEquals("민수", p.sender)
        assertEquals("오늘 저녁 뭐 먹을래?", p.message)
        assertTrue(p.isGroup)
    }

    @Test
    fun senderPrefixSplitWhenOnlyTitleKnown() {
        val p = KakaoNotificationParser.parse(fields(title = "스터디방", text = "민수: 안녕"))!!
        assertEquals("스터디방", p.room)
        assertEquals("민수", p.sender)
        assertEquals("안녕", p.message)
    }

    @Test
    fun bigTextUsedWhenTextMissing() {
        val p = KakaoNotificationParser.parse(fields(title = "민수", bigText = "긴 메시지"))!!
        assertEquals("긴 메시지", p.message)
    }

    @Test
    fun lastMessageWinsOverText() {
        val p = KakaoNotificationParser.parse(
            fields(title = "민수", text = "새 메시지 3개", lastMessageSender = "지우", lastMessageText = "마지막 말", shortcutLabel = "스터디방")
        )!!
        assertEquals("지우", p.sender)
        assertEquals("마지막 말", p.message)
    }

    @Test
    fun noMessageMeansNull() {
        assertNull(KakaoNotificationParser.parse(fields(title = "민수", text = "  ")))
        assertNull(KakaoNotificationParser.parse(fields()))
    }

    @Test
    fun unknownSenderFallback() {
        val p = KakaoNotificationParser.parse(fields(text = "안녕", shortcutLabel = "스터디방"))!!
        assertEquals("알수없음", p.sender)
        assertEquals("스터디방", p.room)
    }
}
