package com.example.kakaotalkautobot

/** 응답 엔진 화면과 분리한 순수 로직. 키는 요약·힌트에 끝 4자리 외에는 절대 넣지 않는다. */
object ProviderForm {
    val LABELS = listOf("로컬 Gemma 4", "NVIDIA (원격)", "Hive (원격)")
    private const val NVIDIA_NOTICE = "NVIDIA 무료 체험 API 는 약관상 시험·평가용입니다. 개인정보가 든 대화는 보내지 마세요."

    fun engineAt(index: Int): RemoteEngine? = when (index) {
        1 -> RemoteEngine.NVIDIA
        2 -> RemoteEngine.HIVE
        else -> null
    }

    fun indexOf(settings: RemoteProvider.Settings): Int = when (settings.engine) {
        RemoteEngine.NVIDIA -> 1
        RemoteEngine.HIVE -> 2
        null -> 0
    }

    fun toSettings(
        selectedIndex: Int,
        modelInput: String,
        keyInput: String,
        saved: RemoteProvider.Settings
    ): RemoteProvider.Settings {
        val engine = engineAt(selectedIndex) ?: return saved.copy(type = RemoteProvider.TYPE_LOCAL)
        val model = modelInput.trim().ifBlank { engine.defaultModel }
        val key = keyInput.trim()
        return when (engine) {
            RemoteEngine.NVIDIA -> saved.copy(
                type = RemoteProvider.TYPE_NVIDIA,
                nvidiaModel = model,
                nvidiaApiKey = key.ifEmpty { saved.nvidiaApiKey }
            )
            RemoteEngine.HIVE -> saved.copy(
                type = RemoteProvider.TYPE_HIVE,
                hiveModel = model,
                hiveApiKey = key.ifEmpty { saved.hiveApiKey }
            )
        }
    }

    fun summary(settings: RemoteProvider.Settings, localStatus: String): String {
        val engine = settings.engine ?: return localStatus
        return if (settings.usesRemote) "${engine.label} 원격 · ${settings.model}"
        else "${engine.label} 원격 · 키 없음(로컬 사용 중)"
    }

    fun notice(engine: RemoteEngine): String = if (engine == RemoteEngine.NVIDIA) NVIDIA_NOTICE else ""

    fun keyHint(engine: RemoteEngine, settings: RemoteProvider.Settings): String {
        val key = if (engine == RemoteEngine.NVIDIA) settings.nvidiaApiKey else settings.hiveApiKey
        return if (key.isBlank()) "${engine.label} API 키"
        else "${engine.label} API 키 (저장됨 " + RemoteProvider.maskedKey(key) + ", 비워 두면 유지)"
    }
}
