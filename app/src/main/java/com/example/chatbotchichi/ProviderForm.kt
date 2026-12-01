package com.example.kakaotalkautobot

/** 응답 엔진 화면과 분리한 순수 로직. 키는 요약·힌트에 끝 4자리 외에는 절대 넣지 않는다. */
object ProviderForm {
    val LABELS = listOf("로컬 Gemma 4", "Hive (원격)")

    fun indexOf(settings: RemoteProvider.Settings): Int =
        if (settings.type == RemoteProvider.TYPE_HIVE) 1 else 0

    fun toSettings(
        selectedIndex: Int,
        modelInput: String,
        keyInput: String,
        saved: RemoteProvider.Settings
    ): RemoteProvider.Settings = RemoteProvider.Settings(
        type = if (selectedIndex == 1) RemoteProvider.TYPE_HIVE else RemoteProvider.TYPE_LOCAL,
        hiveModel = modelInput.trim().ifBlank { HiveClient.DEFAULT_MODEL },
        hiveApiKey = keyInput.trim().ifEmpty { saved.hiveApiKey }
    )

    fun summary(settings: RemoteProvider.Settings, localStatus: String): String = when {
        settings.usesHive -> "Hive 원격 · ${settings.hiveModel}"
        settings.type == RemoteProvider.TYPE_HIVE -> "Hive 원격 · 키 없음(로컬 사용 중)"
        else -> localStatus
    }

    fun keyHint(settings: RemoteProvider.Settings): String =
        if (settings.hiveApiKey.isBlank()) "Hive API 키"
        else "Hive API 키 (저장됨 " + RemoteProvider.maskedKey(settings.hiveApiKey) + ", 비워 두면 유지)"
}
