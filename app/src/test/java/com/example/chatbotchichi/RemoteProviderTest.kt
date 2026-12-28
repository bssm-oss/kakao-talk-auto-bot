package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class RemoteProviderTest {
    private val config = AutoReplyJson.defaultConfig("방")

    @Test
    fun settings_defaultToLocalAndNeedKeyForHive() {
        val defaults = RemoteProvider.Settings()
        assertEquals(RemoteProvider.TYPE_LOCAL, defaults.type)
        assertEquals(HiveClient.DEFAULT_MODEL, defaults.hiveModel)
        assertFalse(defaults.usesRemote)
        assertFalse(RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveApiKey = " ").usesRemote)
        assertTrue(RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveApiKey = "k").usesRemote)
    }

    @Test
    fun nvidiaAndHiveKeepSeparateModelAndKey() {
        val both = RemoteProvider.Settings(
            type = RemoteProvider.TYPE_NVIDIA,
            hiveModel = "h-model", hiveApiKey = "h-key",
            nvidiaModel = "n-model", nvidiaApiKey = "n-key"
        )
        assertTrue(both.usesRemote)
        assertEquals(RemoteEngine.NVIDIA, both.engine)
        assertEquals("n-model" to "n-key", both.model to both.apiKey)
        val hive = both.copy(type = RemoteProvider.TYPE_HIVE)
        assertEquals(RemoteEngine.HIVE, hive.engine)
        assertEquals("h-model" to "h-key", hive.model to hive.apiKey)
        val local = both.copy(type = RemoteProvider.TYPE_LOCAL)
        assertNull(local.engine)
        assertFalse(local.usesRemote)
    }

    @Test
    fun nvidiaNeedsItsOwnKey() {
        assertFalse(RemoteProvider.Settings(type = RemoteProvider.TYPE_NVIDIA, hiveApiKey = "h-key").usesRemote)
        assertEquals(RemoteEngine.NVIDIA.defaultModel, RemoteProvider.Settings(type = RemoteProvider.TYPE_NVIDIA).model)
    }

    @Test
    fun engines_pointAtTheRightHosts() {
        assertEquals("https://integrate.api.nvidia.com/v1/chat/completions", RemoteEngine.NVIDIA.endpoint)
        assertEquals("qwen/qwen4-35b-a3b", RemoteEngine.NVIDIA.defaultModel)
        assertEquals(0.3, RemoteEngine.NVIDIA.temperature!!, 0.0)
        assertEquals(HiveClient.DEFAULT_ENDPOINT, RemoteEngine.HIVE.endpoint)
        assertEquals(HiveClient.DEFAULT_MODEL, RemoteEngine.HIVE.defaultModel)
        assertNull(RemoteEngine.HIVE.temperature)
    }

    @Test
    fun normalizeType_acceptsOnlyKnownValues() {
        assertEquals(RemoteProvider.TYPE_NVIDIA, RemoteProvider.normalizeType(" NVIDIA "))
        assertEquals(RemoteProvider.TYPE_HIVE, RemoteProvider.normalizeType(" Hive "))
        assertEquals(RemoteProvider.TYPE_LOCAL, RemoteProvider.normalizeType("openai"))
        assertEquals(RemoteProvider.TYPE_LOCAL, RemoteProvider.normalizeType(null))
    }

    @Test
    fun maskedKey_showsOnlyLastFour() {
        assertEquals("", RemoteProvider.maskedKey(""))
        assertEquals("••••", RemoteProvider.maskedKey("abc"))
        assertEquals("••••wxyz", RemoteProvider.maskedKey("sk-1234567890wxyz"))
    }

    @Test
    fun remoteCandidates_callHiveOnceAndScoreTheReply() {
        val calls = AtomicInteger()
        val settings = RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveModel = "m-1", hiveApiKey = "k")
        val (candidates, error) = AiProviderClient.generateRemoteCandidates(
            prompt = "프롬프트",
            config = config,
            message = "밥 먹었어?",
            history = emptyList(),
            settings = settings
        ) { apiKey, model, prompt, maxTokens ->
            calls.incrementAndGet()
            assertEquals("k", apiKey)
            assertEquals("m-1", model)
            assertEquals("프롬프트", prompt)
            assertEquals(AiProviderClient.HIVE_MAX_TOKENS, maxTokens)
            HiveClient.Result(text = "응 방금 먹었어")
        }
        assertEquals(1, calls.get())
        assertNull(error)
        assertEquals(listOf("hive"), candidates.map { it.source })
        assertEquals("응 방금 먹었어", candidates.single().reply)
    }

    @Test
    fun remoteCandidates_useTheNvidiaKeyModelAndSourceName() {
        val settings = RemoteProvider.Settings(
            type = RemoteProvider.TYPE_NVIDIA, hiveApiKey = "h-key", nvidiaModel = "n-model", nvidiaApiKey = "n-key"
        )
        val (candidates, error) = AiProviderClient.generateRemoteCandidates("p", config, "밥 먹었어?", emptyList(), settings) { key, model, _, _ ->
            assertEquals("n-key", key)
            assertEquals("n-model", model)
            HiveClient.Result(text = "응 방금 먹었어")
        }
        assertNull(error)
        assertEquals(listOf("nvidia"), candidates.map { it.source })
    }

    @Test
    fun remoteCandidates_passHiveErrorBack() {
        val settings = RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveApiKey = "k")
        val (candidates, error) = AiProviderClient.generateRemoteCandidates("p", config, "안녕", emptyList(), settings) { _, _, _, _ ->
            HiveClient.Result(error = "http 401")
        }
        assertEquals("http 401", error)
        assertTrue(candidates.all { it.reply.isBlank() })
    }

    @Test
    fun remoteCandidates_withoutKeyNeverCallHive() {
        val calls = AtomicInteger()
        val settings = RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveApiKey = "")
        val (candidates, error) = AiProviderClient.generateRemoteCandidates("p", config, "안녕", emptyList(), settings) { _, _, _, _ ->
            calls.incrementAndGet()
            HiveClient.Result(text = "x")
        }
        assertEquals(0, calls.get())
        assertEquals("missing api key", error)
        assertEquals(emptyList<ReplyQualityEvaluator.Candidate>(), candidates)
    }
}
