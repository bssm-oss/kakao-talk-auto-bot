package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 기능을 하나씩 본 단위 테스트와 달리, 답장 한 번이 지나가는 경로를 처음부터 끝까지 JVM 에서 따라간다.
 * 페르소나 팩 → 방 설정 → 메시지 기록 → 기억(전체·방·사람) → Hive 로 보내는 프롬프트 → 품질 게이트 → 답.
 * Android Context 가 필요한 부분(파일 위치·설정 읽기)만 빼고 실제 코드를 그대로 쓴다. Hive 는 가짜 함수로 바꾼다.
 */
class ReplyPipelineTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val packs = PersonaPacks.loadBuiltins { path ->
        File("src/main/assets", path).takeIf { it.exists() }?.readText()
    }.associateBy { it.id }
    private val hive = RemoteProvider.Settings(type = RemoteProvider.TYPE_HIVE, hiveModel = "m", hiveApiKey = "k")

    private class Dirs(val log: File, val memory: File, val state: File)

    private fun dirs() = Dirs(tmp.newFolder("room_log"), tmp.newFolder("memory"), File(tmp.root, "memory_extract_state.json"))

    private fun roomConfig(room: String, personaId: String, defaultPersonaId: String = ""): AutoReplyConfig {
        val base = AutoReplyJson.defaultConfig(room).copy(personaId = personaId)
        val pack = PersonaResolver.resolvePack(PersonaResolver.effectivePersonaId(base.personaId, defaultPersonaId), packs)
        val persona = PersonaResolver.personaText("허동운", pack, "친절하고 짧게 답한다", null, "짧게 답해라.")
        return base.copy(persona = persona)
    }

    private fun history(d: Dirs, room: String) = MessageLog.read(d.log, room, 40)
        .map { RoomHistoryMessage(it.sender, it.text, it.incoming, it.timestamp) }

    /** generate() 의 Hive 경로와 같은 순서로 프롬프트를 만들고 가짜 Hive 를 부른다. 보낸 프롬프트와 고른 답을 돌려준다. */
    private fun replyOnce(d: Dirs, config: AutoReplyConfig, room: String, sender: String, message: String, hiveAnswer: (String) -> HiveClient.Result): Pair<String, String?> {
        MessageLog.append(d.log, LoggedMessage(room, sender, message, true, System.nanoTime()))
        val hist = history(d, room)
        val memoryBlock = AiProviderClient.memoryBlockFor(d.memory, room, sender, usesHive = true)
        val prompt = AiProviderClient.buildPrompt(config, room, sender, message, hist, "", memoryBlock, AiProviderClient.HIVE_MEMORY_LIMIT)
        var sent = ""
        val (candidates, _) = AiProviderClient.generateRemoteCandidates(prompt, config, message, hist, hive) { _, _, p, _ ->
            sent = p
            hiveAnswer(p)
        }
        return sent to ReplyQualityEvaluator.selectBest(candidates)?.reply
    }

    @Test
    fun p1_promptCarriesPersonaThisRoomMemoryAndHistoryOnly() {
        val d = dirs()
        MemoryStore.add(d.memory, MemoryScope.GLOBAL, text = "나는 개발 동아리 회장", source = "user", now = 1)
        MemoryStore.add(d.memory, MemoryScope.ROOM, room = "동아리방", text = "회의는 목요일 저녁", source = "user", now = 2)
        MemoryStore.add(d.memory, MemoryScope.PERSON, room = "동아리방", person = "민수", text = "고양이 이름은 나비", source = "user", now = 3)
        MemoryStore.add(d.memory, MemoryScope.PERSON, room = "동아리방", person = "지우", text = "지우는 시험 기간", source = "user", now = 4)
        MemoryStore.add(d.memory, MemoryScope.PERSON, room = "가족방", person = "민수", text = "가족방 민수는 동생", source = "user", now = 5)
        MemoryStore.add(d.memory, MemoryScope.ROOM, room = "가족방", text = "가족방 비밀", source = "user", now = 6)
        MessageLog.append(d.log, LoggedMessage("동아리방", "지우", "다들 내일 와?", true, 1))
        MessageLog.append(d.log, LoggedMessage("가족방", "엄마", "저녁 먹어", true, 2))

        val (prompt, reply) = replyOnce(d, roomConfig("동아리방", "hikari"), "동아리방", "민수", "우리 고양이 이름 기억나?") {
            HiveClient.Result(text = "나비 아니었어-")
        }

        assertTrue("persona pack", prompt.contains("히카리"))
        assertTrue("global memory", prompt.contains("나는 개발 동아리 회장"))
        assertTrue("room memory", prompt.contains("회의는 목요일 저녁"))
        assertTrue("speaker memory", prompt.contains("고양이 이름은 나비"))
        assertTrue("room history", prompt.contains("다들 내일 와?"))
        assertFalse("other speaker in same room", prompt.contains("지우는 시험 기간"))
        assertFalse("other room person", prompt.contains("가족방 민수는 동생"))
        assertFalse("other room memory", prompt.contains("가족방 비밀"))
        assertFalse("other room history", prompt.contains("저녁 먹어"))
        assertEquals("나비 아니었어-", reply)
    }

    @Test
    fun p2_conversationGrowsMemoryThatTheNextReplyUses() {
        val d = dirs()
        val room = "스터디방"
        for (i in 1..MemoryExtractor.TRIGGER_COUNT) {
            MessageLog.append(d.log, LoggedMessage(room, if (i % 2 == 0) "지우" else "민수", "대화 $i", true, i.toLong()))
        }
        val added = MemoryExtractor.run(d.log, d.memory, d.state, room) { prompt ->
            assertTrue(prompt.contains("지우: 대화 2"))
            "ROOM: 스터디는 목요일 8시\nPERSON 지우: 커피 알레르기가 있다\nPERSON 모르는사람: 지어낸 사실"
        }
        assertEquals(2, added)

        val (promptForJiwoo, _) = replyOnce(d, roomConfig(room, "heo-dongun"), room, "지우", "카페 갈래?") { HiveClient.Result(text = "카페는 빼자") }
        assertTrue(promptForJiwoo.contains("스터디는 목요일 8시"))
        assertTrue(promptForJiwoo.contains("커피 알레르기가 있다"))
        assertFalse(promptForJiwoo.contains("지어낸 사실"))

        val (promptForMinsu, _) = replyOnce(d, roomConfig(room, "heo-dongun"), room, "민수", "카페 갈래?") { HiveClient.Result(text = "ㅇㅋ") }
        assertTrue(promptForMinsu.contains("스터디는 목요일 8시"))
        assertFalse("jiwoo's fact only when jiwoo speaks", promptForMinsu.contains("커피 알레르기가 있다"))
    }

    @Test
    fun p3_personaChoiceChangesOnlyThePersonaBlock() {
        val d = dirs()
        val (withNozomi, _) = replyOnce(d, roomConfig("방", "nozomi"), "방", "민수", "뭐 해?") { HiveClient.Result(text = "시간표 보는 중~") }
        val (withNone, _) = replyOnce(d, roomConfig("방", PersonaResolver.NONE, defaultPersonaId = "hikari"), "방", "민수", "뭐 해?") { HiveClient.Result(text = "그냥") }
        val (withDefault, _) = replyOnce(d, roomConfig("방", "", defaultPersonaId = "hikari"), "방", "민수", "뭐 해?") { HiveClient.Result(text = "그냥") }
        assertTrue(withNozomi.contains("노조미"))
        assertTrue(withNone.contains("친절하고 짧게 답한다"))
        assertFalse(withNone.contains("히카리"))
        assertTrue(withDefault.contains("히카리"))
    }

    @Test
    fun p4_hiveFailureGivesNoReplyAndAReason() {
        val d = dirs()
        val config = roomConfig("방", "heo-dongun")
        MessageLog.append(d.log, LoggedMessage("방", "민수", "안녕", true, 1))
        val hist = history(d, "방")
        val prompt = AiProviderClient.buildPrompt(config, "방", "민수", "안녕", hist, "")
        val (candidates, error) = AiProviderClient.generateRemoteCandidates(prompt, config, "안녕", hist, hive) { _, _, _, _ ->
            HiveClient.Result(error = "timeout")
        }
        assertEquals("timeout", error)
        assertNull(ReplyQualityEvaluator.selectBest(candidates))
    }

    @Test
    fun p5_builtinPacksAllLoadForThePipeline() {
        assertEquals(setOf("heo-dongun", "nozomi", "hikari"), packs.keys)
        for (pack in packs.values) {
            val text = PersonaResolver.personaText("허동운", pack, "x", null, "짧게.")
            assertNotNull(text)
            assertTrue("${pack.id} fits", text.length <= PersonaResolver.PERSONA_TEXT_LIMIT)
        }
    }
}
