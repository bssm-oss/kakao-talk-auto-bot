package com.example.kakaotalkautobot

import android.content.Context

/** OpenAI 형식 원격 엔진. temperature 가 null 이면 요청에 넣지 않는다. */
enum class RemoteEngine(
    val type: String,
    val label: String,
    val endpoint: String,
    val defaultModel: String,
    val temperature: Double?
) {
    NVIDIA("nvidia", "NVIDIA", "https://integrate.api.nvidia.com/v1/chat/completions", "qwen/qwen4-35b-a3b", 0.3),
    HIVE("hive", "Hive", HiveClient.DEFAULT_ENDPOINT, HiveClient.DEFAULT_MODEL, null)
}

/** 원격 공급자 선택 저장소. 키는 RemoteProviderPrefs 에만 두고 백업·기기 이전에서 제외한다. */
object RemoteProvider {
    const val TYPE_LOCAL = "local"
    const val TYPE_HIVE = "hive"
    const val TYPE_NVIDIA = "nvidia"
    const val PREFS_NAME = "RemoteProviderPrefs"
    private const val KEY_TYPE = "type"
    private const val KEY_MODEL = "hive_model"
    private const val KEY_API_KEY = "hive_api_key"
    private const val KEY_NVIDIA_MODEL = "nvidia_model"
    private const val KEY_NVIDIA_API_KEY = "nvidia_api_key"

    data class Settings(
        val type: String = TYPE_LOCAL,
        val hiveModel: String = HiveClient.DEFAULT_MODEL,
        val hiveApiKey: String = "",
        val nvidiaModel: String = RemoteEngine.NVIDIA.defaultModel,
        val nvidiaApiKey: String = ""
    ) {
        val engine: RemoteEngine? get() = RemoteEngine.values().firstOrNull { it.type == type }
        val model: String get() = if (engine == RemoteEngine.NVIDIA) nvidiaModel else hiveModel
        val apiKey: String get() = if (engine == RemoteEngine.NVIDIA) nvidiaApiKey else hiveApiKey
        val usesRemote: Boolean get() = engine != null && apiKey.isNotBlank()
    }

    fun normalizeType(raw: String?): String {
        val value = raw?.trim()?.lowercase()
        return if (value == TYPE_HIVE || value == TYPE_NVIDIA) value else TYPE_LOCAL
    }

    fun maskedKey(key: String): String = when {
        key.isEmpty() -> ""
        key.length <= 4 -> "••••"
        else -> "••••" + key.takeLast(4)
    }

    fun load(context: Context): Settings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return Settings(
            type = normalizeType(prefs.getString(KEY_TYPE, TYPE_LOCAL)),
            hiveModel = prefs.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() } ?: HiveClient.DEFAULT_MODEL,
            hiveApiKey = prefs.getString(KEY_API_KEY, "").orEmpty(),
            nvidiaModel = prefs.getString(KEY_NVIDIA_MODEL, null)?.takeIf { it.isNotBlank() } ?: RemoteEngine.NVIDIA.defaultModel,
            nvidiaApiKey = prefs.getString(KEY_NVIDIA_API_KEY, "").orEmpty()
        )
    }

    fun save(context: Context, settings: Settings) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_TYPE, normalizeType(settings.type))
            .putString(KEY_MODEL, settings.hiveModel.ifBlank { HiveClient.DEFAULT_MODEL })
            .putString(KEY_API_KEY, settings.hiveApiKey)
            .putString(KEY_NVIDIA_MODEL, settings.nvidiaModel.ifBlank { RemoteEngine.NVIDIA.defaultModel })
            .putString(KEY_NVIDIA_API_KEY, settings.nvidiaApiKey)
            .apply()
    }
}
