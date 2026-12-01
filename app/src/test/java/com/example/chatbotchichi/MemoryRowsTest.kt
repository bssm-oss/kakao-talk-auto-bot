package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MemoryRowsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun rowsGroupGlobalThenRoomThenPeopleByName() {
        val dir = tmp.newFolder()
        MemoryStore.add(dir, MemoryScope.GLOBAL, text = "나는 개발자", source = "user", now = 1)
        MemoryStore.add(dir, MemoryScope.ROOM, room = "방", text = "금요일 회의", source = "user", pinned = true, now = 2)
        MemoryStore.add(dir, MemoryScope.ROOM, room = "방", text = "자동 사실", source = "summary", now = 3)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "방", person = "지우", text = "커피 알레르기", source = "summary", now = 4)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "방", person = "민수", text = "고양이 나비", source = "summary", now = 5)
        MemoryStore.add(dir, MemoryScope.ROOM, room = "다른방", text = "다른 방 사실", source = "user", now = 6)

        val rows = MemoryRows.build(dir, room = "방")
        assertEquals(
            listOf(
                "전체 · 나는 개발자",
                "이 방 · 금요일 회의 (고정)",
                "이 방 · 자동 사실 (자동)",
                "민수 · 고양이 나비 (자동)",
                "지우 · 커피 알레르기 (자동)"
            ),
            rows.map { it.label }
        )
    }

    @Test
    fun emptyRoomHasNoRows() {
        assertEquals(emptyList<MemoryRows.Row>(), MemoryRows.build(tmp.newFolder(), room = "방"))
    }

    @Test
    fun peopleInRoomComeFromRoomFileOnly() {
        val dir = tmp.newFolder()
        MemoryStore.add(dir, MemoryScope.PERSON, room = "방", person = "민수", text = "a", source = "user", now = 1)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "다른방", person = "수아", text = "b", source = "user", now = 2)
        assertEquals(listOf("민수"), MemoryRows.people(dir, room = "방"))
    }

    @Test
    fun scopeChoicesAndAddFromForm() {
        assertEquals(listOf("이 방", "전체(나에 대한 사실)", "사람"), MemoryRows.SCOPE_LABELS)
        val dir = tmp.newFolder()
        MemoryRows.addFromForm(dir, room = "방", scopeIndex = 2, person = " 민수 ", text = "생일은 3월", now = 1)
        MemoryRows.addFromForm(dir, room = "방", scopeIndex = 0, person = "", text = "회의는 목요일", now = 2)
        val person = MemoryStore.list(dir, MemoryScope.PERSON, room = "방", person = "민수").single()
        assertEquals("user", person.source)
        assertEquals(true, person.pinned)
        assertEquals("회의는 목요일", MemoryStore.list(dir, MemoryScope.ROOM, room = "방").single().text)
    }
}
