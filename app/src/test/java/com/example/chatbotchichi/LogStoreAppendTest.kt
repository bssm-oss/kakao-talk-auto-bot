package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 앱 로그는 줄마다 파일 전체를 다시 쓰지 않고 덧붙인다. 화면에 보이는 것은 지금처럼 마지막 100줄. */
class LogStoreAppendTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun file() = File(tmp.newFolder("logs"), "app.log")

    @Test
    fun keepsLast100Lines_inOrder() {
        val f = file()
        for (i in 1..1_000) LogStore.appendTo(f, "[00:00:00][IN] 줄 $i")
        val expected = (901..1_000).joinToString("\n", postfix = "\n") { "[00:00:00][IN] 줄 $it" }
        assertEquals(expected, LogStore.readLast(f))
    }

    @Test
    fun fewLines_returnedAsIs() {
        val f = file()
        LogStore.appendTo(f, "a")
        LogStore.appendTo(f, "b")
        assertEquals("a\nb\n", LogStore.readLast(f))
    }

    @Test
    fun missingFile_isEmpty() {
        assertEquals("", LogStore.readLast(File(tmp.root, "none.log")))
    }

    @Test
    fun fileSizeStaysBounded() {
        val f = file()
        val line = "[00:00:00][IN] [방] 민수: " + "가".repeat(60)
        for (i in 1..20_000) LogStore.appendTo(f, "$line $i")
        assertTrue("파일이 ${f.length()} 바이트로 커짐", f.length() <= LogStore.TRIM_BYTES + 1_000)
        val lines = LogStore.readLast(f).trimEnd('\n').split("\n")
        assertEquals(100, lines.size)
        assertEquals("$line 20000", lines.last())
    }
}
