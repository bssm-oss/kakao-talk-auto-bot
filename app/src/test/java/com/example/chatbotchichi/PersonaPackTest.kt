package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class PersonaPackTest {
    private val assetRoot = File("src/main/assets")

    private fun readAsset(path: String): String? {
        val file = File(assetRoot, path)
        return if (file.exists()) file.readText() else null
    }

    private fun sample() = PersonaPack(
        id = "sample-pack",
        displayName = "샘플",
        kind = "character",
        oneLiner = "짧게 말하는 샘플",
        personality = "느긋함",
        speechRules = listOf("반말", "짧게", "물음표 적게"),
        examples = listOf(
            PersonaExample("뭐 해?", "그냥 있어"),
            PersonaExample("밥 먹자", "ㅇㅋ 어디"),
            PersonaExample("늦어", "천천히 와")
        ),
        forbidden = listOf("개인정보 묻기"),
        sources = listOf(PersonaSource("설명", "https://example.com")),
        notice = "비공식 팬 제작"
    )

    @Test
    fun parse_roundTripsAllFields() {
        val pack = sample()
        val reparsed = PersonaPacks.parse(PersonaPacks.toJson(pack))
        assertEquals(pack, reparsed)
    }

    @Test
    fun parse_rejectsMissingIdOrName() {
        for (json in listOf(
            """{"displayName":"a","kind":"self"}""",
            """{"id":"abc","kind":"self"}""",
            """{"id":"abc","displayName":" ","kind":"self"}"""
        )) {
            try {
                PersonaPacks.parse(json)
                fail("should reject: $json")
            } catch (expected: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun parse_rejectsBadIdAndUnknownKind() {
        for (json in listOf(
            """{"id":"Bad Id","displayName":"a","kind":"self"}""",
            """{"id":"ok-id","displayName":"a","kind":"robot"}"""
        )) {
            try {
                PersonaPacks.parse(json)
                fail("should reject: $json")
            } catch (expected: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun parse_rejectsMalformedJson() {
        try {
            PersonaPacks.parse("{not json")
            fail("should reject malformed json")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test
    fun builtins_loadAllThreeInOrder() {
        val packs = PersonaPacks.loadBuiltins(::readAsset)
        assertEquals(listOf("heo-dongun", "nozomi", "hikari"), packs.map { it.id })
        assertEquals(PersonaPacks.BUILTIN_IDS, packs.map { it.id })
        assertEquals("self", packs[0].kind)
        assertEquals("character", packs[1].kind)
        assertEquals("character", packs[2].kind)
    }

    @Test
    fun builtins_skipMissingOrInvalidFiles() {
        val packs = PersonaPacks.loadBuiltins { path ->
            when {
                path.endsWith("nozomi.json") -> null
                path.endsWith("hikari.json") -> "{broken"
                else -> readAsset(path)
            }
        }
        assertEquals(listOf("heo-dongun"), packs.map { it.id })
    }

    @Test
    fun builtins_meetContentRules() {
        for (pack in PersonaPacks.loadBuiltins(::readAsset)) {
            assertTrue("${pack.id} name", pack.displayName.isNotBlank())
            assertTrue("${pack.id} oneLiner", pack.oneLiner.isNotBlank())
            assertTrue("${pack.id} personality", pack.personality.isNotBlank())
            assertTrue("${pack.id} speechRules >= 3", pack.speechRules.size >= 3)
            assertTrue("${pack.id} examples 3..5", pack.examples.size in 3..5)
            assertTrue("${pack.id} forbidden", pack.forbidden.isNotEmpty())
            for (example in pack.examples) {
                assertTrue("${pack.id} example situation", example.situation.isNotBlank())
                assertTrue("${pack.id} example reply", example.reply.isNotBlank())
                assertTrue("${pack.id} reply <= 60 chars: ${example.reply}", example.reply.length <= 60)
            }
            if (pack.kind == "character") {
                assertTrue("${pack.id} notice says unofficial", pack.notice.contains("비공식"))
                assertTrue("${pack.id} has source url", pack.sources.any { it.url.startsWith("https://") })
            }
        }
    }

    @Test
    fun builtins_keepEachVoice() {
        val packs = PersonaPacks.loadBuiltins(::readAsset).associateBy { it.id }
        val heo = packs.getValue("heo-dongun")
        val medianLength = heo.examples.map { it.reply.length }.sorted()[heo.examples.size / 2]
        assertTrue("허동운 replies are short (median $medianLength)", medianLength <= 12)

        val hikari = packs.getValue("hikari")
        assertTrue("히카리 drawls with '-'", hikari.examples.count { it.reply.contains("-") } >= 3)
        assertTrue("히카리 calls herself 히카리", hikari.examples.any { it.reply.contains("히카리") })

        val nozomi = packs.getValue("nozomi")
        assertTrue("노조미 laughs 파햐햐", nozomi.examples.any { it.reply.contains("파햐햐") })
    }

    @Test
    fun promptBlock_includesCoreFieldsWithinBudget() {
        val block = PersonaPacks.toPromptBlock(sample(), maxChars = 400, maxExamples = 2)
        assertTrue(block.length <= 400)
        assertTrue(block.contains("샘플"))
        assertTrue(block.contains("반말"))
        assertTrue(block.contains("그냥 있어"))
        assertTrue(block.contains("ㅇㅋ 어디"))
        assertFalse("third example cut by maxExamples", block.contains("천천히 와"))
        assertTrue(block.contains("개인정보 묻기"))
    }

    @Test
    fun promptBlock_neverExceedsTinyBudget() {
        val block = PersonaPacks.toPromptBlock(sample(), maxChars = 40, maxExamples = 5)
        assertTrue("len=${block.length}", block.length <= 40)
        assertTrue(block.contains("샘플"))
    }
}
