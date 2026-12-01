package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MessageLogTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun msg(room: String, text: String, ts: Long, sender: String = "민수", incoming: Boolean = true) =
        LoggedMessage(room = room, sender = sender, text = text, incoming = incoming, timestamp = ts)

    @Test
    fun encodeDecode_roundTripsTrickyText() {
        val original = msg("팀방 \"A\"", "줄바꿈\n있고 \"따옴표\" 와 \\ 역슬래시", 1700000000000L, sender = "지우: 별명")
        val line = MessageLog.encode(original)
        assertTrue("one line", !line.contains('\n'))
        assertEquals(original, MessageLog.decode(line))
    }

    @Test
    fun decode_returnsNullForBrokenLines() {
        assertNull(MessageLog.decode(""))
        assertNull(MessageLog.decode("{not json"))
        assertNull(MessageLog.decode("""{"room":"a"}"""))
    }

    @Test
    fun appendAndRead_keepsOrderAndLimitsToLatest() {
        val dir = tmp.newFolder()
        for (i in 1..5) MessageLog.append(dir, msg("방", "m$i", i.toLong()))
        assertEquals(listOf("m1", "m2", "m3", "m4", "m5"), MessageLog.read(dir, "방").map { it.text })
        assertEquals(listOf("m4", "m5"), MessageLog.read(dir, "방", limit = 2).map { it.text })
        assertEquals(emptyList<LoggedMessage>(), MessageLog.read(dir, "없는방"))
    }

    @Test
    fun rooms_doNotMixEvenWhenSafeNamesCollide() {
        val dir = tmp.newFolder()
        MessageLog.append(dir, msg("a/b", "슬래시", 1))
        MessageLog.append(dir, msg("a_b", "밑줄", 2))
        MessageLog.append(dir, msg("../../etc", "탈출", 3))
        assertEquals(listOf("슬래시"), MessageLog.read(dir, "a/b").map { it.text })
        assertEquals(listOf("밑줄"), MessageLog.read(dir, "a_b").map { it.text })
        assertEquals(listOf("탈출"), MessageLog.read(dir, "../../etc").map { it.text })
        dir.walkTopDown().filter { it.isFile }.forEach { file ->
            assertEquals("files stay directly inside the log dir", dir.canonicalPath, file.parentFile!!.canonicalPath)
        }
        assertEquals(setOf("a/b", "a_b", "../../etc"), MessageLog.rooms(dir).toSet())
    }

    @Test
    fun read_skipsCorruptLines() {
        val dir = tmp.newFolder()
        MessageLog.append(dir, msg("방", "앞", 1))
        val file = dir.listFiles()!!.single()
        file.appendText("garbage line\n")
        MessageLog.append(dir, msg("방", "뒤", 2))
        assertEquals(listOf("앞", "뒤"), MessageLog.read(dir, "방").map { it.text })
    }

    @Test
    fun append_rotatesToKeepFileSmallAndNewestMessages() {
        val dir = tmp.newFolder()
        for (i in 1..200) MessageLog.append(dir, msg("방", "메시지 번호 $i", i.toLong()), maxBytes = 4_000, keepLines = 20)
        val file = dir.listFiles()!!.single()
        assertTrue("size=${file.length()}", file.length() <= 4_000)
        val texts = MessageLog.read(dir, "방").map { it.text }
        assertEquals("메시지 번호 200", texts.last())
        assertTrue(texts.size in 20..200)
        assertEquals(texts.sortedBy { it.removePrefix("메시지 번호 ").toInt() }, texts)
    }

    @Test
    fun clear_removesOnlyThatRoom() {
        val dir = tmp.newFolder()
        MessageLog.append(dir, msg("방1", "a", 1))
        MessageLog.append(dir, msg("방2", "b", 2))
        MessageLog.clear(dir, "방1")
        assertEquals(emptyList<LoggedMessage>(), MessageLog.read(dir, "방1"))
        assertEquals(listOf("b"), MessageLog.read(dir, "방2").map { it.text })
    }

    @Test
    fun countSince_countsMessagesAfterTimestamp() {
        val dir = tmp.newFolder()
        for (i in 1..10) MessageLog.append(dir, msg("방", "m$i", i * 100L))
        assertEquals(4, MessageLog.countSince(dir, "방", 600L))
        assertEquals(10, MessageLog.countSince(dir, "방", 0L))
        assertEquals(0, MessageLog.countSince(dir, "없는방", 0L))
    }

    @Test
    fun missingDirectoryIsCreatedOnAppend() {
        val dir = File(tmp.root, "nested/room_log")
        MessageLog.append(dir, msg("방", "첫 메시지", 1))
        assertEquals(listOf("첫 메시지"), MessageLog.read(dir, "방").map { it.text })
    }
}
