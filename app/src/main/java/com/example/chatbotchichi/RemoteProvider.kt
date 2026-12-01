package com.example.kakaotalkautobot

import android.content.Context

/** 원격 공급자 선택 저장소. 키는 RemoteProviderPrefs 에만 두고 백업·기기 이전에서 제외한다. */
object RemoteProvider {
    const val TYPE_LOCAL = "local"
    const val TYPE_HIVE = "hive"
    const val PREFS_NAME = "RemoteProviderPrefs"
    private const val KEY_TYPE = "type"
    private const val KEY_MODEL = "hive_model"
    private const val KEY_API_KEY = "hive_api_key"

    data class Settings(
        val type: String = TYPE_LOCAL,
        val hiveModel: String = HiveClient.DEFAULT_MODEL,
        val hiveApiKey: String = ""
    ) {
        val usesHive: Boolean get() = type == TYPE_HIVE && hiveApiKey.isNotBlank()
    }

    fun normalizeType(raw: String?): String =
        if (raw?.trim()?.lowercase() == TYPE_HIVE) TYPE_HIVE else TYPE_LOCAL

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
            hiveApiKey = prefs.getString(KEY_API_KEY, "").orEmpty()
        )
    }

    fun save(context: Context, settings: Settings) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_TYPE, normalizeType(settings.type))
            .putString(KEY_MODEL, settings.hiveModel.ifBlank { HiveClient.DEFAULT_MODEL })
            .putString(KEY_API_KEY, settings.hiveApiKey)
            .apply()
    }
}
