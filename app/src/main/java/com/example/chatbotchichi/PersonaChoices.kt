package com.example.kakaotalkautobot

import android.content.Context

data class PersonaChoice(val id: String, val label: String)

object PersonaChoices {
    fun packs(context: Context): List<PersonaPack> {
        val builtins = PersonaRepository.builtins(context)
        return PersonaPacks.BUILTIN_IDS.mapNotNull { builtins[it] }
    }

    fun forDefault(packs: List<PersonaPack>): List<PersonaChoice> =
        listOf(PersonaChoice("", "사용 안 함")) + packs.map { PersonaChoice(it.id, packLabel(it)) }

    fun forRoom(packs: List<PersonaPack>): List<PersonaChoice> =
        listOf(PersonaChoice("", "전역 기본 따름"), PersonaChoice(PersonaResolver.NONE, "사용 안 함")) +
            packs.map { PersonaChoice(it.id, packLabel(it)) }

    fun indexOf(choices: List<PersonaChoice>, id: String): Int =
        choices.indexOfFirst { it.id == id }.coerceAtLeast(0)

    fun roomLabel(roomPersonaId: String, defaultPersonaId: String, packs: Map<String, PersonaPack>): String {
        val room = roomPersonaId.trim()
        if (room == PersonaResolver.NONE) return "페르소나 없음"
        packs[room]?.let { return "페르소나 ${it.displayName}" }
        if (room.isEmpty()) {
            packs[defaultPersonaId.trim()]?.let { return "페르소나 ${it.displayName}(기본)" }
        }
        return "페르소나 없음"
    }

    private fun packLabel(pack: PersonaPack): String =
        if (pack.kind == "character") "${pack.displayName} (비공식 팬 페르소나)" else pack.displayName
}
