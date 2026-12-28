package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderFormTest {
    @Test
    fun labelsListLocalFirst() {
        assertEquals(listOf("로컬 Gemma 4", "NVIDIA (원격)", "Hive (원격)"), ProviderForm.LABELS)
        assertEquals(0, ProviderForm.indexOf(RemoteProvider.Settings()))
        assertEquals(1, ProviderForm.indexOf(RemoteProvider.Settings(type = RemoteProvider.TYPE_NVIDIA)))
        assertEquals(2, ProviderForm.indexOf(RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveApiKey = "k")))
        assertNull(ProviderForm.engineAt(0))
        assertEquals(RemoteEngine.NVIDIA, ProviderForm.engineAt(1))
        assertEquals(RemoteEngine.HIVE, ProviderForm.engineAt(2))
    }

    @Test
    fun blankKeyInputKeepsSavedKey() {
        val saved = RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveModel = "m", hiveApiKey = "old-key")
        val next = ProviderForm.toSettings(selectedIndex = 2, modelInput = " m2 ", keyInput = "  ", saved = saved)
        assertEquals(RemoteProvider.TYPE_HIVE, next.type)
        assertEquals("m2", next.hiveModel)
        assertEquals("old-key", next.hiveApiKey)
    }

    @Test
    fun newKeyInputReplacesSavedKeyAndBlankModelFallsBack() {
        val next = ProviderForm.toSettings(selectedIndex = 2, modelInput = "", keyInput = " new-key ", saved = RemoteProvider.Settings())
        assertEquals("new-key", next.hiveApiKey)
        assertEquals(HiveClient.DEFAULT_MODEL, next.hiveModel)
    }

    @Test
    fun savingNvidiaLeavesHiveValuesAlone() {
        val saved = RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveModel = "h", hiveApiKey = "h-key", nvidiaApiKey = "n-old")
        val next = ProviderForm.toSettings(selectedIndex = 1, modelInput = " n-model ", keyInput = "", saved = saved)
        assertEquals(RemoteProvider.TYPE_NVIDIA, next.type)
        assertEquals("n-model" to "n-old", next.nvidiaModel to next.nvidiaApiKey)
        assertEquals("h" to "h-key", next.hiveModel to next.hiveApiKey)
        val replaced = ProviderForm.toSettings(selectedIndex = 1, modelInput = "", keyInput = " n-new ", saved = saved)
        assertEquals(RemoteEngine.NVIDIA.defaultModel to "n-new", replaced.nvidiaModel to replaced.nvidiaApiKey)
        assertEquals("h-key", replaced.hiveApiKey)
    }

    @Test
    fun choosingLocalKeepsHiveValuesForLater() {
        val saved = RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveModel = "m", hiveApiKey = "k")
        val next = ProviderForm.toSettings(selectedIndex = 0, modelInput = "m", keyInput = "", saved = saved)
        assertEquals(RemoteProvider.TYPE_LOCAL, next.type)
        assertEquals("k", next.hiveApiKey)
        assertFalse(next.usesRemote)
    }

    @Test
    fun summaryNamesTheEngineWithoutTheKey() {
        val hive = RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveModel = "deepseek-x", hiveApiKey = "sk-secret-1234")
        val text = ProviderForm.summary(hive, localStatus = "Gemma 4 로컬 · 모델 미설치")
        assertEquals("Hive 원격 · deepseek-x", text)
        assertFalse(text.contains("sk-secret"))
        assertEquals("Gemma 4 로컬 · 모델 미설치", ProviderForm.summary(RemoteProvider.Settings(), "Gemma 4 로컬 · 모델 미설치"))
        assertEquals(
            "Hive 원격 · 키 없음(로컬 사용 중)",
            ProviderForm.summary(RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE), "x")
        )
    }

    @Test
    fun nvidiaSummaryAndNotice() {
        val nvidia = RemoteProvider.Settings(type = RemoteProvider.TYPE_NVIDIA, nvidiaModel = "qwen-x", nvidiaApiKey = "nvapi-secret-1234")
        assertEquals("NVIDIA 원격 · qwen-x", ProviderForm.summary(nvidia, "x"))
        assertEquals("NVIDIA 원격 · 키 없음(로컬 사용 중)", ProviderForm.summary(RemoteProvider.Settings(type = RemoteProvider.TYPE_NVIDIA), "x"))
        assertTrue(ProviderForm.notice(RemoteEngine.NVIDIA).contains("개인정보"))
        assertEquals("", ProviderForm.notice(RemoteEngine.HIVE))
    }

    @Test
    fun keyHintShowsOnlyMaskedTail() {
        assertEquals("Hive API 키", ProviderForm.keyHint(RemoteEngine.HIVE, RemoteProvider.Settings()))
        assertEquals("NVIDIA API 키", ProviderForm.keyHint(RemoteEngine.NVIDIA, RemoteProvider.Settings(hiveApiKey = "sk-1234567890wxyz")))
        val hint = ProviderForm.keyHint(RemoteEngine.HIVE, RemoteProvider.Settings(hiveApiKey = "sk-1234567890wxyz"))
        assertTrue(hint.contains("••••wxyz"))
        assertFalse(hint.contains("1234567890"))
    }
}
