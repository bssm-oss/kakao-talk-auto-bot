package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Test

class PersonaChoicesTest {
    private val packs = listOf(
        PersonaPack(id = "heo-dongun", displayName = "허동운", kind = "self"),
        PersonaPack(id = "nozomi", displayName = "노조미", kind = "character"),
        PersonaPack(id = "hikari", displayName = "히카리", kind = "character")
    )

    @Test
    fun defaultChoices_startWithNoPackThenPacksInOrder() {
        val choices = PersonaChoices.forDefault(packs)
        assertEquals(listOf("", "heo-dongun", "nozomi", "hikari"), choices.map { it.id })
        assertEquals(listOf("사용 안 함", "허동운", "노조미 (비공식 팬 페르소나)", "히카리 (비공식 팬 페르소나)"), choices.map { it.label })
    }

    @Test
    fun roomChoices_followDefaultThenNoneThenPacks() {
        val choices = PersonaChoices.forRoom(packs)
        assertEquals(listOf("", PersonaResolver.NONE, "heo-dongun", "nozomi", "hikari"), choices.map { it.id })
        assertEquals("전역 기본 따름", choices[0].label)
        assertEquals("사용 안 함", choices[1].label)
    }

    @Test
    fun indexOf_findsSavedIdOrFallsBackToFirst() {
        val choices = PersonaChoices.forRoom(packs)
        assertEquals(4, PersonaChoices.indexOf(choices, "hikari"))
        assertEquals(1, PersonaChoices.indexOf(choices, "none"))
        assertEquals(0, PersonaChoices.indexOf(choices, "deleted-pack"))
        assertEquals(0, PersonaChoices.indexOf(choices, ""))
    }

    @Test
    fun roomLabel_explainsWhatTheRoomUses() {
        val byId = packs.associateBy { it.id }
        assertEquals("페르소나 히카리", PersonaChoices.roomLabel(roomPersonaId = "hikari", defaultPersonaId = "", packs = byId))
        assertEquals("페르소나 허동운(기본)", PersonaChoices.roomLabel(roomPersonaId = "", defaultPersonaId = "heo-dongun", packs = byId))
        assertEquals("페르소나 없음", PersonaChoices.roomLabel(roomPersonaId = "none", defaultPersonaId = "heo-dongun", packs = byId))
        assertEquals("페르소나 없음", PersonaChoices.roomLabel(roomPersonaId = "", defaultPersonaId = "", packs = byId))
    }
}
