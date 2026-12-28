package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 기억 추출 호출이 실패하면 다음 메시지마다 다시 부르지 않고 잠깐 쉰다(데이터·배터리). */
class MemoryExtractorRetryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun dirs() = Triple(tmp.newFolder("log"), tmp.newFolder("memory"), File(tmp.root, "memory_extract_state.json"))

    private fun fill(dir: File, room: String, n: Int, startTs: Long = 1_000L) = repeat(n) {
        MessageLog.append(dir, LoggedMessage(room, "민수", "메시지 $it", true, startTs + it))
    }

    @Test
    fun failure_waitsBeforeCallingAgain() {
        val (logDir, memDir, state) = dirs()
        fill(logDir, "방", 25)
        var calls = 0
        val t0 = 50_000_000L
        assertEquals(0, MemoryExtractor.run(logDir, memDir, state, "방", now = t0) { calls++; null })
        assertEquals(0, MemoryExtractor.run(logDir, memDir, state, "방", now = t0 + 1_000) { calls++; null })
        assertEquals(0, MemoryExtractor.run(logDir, memDir, state, "방", now = t0 + MemoryExtractor.RETRY_AFTER_FAILURE_MS - 1) { calls++; null })
        assertEquals("실패 뒤 쉬는 동안에는 다시 부르지 않는다", 1, calls)

        val added = MemoryExtractor.run(logDir, memDir, state, "방", now = t0 + MemoryExtractor.RETRY_AFTER_FAILURE_MS) {
            calls++
            "ROOM: 매주 금요일 저녁에 모인다"
        }
        assertEquals(2, calls)
        assertEquals(1, added)
    }

    @Test
    fun failureInOneRoom_doesNotBlockOtherRoom() {
        val (logDir, memDir, state) = dirs()
        fill(logDir, "가방", 25)
        fill(logDir, "나방", 25)
        val t0 = 50_000_000L
        MemoryExtractor.run(logDir, memDir, state, "가방", now = t0) { null }
        var calls = 0
        MemoryExtractor.run(logDir, memDir, state, "나방", now = t0 + 1) { calls++; "ROOM: 나방 규칙" }
        assertEquals(1, calls)
    }

    @Test
    fun success_resetsAndNeedsTwentyNewMessagesAgain() {
        val (logDir, memDir, state) = dirs()
        fill(logDir, "방", 25)
        var calls = 0
        val t0 = 50_000_000L
        MemoryExtractor.run(logDir, memDir, state, "방", now = t0) { calls++; "ROOM: 첫 기억" }
        fill(logDir, "방", MemoryExtractor.TRIGGER_COUNT - 1, startTs = 10_000L)
        MemoryExtractor.run(logDir, memDir, state, "방", now = t0 + 1) { calls++; "ROOM: 두 번째" }
        assertEquals("새 메시지가 기준보다 적으면 부르지 않는다", 1, calls)
        fill(logDir, "방", 1, startTs = 20_000L)
        MemoryExtractor.run(logDir, memDir, state, "방", now = t0 + 2) { calls++; "ROOM: 두 번째" }
        assertEquals(2, calls)
    }

    @Test
    fun stateFile_keepsWorkingAfterFailureAndSuccess() {
        val (logDir, memDir, state) = dirs()
        fill(logDir, "방", 25)
        val t0 = 50_000_000L
        MemoryExtractor.run(logDir, memDir, state, "방", now = t0) { null }
        MemoryExtractor.run(logDir, memDir, state, "방", now = t0 + MemoryExtractor.RETRY_AFTER_FAILURE_MS) { "ROOM: 기억" }
        assertTrue(state.readText().isNotBlank())
        var calls = 0
        MemoryExtractor.run(logDir, memDir, state, "방", now = t0 + 2 * MemoryExtractor.RETRY_AFTER_FAILURE_MS) { calls++; "ROOM: x" }
        assertEquals("성공 뒤 새 메시지가 없으면 부르지 않는다", 0, calls)
    }
}
