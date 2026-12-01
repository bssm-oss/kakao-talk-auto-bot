package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderFormTest {
    @Test
    fun labelsListLocalFirst() {
        assertEquals(listOf("로컬 Gemma 4", "Hive (원격)"), ProviderForm.LABELS)
        assertEquals(0, ProviderForm.indexOf(RemoteProvider.Settings()))
        assertEquals(1, ProviderForm.indexOf(RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveApiKey = "k")))
    }

    @Test
    fun blankKeyInputKeepsSavedKey() {
        val saved = RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveModel = "m", hiveApiKey = "old-key")
        val next = ProviderForm.toSettings(selectedIndex = 1, modelInput = " m2 ", keyInput = "  ", saved = saved)
        assertEquals(RemoteProvider.TYPE_HIVE, next.type)
        assertEquals("m2", next.hiveModel)
        assertEquals("old-key", next.hiveApiKey)
    }

    @Test
    fun newKeyInputReplacesSavedKeyAndBlankModelFallsBack() {
        val next = ProviderForm.toSettings(selectedIndex = 1, modelInput = "", keyInput = " new-key ", saved = RemoteProvider.Settings())
        assertEquals("new-key", next.hiveApiKey)
        assertEquals(HiveClient.DEFAULT_MODEL, next.hiveModel)
    }

    @Test
    fun choosingLocalKeepsHiveValuesForLater() {
        val saved = RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveModel = "m", hiveApiKey = "k")
        val next = ProviderForm.toSettings(selectedIndex = 0, modelInput = "m", keyInput = "", saved = saved)
        assertEquals(RemoteProvider.TYPE_LOCAL, next.type)
        assertEquals("k", next.hiveApiKey)
        assertFalse(next.usesHive)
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
    fun keyHintShowsOnlyMaskedTail() {
        assertEquals("Hive API 키", ProviderForm.keyHint(RemoteProvider.Settings()))
        val hint = ProviderForm.keyHint(RemoteProvider.Settings(hiveApiKey = "sk-1234567890wxyz"))
        assertTrue(hint.contains("••••wxyz"))
        assertFalse(hint.contains("1234567890"))
    }
}
