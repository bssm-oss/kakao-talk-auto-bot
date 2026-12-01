package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MemoryStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun redact_hidesPhoneEmailAccountAndUrls() {
        val text = MemoryStore.redact("연락처 010-1234-5678, 메일 a.b@c.com, 계좌 110-123-456789, 주소 https://x.com/p?q=1 그리고 2026년 12월")
        assertFalse(text.contains("010-1234-5678"))
        assertFalse(text.contains("a.b@c.com"))
        assertFalse(text.contains("110-123-456789"))
        assertFalse(text.contains("https://x.com"))
        assertTrue("dates stay", text.contains("2026년 12월"))
        assertTrue(text.contains("<전화번호>"))
        assertTrue(text.contains("<이메일>"))
        assertTrue(text.contains("<번호>"))
        assertTrue(text.contains("<링크>"))
    }

    @Test
    fun add_redactsTrimsAndCapsLength() {
        val dir = tmp.newFolder()
        val note = MemoryStore.add(dir, MemoryScope.PERSON, room = "방", person = "민수", text = "  전화 01012345678 로 연락  " + "가".repeat(500), source = "summary", now = 1)
        assertTrue(note.text.startsWith("전화 <전화번호> 로 연락"))
        assertTrue(note.text.length <= MemoryStore.MAX_NOTE_CHARS)
    }

    @Test
    fun add_dedupesSameTextInSameBucket() {
        val dir = tmp.newFolder()
        val a = MemoryStore.add(dir, MemoryScope.ROOM, room = "방", text = "금요일마다 회의", source = "summary", now = 1)
        val b = MemoryStore.add(dir, MemoryScope.ROOM, room = "방", text = " 금요일마다 회의 ", source = "summary", now = 5)
        assertEquals(a.id, b.id)
        val notes = MemoryStore.list(dir, MemoryScope.ROOM, room = "방")
        assertEquals(1, notes.size)
        assertEquals(5L, notes.single().updatedAt)
    }

    @Test
    fun scopesAndRoomsAreSeparate() {
        val dir = tmp.newFolder()
        MemoryStore.add(dir, MemoryScope.GLOBAL, text = "내 생일은 6월", source = "user", now = 1)
        MemoryStore.add(dir, MemoryScope.ROOM, room = "방A", text = "A방 규칙", source = "user", now = 2)
        MemoryStore.add(dir, MemoryScope.ROOM, room = "방B", text = "B방 규칙", source = "user", now = 3)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "방A", person = "민수", text = "민수는 고양이를 키움", source = "summary", now = 4)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "방B", person = "민수", text = "B방 민수는 다른 사람", source = "summary", now = 5)
        assertEquals(listOf("내 생일은 6월"), MemoryStore.list(dir, MemoryScope.GLOBAL).map { it.text })
        assertEquals(listOf("A방 규칙"), MemoryStore.list(dir, MemoryScope.ROOM, room = "방A").map { it.text })
        assertEquals(listOf("민수는 고양이를 키움"), MemoryStore.list(dir, MemoryScope.PERSON, room = "방A", person = "민수").map { it.text })
    }

    @Test
    fun forPrompt_usesOnlyThisRoomAndThisSpeaker() {
        val dir = tmp.newFolder()
        MemoryStore.add(dir, MemoryScope.GLOBAL, text = "나는 개발자", source = "user", now = 1)
        MemoryStore.add(dir, MemoryScope.ROOM, room = "방A", text = "A방은 동아리방", source = "user", now = 2)
        MemoryStore.add(dir, MemoryScope.ROOM, room = "방B", text = "B방 비밀", source = "user", now = 3)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "방A", person = "민수", text = "민수는 고양이를 키움", source = "summary", now = 4)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "방A", person = "지우", text = "지우는 시험 기간", source = "summary", now = 5)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "방B", person = "민수", text = "B방 민수 정보", source = "summary", now = 6)

        val block = MemoryStore.forPrompt(dir, room = "방A", person = "민수", budgetChars = 500)
        assertTrue(block.contains("나는 개발자"))
        assertTrue(block.contains("A방은 동아리방"))
        assertTrue(block.contains("민수는 고양이를 키움"))
        assertFalse(block.contains("B방 비밀"))
        assertFalse(block.contains("B방 민수 정보"))
        assertFalse(block.contains("지우는 시험 기간"))
        assertTrue(block.indexOf("나는 개발자") < block.indexOf("A방은 동아리방"))
        assertTrue(block.indexOf("A방은 동아리방") < block.indexOf("민수는 고양이를 키움"))
    }

    @Test
    fun forPrompt_respectsBudgetAndIsEmptyWithoutNotes() {
        val dir = tmp.newFolder()
        assertEquals("", MemoryStore.forPrompt(dir, room = "방", person = "민수", budgetChars = 300))
        for (i in 1..30) MemoryStore.add(dir, MemoryScope.ROOM, room = "방", text = "방 사실 번호 $i 입니다", source = "summary", now = i.toLong())
        val block = MemoryStore.forPrompt(dir, room = "방", person = "민수", budgetChars = 120)
        assertTrue("len=${block.length}", block.length <= 120)
        assertTrue("newest first", block.contains("번호 30"))
    }

    @Test
    fun evictsOldestUnpinnedWhenBucketIsFull() {
        val dir = tmp.newFolder()
        MemoryStore.add(dir, MemoryScope.ROOM, room = "방", text = "고정된 규칙", source = "user", pinned = true, now = 0)
        for (i in 1..(MemoryStore.MAX_NOTES_PER_BUCKET + 5)) {
            MemoryStore.add(dir, MemoryScope.ROOM, room = "방", text = "자동 사실 $i", source = "summary", now = i.toLong())
        }
        val notes = MemoryStore.list(dir, MemoryScope.ROOM, room = "방")
        assertEquals(MemoryStore.MAX_NOTES_PER_BUCKET, notes.size)
        assertTrue(notes.any { it.text == "고정된 규칙" })
        assertFalse(notes.any { it.text == "자동 사실 1" })
        assertTrue(notes.any { it.text == "자동 사실 ${MemoryStore.MAX_NOTES_PER_BUCKET + 5}" })
    }

    @Test
    fun removeAndClearRoom() {
        val dir = tmp.newFolder()
        val a = MemoryStore.add(dir, MemoryScope.ROOM, room = "방", text = "지울 것", source = "user", now = 1)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "방", person = "민수", text = "사람 기억", source = "summary", now = 2)
        MemoryStore.add(dir, MemoryScope.GLOBAL, text = "전체 기억", source = "user", now = 3)
        assertTrue(MemoryStore.remove(dir, a.id))
        assertEquals(emptyList<MemoryNote>(), MemoryStore.list(dir, MemoryScope.ROOM, room = "방"))
        MemoryStore.clearRoom(dir, "방")
        assertEquals(emptyList<MemoryNote>(), MemoryStore.list(dir, MemoryScope.PERSON, room = "방", person = "민수"))
        assertEquals(1, MemoryStore.list(dir, MemoryScope.GLOBAL).size)
    }

    @Test
    fun survivesCorruptFile() {
        val dir = tmp.newFolder()
        MemoryStore.add(dir, MemoryScope.GLOBAL, text = "살아남기", source = "user", now = 1)
        dir.walkTopDown().filter { it.isFile }.forEach { it.writeText("{broken") }
        assertEquals(emptyList<MemoryNote>(), MemoryStore.list(dir, MemoryScope.GLOBAL))
        MemoryStore.add(dir, MemoryScope.GLOBAL, text = "새 기억", source = "user", now = 2)
        assertEquals(listOf("새 기억"), MemoryStore.list(dir, MemoryScope.GLOBAL).map { it.text })
    }
}
