package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RoomRowTextTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun rowSaysReplyPersonaAndMemoryCount() {
        assertEquals("답장 켬 · 페르소나 노조미 · 기억 3개", RoomRowText.build(replyOn = true, personaLabel = "페르소나 노조미", memoryCount = 3))
        assertEquals("답장 끔 · 페르소나 없음 · 기억 없음", RoomRowText.build(replyOn = false, personaLabel = "페르소나 없음", memoryCount = 0))
    }

    @Test
    fun memoryCountIncludesRoomAndPeopleOfThatRoomOnly() {
        val dir = tmp.newFolder()
        MemoryStore.add(dir, MemoryScope.ROOM, room = "방", text = "a", source = "user", now = 1)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "방", person = "민수", text = "b", source = "summary", now = 2)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "다른방", person = "민수", text = "c", source = "summary", now = 3)
        MemoryStore.add(dir, MemoryScope.GLOBAL, text = "d", source = "user", now = 4)
        assertEquals(2, MemoryStore.countRoom(dir, "방"))
        assertEquals(0, MemoryStore.countRoom(dir, "없는방"))
    }

    @Test
    fun logPreviewShowsNewestLinesOnly() {
        val log = (1..10).joinToString("\n") { "[10:0$it][IN] 줄 $it" }
        assertEquals("[10:08][IN] 줄 8\n[10:09][IN] 줄 9\n[10:010][IN] 줄 10", RoomRowText.logPreview(log, lines = 3))
        assertEquals("아직 수집된 로그가 없습니다.", RoomRowText.logPreview("  \n", lines = 3))
    }
}
