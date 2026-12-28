package com.example.kakaotalkautobot

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * 모델 파일(2.6GB) 다운로드가 끊기면 처음부터 다시 받지 않고 받은 곳부터 이어받는다(HTTP Range).
 * 서버가 Range 를 무시하면(200) 처음부터 받는다. 끝나면 크기·SHA-256 을 확인한다.
 */
class LlmModelDownloadResumeTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val payload = Random(7).nextBytes(300_000)
    private val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
    private lateinit var server: ServerSocket
    private val served = AtomicLong()
    @Volatile private var dropAfter = -1L      // 0 이상이면 다음 응답을 그 바이트 수만큼 보내고 끊는다
    @Volatile private var honorRange = true
    @Volatile private var lastRange: String? = null
    @Volatile private var failStatus = 0        // 0 이 아니면 본문 없이 이 코드로 답한다
    private val hits = AtomicLong()

    private val source get() = LlmModelManager.ModelSource("test", "http://127.0.0.1:${server.localPort}/model.bin", payload.size.toLong(), sha)

    private fun readLine(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1 || b == '\n'.code) break
            if (b != '\r'.code) bytes.write(b)
        }
        return bytes.toString("UTF-8")
    }

    @Before
    fun setUp() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        Thread {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (e: SocketException) { break }
                socket.use { s ->
                    val input = s.getInputStream().buffered()
                    readLine(input)
                    var range: String? = null
                    while (true) {
                        val line = readLine(input)
                        if (line.isEmpty()) break
                        if (line.substringBefore(':').trim().equals("range", true)) range = line.substringAfter(':').trim()
                    }
                    lastRange = range
                    hits.incrementAndGet()
                    if (failStatus != 0) {
                        s.getOutputStream().write("HTTP/1.1 $failStatus X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        return@use
                    }
                    val start = if (honorRange && range != null) range.removePrefix("bytes=").substringBefore('-').toLong() else 0L
                    val partial = honorRange && range != null
                    val bodyLen = payload.size - start
                    val head = buildString {
                        append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                        append("Content-Length: $bodyLen\r\n")
                        if (partial) append("Content-Range: bytes $start-${payload.size - 1}/${payload.size}\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    val out = s.getOutputStream()
                    try {
                        out.write(head.toByteArray())
                        val limit = if (dropAfter >= 0) dropAfter else bodyLen
                        dropAfter = -1
                        val n = minOf(limit, bodyLen).toInt()
                        out.write(payload, start.toInt(), n)
                        served.addAndGet(n.toLong())
                        out.flush()
                    } catch (_: java.io.IOException) {
                    }
                }
            }
        }.apply { isDaemon = true }.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun out() = File(tmp.newFolder("models"), "model.litertlm")
    private fun part(f: File) = File(f.parentFile, f.name + ".part")

    @Test
    fun interruptedDownload_resumesFromPartialFile() {
        val f = out()
        dropAfter = 120_000
        assertTrue("끊긴 다운로드는 실패로 끝난다", LlmModelManager.downloadTo(source, f, token = null).isFailure)
        val got = part(f).length()
        assertTrue("받은 만큼은 .part 로 남는다(지금 ${got}바이트)", got > 0)

        val r = LlmModelManager.downloadTo(source, f, token = null)
        assertTrue(r.isSuccess)
        assertEquals("bytes=$got-", lastRange)
        assertTrue(payload.contentEquals(f.readBytes()))
        assertFalse(part(f).exists())
        assertTrue("두 번에 걸쳐 보낸 양이 파일 크기와 비슷해야 한다(${served.get()})", served.get() <= payload.size + 1_000)
    }

    @Test
    fun serverIgnoringRange_restartsFromZero() {
        val f = out()
        dropAfter = 50_000
        LlmModelManager.downloadTo(source, f, token = null)
        honorRange = false
        val r = LlmModelManager.downloadTo(source, f, token = null)
        assertTrue(r.isSuccess)
        assertTrue(payload.contentEquals(f.readBytes()))
    }

    @Test
    fun brokenPartialBiggerThanExpected_isDiscarded() {
        val f = out()
        part(f).writeBytes(ByteArray(payload.size + 10) { 1 })
        val r = LlmModelManager.downloadTo(source, f, token = null)
        assertTrue(r.isSuccess)
        assertTrue(payload.contentEquals(f.readBytes()))
    }

    @Test
    fun wrongContent_failsValidationAndDeletesPartial() {
        val f = out()
        val bad = LlmModelManager.ModelSource("test", source.downloadUrl, payload.size.toLong(), "0".repeat(64))
        assertTrue(LlmModelManager.downloadTo(bad, f, token = null).isFailure)
        assertFalse(f.exists())
        assertFalse("검증에 실패한 파일은 이어받지 않도록 지운다", part(f).exists())
    }

    @Test
    fun completeFile_isNotDownloadedAgain() {
        val f = out()
        assertTrue(LlmModelManager.downloadTo(source, f, token = null).isSuccess)
        val before = served.get()
        assertTrue(LlmModelManager.downloadTo(source, f, token = null).isSuccess)
        assertEquals(before, served.get())
    }

    /** 다 받은 뒤 검증 전에 앱이 꺼진 경우. 2.6GB 를 다시 받지 않는다. */
    @Test
    fun fullSizePartial_isValidatedWithoutNetwork() {
        val f = out()
        part(f).writeBytes(payload)
        assertTrue(LlmModelManager.downloadTo(source, f, token = null).isSuccess)
        assertEquals(0L, hits.get())
        assertTrue(payload.contentEquals(f.readBytes()))
        assertFalse(part(f).exists())
    }

    @Test
    fun serverError_keepsPartialForLater() {
        val f = out()
        part(f).writeBytes(payload.copyOf(100_000))
        failStatus = 503
        assertTrue(LlmModelManager.downloadTo(source, f, token = null).isFailure)
        assertEquals(100_000L, part(f).length())
        failStatus = 0
        assertTrue(LlmModelManager.downloadTo(source, f, token = null).isSuccess)
        assertTrue(payload.contentEquals(f.readBytes()))
    }

    @Test
    fun progress_countsResumedBytesAndIsReportedOncePerPercent() {
        val f = out()
        part(f).writeBytes(payload.copyOf(150_000))
        val seen = mutableListOf<Int>()
        assertTrue(LlmModelManager.downloadTo(source, f, token = null) { seen.add(it) }.isSuccess)
        assertTrue("이어받기는 50% 부터 시작한다: $seen", seen.first() >= 50)
        assertEquals(100, seen.last())
        assertEquals("같은 값을 되풀이해 알리지 않는다", seen.distinct(), seen)
    }

    @Test
    fun secondDownloadWhileRunning_isRefused_andFirstFinishes() {
        val f = File(tmp.root, "m.bin")
        var second: Result<File>? = null
        val first = LlmModelManager.downloadTo(source, f, token = null) {
            if (second == null) second = LlmModelManager.downloadTo(source, f, token = null)
        }
        assertTrue("받는 중에 또 받으면 거절", second!!.isFailure)
        assertTrue("먼저 받던 것은 끝까지", first.isSuccess)
        assertEquals("서버에는 한 번만 요청", 1L, hits.get())
    }
}
