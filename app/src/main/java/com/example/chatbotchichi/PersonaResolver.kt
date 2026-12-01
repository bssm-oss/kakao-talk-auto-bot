package com.example.kakaotalkautobot

object PersonaResolver {
    const val NONE = "none"
    const val PERSONA_TEXT_LIMIT = 360

    fun effectivePersonaId(roomPersonaId: String, defaultPersonaId: String): String {
        val room = roomPersonaId.trim()
        if (room == NONE) return ""
        return room.ifEmpty { defaultPersonaId.trim() }
    }

    fun resolvePack(id: String, packs: Map<String, PersonaPack>): PersonaPack? =
        if (id.isBlank()) null else packs[id]

    fun personaText(
        displayName: String,
        pack: PersonaPack?,
        fallbackPersona: String,
        autoHint: String?,
        toneGuide: String
    ): String {
        val nameLine = "사용자 이름: ${displayName.ifBlank { "나" }}"
        val toneLine = "말투 지침: $toneGuide"
        if (pack == null) {
            return buildString {
                append(nameLine).append("\n")
                append("기본 페르소나: ").append(fallbackPersona).append("\n")
                autoHint?.let { append("자동 페르소나 힌트: ").append(it).append("\n") }
                append(toneLine)
            }
        }
        val budget = PERSONA_TEXT_LIMIT - nameLine.length - toneLine.length - 2
        val block = PersonaPacks.toPromptBlock(pack, maxChars = budget, maxExamples = 2)
        return "$nameLine\n$block\n$toneLine"
    }

    fun examplesText(userExamples: String, pack: PersonaPack?): String {
        if (userExamples.isNotBlank()) return userExamples
        return pack?.examples?.joinToString("\n") { "${it.situation} → ${it.reply}" }.orEmpty()
    }
}
