package com.example.kakaotalkautobot

import android.content.Context

object PersonaRepository {
    @Volatile
    private var cache: Map<String, PersonaPack>? = null

    fun builtins(context: Context): Map<String, PersonaPack> =
        cache ?: synchronized(this) {
            cache ?: PersonaPacks.loadBuiltins { path ->
                runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()
            }.associateBy { it.id }.also { cache = it }
        }
}
