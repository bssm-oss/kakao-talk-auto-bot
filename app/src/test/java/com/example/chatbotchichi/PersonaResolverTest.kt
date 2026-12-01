package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaResolverTest {
    private val nozomi = PersonaPack(
        id = "nozomi",
        displayName = "노조미",
        kind = "character",
        oneLiner = "재밌어 보이면 일단 달려가는 철도원",
        personality = "장난스럽지만 배려심 있음",
        speechRules = listOf("반말", "웃음은 파햐햐", "물결은 한 번까지"),
        examples = listOf(
            PersonaExample("뭐 해?", "시간표 보는 중~ 파햐햐"),
            PersonaExample("늦어", "괜찮아 괜찮아!"),
            PersonaExample("고마워", "다음엔 네가 쏘는 걸로~")
        ),
        forbidden = listOf("개인정보 묻기"),
        notice = "비공식 팬 페르소나"
    )
    private val packs = mapOf("nozomi" to nozomi)

    @Test
    fun effectivePersonaId_roomWinsOverDefault() {
        assertEquals("nozomi", PersonaResolver.effectivePersonaId(roomPersonaId = "nozomi", defaultPersonaId = "hikari"))
        assertEquals("hikari", PersonaResolver.effectivePersonaId(roomPersonaId = "", defaultPersonaId = "hikari"))
        assertEquals("hikari", PersonaResolver.effectivePersonaId(roomPersonaId = "  ", defaultPersonaId = " hikari "))
    }

    @Test
    fun effectivePersonaId_noneMeansNoPackEvenWithDefault() {
        assertEquals("", PersonaResolver.effectivePersonaId(roomPersonaId = PersonaResolver.NONE, defaultPersonaId = "hikari"))
        assertEquals("", PersonaResolver.effectivePersonaId(roomPersonaId = "", defaultPersonaId = ""))
    }

    @Test
    fun resolvePack_returnsNullForUnknownOrBlankId() {
        assertEquals(nozomi, PersonaResolver.resolvePack("nozomi", packs))
        assertNull(PersonaResolver.resolvePack("unknown", packs))
        assertNull(PersonaResolver.resolvePack("", packs))
    }

    @Test
    fun personaText_withPackUsesPackBlockAndUserName() {
        val text = PersonaResolver.personaText(
            displayName = "허동운",
            pack = nozomi,
            fallbackPersona = "친절하고 짧게 답한다",
            autoHint = "자주 ㅋㅋ 를 쓴다",
            toneGuide = "짧게 답해라."
        )
        assertTrue(text.contains("허동운"))
        assertTrue(text.contains("노조미"))
        assertTrue(text.contains("파햐햐"))
        assertFalse("fallback persona replaced by pack", text.contains("친절하고 짧게 답한다"))
        assertFalse("auto hint is about the user's own voice, not the pack", text.contains("자주 ㅋㅋ 를 쓴다"))
        assertTrue(text.contains("짧게 답해라."))
        assertTrue("fits primary persona budget", text.length <= PersonaResolver.PERSONA_TEXT_LIMIT)
    }

    @Test
    fun personaText_withoutPackKeepsLegacyShape() {
        val text = PersonaResolver.personaText(
            displayName = "",
            pack = null,
            fallbackPersona = "친절하고 짧게 답한다",
            autoHint = "자주 ㅋㅋ 를 쓴다",
            toneGuide = "짧게 답해라."
        )
        assertEquals(
            "사용자 이름: 나\n기본 페르소나: 친절하고 짧게 답한다\n자동 페르소나 힌트: 자주 ㅋㅋ 를 쓴다\n말투 지침: 짧게 답해라.",
            text
        )
    }

    @Test
    fun personaText_withoutPackAndHintOmitsHintLine() {
        val text = PersonaResolver.personaText("민수", null, "기본", null, "짧게.")
        assertEquals("사용자 이름: 민수\n기본 페르소나: 기본\n말투 지침: 짧게.", text)
    }

    @Test
    fun examplesText_userExamplesWin() {
        assertEquals("내가 쓴 예시", PersonaResolver.examplesText(userExamples = "내가 쓴 예시", pack = nozomi))
    }

    @Test
    fun examplesText_fallsBackToPackExamples() {
        val text = PersonaResolver.examplesText(userExamples = "  ", pack = nozomi)
        assertEquals(
            "뭐 해? → 시간표 보는 중~ 파햐햐\n늦어 → 괜찮아 괜찮아!\n고마워 → 다음엔 네가 쏘는 걸로~",
            text
        )
        assertEquals("", PersonaResolver.examplesText(userExamples = "", pack = null))
    }

    @Test
    fun autoReplyJson_roundTripsPersonaIdAndDefaultsToBlank() {
        val config = AutoReplyJson.defaultConfig("방").copy(personaId = "hikari")
        assertEquals("hikari", AutoReplyJson.parse(AutoReplyJson.toJson(config), "방").personaId)
        assertEquals("", AutoReplyJson.parse("""{"name":"옛 방"}""", "옛 방").personaId)
    }
}
