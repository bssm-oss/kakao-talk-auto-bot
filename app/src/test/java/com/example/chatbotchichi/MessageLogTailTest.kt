package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 방 기록의 끝부분만 읽는 함수. 메시지가 올 때마다 기록 전체를 다시 읽지 않기 위한 것이다. */
class MessageLogTailTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun msg(i: Int) = LoggedMessage(
        room = "방",
        sender = if (i % 3 == 0) "나" else "민수",
        text = "메시지 $i 한글 😀 \"따옴표\" \\ 끝",
        incoming = i % 3 != 0,
        timestamp = 1_000L + i
    )

    private fun fill(dir: File, n: Int) = repeat(n) { MessageLog.append(dir, msg(it)) }

    private fun onlyFile(dir: File): File = dir.listFiles()!!.single()

    @Test
    fun readSince_sameAsFullScan() {
        val dir = tmp.newFolder("log")
        fill(dir, 300)
        val all = MessageLog.read(dir, "방")
        for (since in listOf(0L, 999L, 1_000L, 1_001L, 1_150L, 1_298L, 1_299L, 5_000L)) {
            assertEquals("since=$since", all.filter { it.timestamp > since }, MessageLog.readSince(dir, "방", since))
        }
    }

    @Test
    fun readLast_sameAsTakeLast() {
        val dir = tmp.newFolder("log")
        fill(dir, 300)
        val all = MessageLog.read(dir, "방")
        for (n in listOf(0, 1, 40, 299, 300, 1_000)) {
            assertEquals("n=$n", all.takeLast(n), MessageLog.readLast(dir, "방", n))
        }
    }

    @Test
    fun missingRoom_isEmpty() {
        val dir = tmp.newFolder("log")
        assertEquals(emptyList<LoggedMessage>(), MessageLog.readSince(dir, "없는방", 0L))
        assertEquals(emptyList<LoggedMessage>(), MessageLog.readLast(dir, "없는방", 10))
    }

    @Test
    fun skipsBrokenLines_andLastLineWithoutNewline() {
        val dir = tmp.newFolder("log")
        fill(dir, 10)
        val file = onlyFile(dir)
        file.appendText("깨진 줄\n\n{\"room\":\"방\"}\n")
        file.appendText(MessageLog.encode(msg(10))) // 끝에 줄바꿈 없음
        val expected = (0..10).map { msg(it) }
        assertEquals(expected, MessageLog.read(dir, "방"))
        assertEquals(expected.takeLast(3), MessageLog.readLast(dir, "방", 3))
        assertEquals(expected.filter { it.timestamp > 1_005L }, MessageLog.readSince(dir, "방", 1_005L))
    }

    @Test
    fun countSince_stillCountsEveryMessageAfter() {
        val dir = tmp.newFolder("log")
        fill(dir, 50)
        assertEquals(9, MessageLog.countSince(dir, "방", 1_040L))
    }

    /** 큰 기록(약 15만 줄)에서 끝 20개만 찾을 때 파일 전체를 풀지 않는다. */
    @Test
    fun tailRead_doesNotScanWholeFile() {
        val dir = tmp.newFolder("log")
        MessageLog.append(dir, msg(0))
        val file = onlyFile(dir)
        val total = 150_000
        file.bufferedWriter().use { w ->
            for (i in 0 until total) {
                w.write(MessageLog.encode(msg(i)))
                w.write("\n")
            }
        }
        val since = 1_000L + total - 21
        MessageLog.readSince(dir, "방", since) // 한 번 데워 둔다
        val started = System.nanoTime()
        val tail = MessageLog.readSince(dir, "방", since)
        val last = MessageLog.readLast(dir, "방", 40)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(20, tail.size)
        assertEquals(1_000L + total - 1, tail.last().timestamp)
        assertEquals(40, last.size)
        assertTrue("끝부분 읽기가 ${elapsedMs}ms 걸림(전체를 읽는 것으로 보임)", elapsedMs < 300)
    }
}
