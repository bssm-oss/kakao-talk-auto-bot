package com.example.kakaotalkautobot

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicReference

class HiveClientTest {
    private lateinit var server: ServerSocket
    private val lastAuth = AtomicReference<String?>()
    private val lastBody = AtomicReference<String?>()
    private val lastMethod = AtomicReference<String?>()
    private val lastContentType = AtomicReference<String?>()
    @Volatile private var status = 200
    @Volatile private var responseBody = ""
    @Volatile private var delayMs = 0L

    private val endpoint get() = "http://127.0.0.1:${server.localPort}/v1/chat/completions"

    // android.jar 에는 com.sun.net.httpserver 가 없어서 ServerSocket 으로 아주 작은 HTTP/1.1 서버를 둔다.
    @Before
    fun setUp() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        Thread {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (e: SocketException) { break }
                socket.use { s ->
                    val input = s.getInputStream().buffered()
                    fun readLine(): String {
                        val bytes = java.io.ByteArrayOutputStream()
                        while (true) {
                            val b = input.read()
                            if (b == -1 || b == '\n'.code) break
                            if (b != '\r'.code) bytes.write(b)
                        }
                        return bytes.toString("UTF-8")
                    }
                    val requestLine = readLine()
                    lastMethod.set(requestLine.substringBefore(' '))
                    var contentLength = 0
                    while (true) {
                        val line = readLine()
                        if (line.isEmpty()) break
                        val name = line.substringBefore(':').trim().lowercase()
                        val value = line.substringAfter(':').trim()
                        when (name) {
                            "authorization" -> lastAuth.set(value)
                            "content-type" -> lastContentType.set(value)
                            "content-length" -> contentLength = value.toInt()
                        }
                    }
                    val body = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = input.read(body, read, contentLength - read)
                        if (n == -1) break
                        read += n
                    }
                    lastBody.set(body.toString(Charsets.UTF_8))
                    if (delayMs > 0) Thread.sleep(delayMs)
                    val bytes = responseBody.toByteArray(Charsets.UTF_8)
                    val head = "HTTP/1.1 $status X\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    try {
                        s.getOutputStream().apply { write(head.toByteArray()); write(bytes); flush() }
                    } catch (e: java.io.IOException) {
                    }
                }
            }
        }.apply { isDaemon = true }.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun okBody(content: String?) = JSONObject()
        .put("choices", org.json.JSONArray().put(
            JSONObject().put("message", JSONObject().put("role", "assistant").put("content", content ?: JSONObject.NULL)
                .put("reasoning_content", "생각 중..."))
        )).toString()

    @Test
    fun requestBody_turnsReasoningOffAndUsesCompletionTokens() {
        val json = JSONObject(HiveClient.buildRequestBody(model = "m-1", prompt = "안녕", maxTokens = 64))
        assertEquals("m-1", json.getString("model"))
        assertEquals("none", json.getString("reasoning_effort"))
        assertEquals(64, json.getInt("max_completion_tokens"))
        assertFalse(json.has("max_tokens"))
        assertFalse(json.has("temperature"))
        assertEquals(0.3, JSONObject(HiveClient.buildRequestBody("m-1", "안녕", 64, temperature = 0.3)).getDouble("temperature"), 0.0)
        val message = json.getJSONArray("messages").getJSONObject(0)
        assertEquals("user", message.getString("role"))
        assertEquals("안녕", message.getString("content"))
    }

    @Test
    fun parseResponse_readsContentOnly() {
        assertEquals("응 갈게", HiveClient.parseResponse(okBody("  응 갈게 \n")))
        assertNull(HiveClient.parseResponse(okBody("   ")))
        assertNull(HiveClient.parseResponse(okBody(null)))
        assertNull(HiveClient.parseResponse("""{"choices":[]}"""))
        assertNull(HiveClient.parseResponse("not json"))
    }

    @Test
    fun complete_postsWithBearerKeyAndReturnsText() {
        responseBody = okBody("ㅇㅋ 어디")
        val result = HiveClient.complete(endpoint, apiKey = "secret-key", model = "m-1", prompt = "밥 먹자", maxTokens = 32)
        assertEquals("ㅇㅋ 어디", result.text)
        assertNull(result.error)
        assertEquals("POST", lastMethod.get())
        assertEquals("Bearer secret-key", lastAuth.get())
        assertTrue(lastContentType.get().orEmpty().startsWith("application/json"))
        assertEquals("밥 먹자", JSONObject(lastBody.get()!!).getJSONArray("messages").getJSONObject(0).getString("content"))
    }

    @Test
    fun complete_reportsHttpErrorWithoutLeakingKey() {
        status = 401
        responseBody = """{"error":"bad key secret-key"}"""
        val result = HiveClient.complete(endpoint, apiKey = "secret-key", model = "m-1", prompt = "hi", maxTokens = 16)
        assertNull(result.text)
        assertTrue(result.error!!.contains("401"))
        assertFalse(result.error!!.contains("secret-key"))
    }

    @Test
    fun complete_reportsEmptyResponse() {
        responseBody = okBody("")
        val result = HiveClient.complete(endpoint, apiKey = "k", model = "m-1", prompt = "hi", maxTokens = 16)
        assertNull(result.text)
        assertEquals("empty response", result.error)
    }

    @Test
    fun complete_withoutKeyDoesNotCallServer() {
        val result = HiveClient.complete(endpoint, apiKey = "  ", model = "m-1", prompt = "hi", maxTokens = 16)
        assertEquals("missing api key", result.error)
        assertNull(lastMethod.get())
    }

    @Test
    fun complete_refusesPlainHttpToRemoteHosts() {
        val result = HiveClient.complete("http://example.com/v1/chat/completions", apiKey = "k", model = "m", prompt = "hi", maxTokens = 16)
        assertEquals("insecure endpoint", result.error)
    }

    @Test
    fun complete_timesOut() {
        delayMs = 1500
        responseBody = okBody("늦음")
        val result = HiveClient.complete(endpoint, apiKey = "k", model = "m", prompt = "hi", maxTokens = 16, connectTimeoutMs = 500, readTimeoutMs = 300)
        assertNull(result.text)
        assertTrue(result.error!!.contains("timeout"))
    }

    @Test
    fun defaults_pointAtHiveWithAModel() {
        assertTrue(HiveClient.DEFAULT_ENDPOINT.startsWith("https://"))
        assertTrue(HiveClient.DEFAULT_ENDPOINT.endsWith("/chat/completions"))
        assertTrue(HiveClient.DEFAULT_MODEL.isNotBlank())
    }
}
