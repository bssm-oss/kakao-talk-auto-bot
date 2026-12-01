package com.example.kakaotalkautobot

import java.io.File

/** 기억 보기 화면의 순수 로직(목록 만들기·폼 저장). */
object MemoryRows {
    data class Row(val id: String, val label: String)

    val SCOPE_LABELS = listOf("이 방", "전체(나에 대한 사실)", "사람")

    fun people(dir: File, room: String): List<String> = MemoryStore.listPeople(dir, room)

    fun build(dir: File, room: String): List<Row> {
        val rows = mutableListOf<Row>()
        fun add(prefix: String, notes: List<MemoryNote>) = notes.forEach { rows += Row(it.id, "$prefix · ${it.text}${tail(it)}") }
        add("전체", MemoryStore.list(dir, MemoryScope.GLOBAL))
        add("이 방", MemoryStore.list(dir, MemoryScope.ROOM, room = room))
        people(dir, room).forEach { add(it, MemoryStore.list(dir, MemoryScope.PERSON, room = room, person = it)) }
        return rows
    }

    private fun tail(n: MemoryNote) = when {
        n.source == "summary" -> " (자동)"
        n.pinned -> " (고정)"
        else -> ""
    }

    fun addFromForm(
        dir: File,
        room: String,
        scopeIndex: Int,
        person: String,
        text: String,
        now: Long = System.currentTimeMillis(),
    ): MemoryNote = when (scopeIndex) {
        1 -> MemoryStore.add(dir, MemoryScope.GLOBAL, text = text, source = "user", pinned = true, now = now)
        2 -> {
            val name = person.trim()
            require(name.isNotEmpty()) { "person name is blank" }
            MemoryStore.add(dir, MemoryScope.PERSON, room = room, person = name, text = text, source = "user", pinned = true, now = now)
        }
        else -> MemoryStore.add(dir, MemoryScope.ROOM, room = room, text = text, source = "user", pinned = true, now = now)
    }
}
