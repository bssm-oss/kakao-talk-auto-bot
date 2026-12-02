package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ConversationRowsTest {
    private val seoul = TimeZone.getTimeZone("Asia/Seoul")
    private val base = 1_796_100_000_000L // 2026-12-01 (KST) 근처의 고정 시각

    private fun m(sender: String, text: String, incoming: Boolean, plusMin: Int) =
        LoggedMessage("방", sender, text, incoming, base + plusMin * 60_000L)

    @Test
    fun buildsBubblesInOrderWithSideAndTime() {
        val rows = ConversationRows.build(
            listOf(m("민수", "뭐 해?", true, 0), m("나", "그냥 있어", false, 1)),
            zone = seoul
        )
        assertEquals(2, rows.size)
        assertEquals("민수", rows[0].sender)
        assertFalse(rows[0].outgoing)
        assertTrue(rows[1].outgoing)
        assertEquals("그냥 있어", rows[1].text)
        assertTrue(rows[0].time.matches(Regex("\\d{2}:\\d{2}")))
        assertEquals(1, ConversationRows.minutesBetween(rows[0].time, rows[1].time))
    }

    @Test
    fun keepsOnlyTheNewestRows() {
        val many = (1..300).map { m("민수", "메시지 $it", true, it) }
        val rows = ConversationRows.build(many, limit = 200, zone = seoul)
        assertEquals(200, rows.size)
        assertEquals("메시지 101", rows.first().text)
        assertEquals("메시지 300", rows.last().text)
    }

    @Test
    fun emptyConversationHasAHint() {
        assertEquals(emptyList<ConversationRow>(), ConversationRows.build(emptyList(), zone = seoul))
        assertTrue(ConversationRows.EMPTY_HINT.contains("아직"))
    }

    @Test
    fun typingLabelNamesThePersona() {
        assertEquals("AI가 답장 만드는 중… (노조미)", ConversationRows.typingLabel("노조미"))
        assertEquals("AI가 답장 만드는 중…", ConversationRows.typingLabel(null))
        assertEquals("AI가 답장 만드는 중…", ConversationRows.typingLabel(" "))
    }

    @Test
    fun replyStateIntentRoundTrip() {
        val state = ReplyState(room = "노조미방", generating = true, personaName = "노조미")
        assertEquals(state, ReplyState.fromExtras(ReplyState.toExtras(state)))
        assertEquals(null, ReplyState.fromExtras(emptyMap()))
    }
}
