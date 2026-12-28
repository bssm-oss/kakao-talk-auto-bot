package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MemoryExtractorTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun dirs() = Triple(tmp.newFolder("log"), tmp.newFolder("memory"), File(tmp.root, "memory/extract_state.json"))

    private fun log(dir: File, room: String, sender: String, text: String, ts: Long, incoming: Boolean = true) =
        MessageLog.append(dir, LoggedMessage(room, sender, text, incoming, ts))

    @Test
    fun parse_keepsRoomAndKnownPeopleOnly() {
        val output = """
            ROOM: 매주 금요일 저녁에 모인다
            PERSON 민수: 고양이 나비를 키운다
            PERSON 유령: 지어낸 사람
            그냥 설명 문장
            PERSON 지우: 다음 달에 이사 간다
        """.trimIndent()
        val parsed = MemoryExtractor.parse(output, knownSenders = setOf("민수", "지우"))
        assertEquals(
            listOf(
                MemoryExtractor.Extracted(MemoryScope.ROOM, "", "매주 금요일 저녁에 모인다"),
                MemoryExtractor.Extracted(MemoryScope.PERSON, "민수", "고양이 나비를 키운다"),
                MemoryExtractor.Extracted(MemoryScope.PERSON, "지우", "다음 달에 이사 간다")
            ),
            parsed
        )
    }

    @Test
    fun parse_handlesNothingAndCapsCount() {
        assertEquals(emptyList<MemoryExtractor.Extracted>(), MemoryExtractor.parse("없음", setOf("민수")))
        val many = (1..20).joinToString("\n") { "ROOM: 사실 $it" }
        assertEquals(MemoryExtractor.MAX_FACTS, MemoryExtractor.parse(many, emptySet()).size)
    }

    @Test
    fun prompt_listsOnlyThisRoomsMessagesWithSpeakers() {
        val messages = listOf(
            LoggedMessage("동아리방", "민수", "우리 고양이 나비가 아파", true, 1),
            LoggedMessage("동아리방", "나", "헐 괜찮아?", false, 2)
        )
        val prompt = MemoryExtractor.buildPrompt("동아리방", messages)
        assertTrue(prompt.contains("민수: 우리 고양이 나비가 아파"))
        assertTrue(prompt.contains("ROOM:"))
        assertTrue(prompt.contains("PERSON"))
        assertTrue(prompt.contains("없음"))
    }

    @Test
    fun run_waitsUntilEnoughNewMessages() {
        val (logDir, memDir, state) = dirs()
        for (i in 1 until MemoryExtractor.TRIGGER_COUNT) log(logDir, "방", "민수", "메시지 $i", i.toLong())
        var calls = 0
        val added = MemoryExtractor.run(logDir, memDir, state, "방") { calls++; "ROOM: x" }
        assertEquals(0, added)
        assertEquals(0, calls)
    }

    @Test
    fun run_extractsIntoThisRoomAndRemembersWhereItStopped() {
        val (logDir, memDir, state) = dirs()
        for (i in 1..MemoryExtractor.TRIGGER_COUNT) log(logDir, "방", if (i % 2 == 0) "민수" else "지우", "메시지 $i", i.toLong())
        log(logDir, "다른방", "민수", "다른 방 얘기", 999)
        var lastPrompt = ""
        val added = MemoryExtractor.run(logDir, memDir, state, "방") { prompt ->
            lastPrompt = prompt
            "ROOM: 매주 모인다\nPERSON 민수: 전화 010-1234-5678 로 연락"
        }
        assertEquals(2, added)
        assertFalse("other room messages are not sent", lastPrompt.contains("다른 방 얘기"))
        assertEquals(listOf("매주 모인다"), MemoryStore.list(memDir, MemoryScope.ROOM, room = "방").map { it.text })
        val person = MemoryStore.list(memDir, MemoryScope.PERSON, room = "방", person = "민수").single()
        assertEquals("summary", person.source)
        assertFalse(person.text.contains("010-1234-5678"))

        var again = 0
        assertEquals(0, MemoryExtractor.run(logDir, memDir, state, "방") { again++; "ROOM: y" })
        assertEquals("no new messages, no second call", 0, again)
    }

    @Test
    fun run_retriesLaterWhenGenerationFails() {
        val (logDir, memDir, state) = dirs()
        for (i in 1..MemoryExtractor.TRIGGER_COUNT) log(logDir, "방", "민수", "메시지 $i", i.toLong())
        assertEquals(0, MemoryExtractor.run(logDir, memDir, state, "방", now = 1_000L) { null })
        var calls = 0
        val later = 1_000L + MemoryExtractor.RETRY_AFTER_FAILURE_MS
        assertEquals(1, MemoryExtractor.run(logDir, memDir, state, "방", now = later) { calls++; "ROOM: 다시 시도" })
        assertEquals(1, calls)
    }

    @Test
    fun run_ignoresOwnOutgoingMessagesWhenCountingButShowsThemInPrompt() {
        val (logDir, memDir, state) = dirs()
        for (i in 1..MemoryExtractor.TRIGGER_COUNT) log(logDir, "방", "나", "내 답장 $i", i.toLong(), incoming = false)
        var calls = 0
        assertEquals(0, MemoryExtractor.run(logDir, memDir, state, "방") { calls++; "ROOM: x" })
        assertEquals(0, calls)
    }
}
