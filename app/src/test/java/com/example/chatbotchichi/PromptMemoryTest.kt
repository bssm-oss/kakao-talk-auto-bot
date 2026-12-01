package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PromptMemoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val config = AutoReplyJson.defaultConfig("동아리방").copy(
        persona = "페르소나 본문",
        roomMemory = "방 메모 본문"
    )
    private val history = listOf(RoomHistoryMessage("민수", "어제 뭐 했어", true, 1L))

    @Test
    fun emptyMemoryKeepsPromptExactlyAsBefore() {
        val before = AiProviderClient.buildPrompt(config, "동아리방", "민수", "안녕", history, "")
        val after = AiProviderClient.buildPrompt(config, "동아리방", "민수", "안녕", history, "", memoryBlock = "")
        assertEquals(before, after)
        assertFalse("no standalone memory header", after.lines().any { it == "기억:" })
    }

    @Test
    fun memoryGoesAfterPersonaAndBeforeRoomMemo() {
        val prompt = AiProviderClient.buildPrompt(
            config, "동아리방", "민수", "고양이 이름 기억나?", history, "",
            memoryBlock = "기억:\n- 민수: 고양이 이름은 나비"
        )
        val persona = prompt.indexOf("페르소나 본문")
        val memory = prompt.indexOf("고양이 이름은 나비")
        val roomMemo = prompt.indexOf("방 메모 본문")
        assertTrue(persona in 0 until memory)
        assertTrue(memory < roomMemo)
    }

    @Test
    fun memoryIsCutToBudget() {
        val longBlock = "기억:\n" + (1..200).joinToString("\n") { "- 사실 $it" }
        val prompt = AiProviderClient.buildPrompt(config, "동아리방", "민수", "안녕", history, "", memoryBlock = longBlock)
        val start = prompt.indexOf("\n기억:\n") + 1
        val end = prompt.indexOf("방 메모/기억:")
        assertTrue("memory section length=${end - start}", end - start <= AiProviderClient.PRIMARY_MEMORY_LIMIT + 1)
    }

    @Test
    fun budgetIsLargerForHive() {
        assertEquals(AiProviderClient.PRIMARY_MEMORY_LIMIT, AiProviderClient.memoryBudget(usesHive = false))
        assertTrue(AiProviderClient.memoryBudget(usesHive = true) > AiProviderClient.memoryBudget(usesHive = false))
    }

    @Test
    fun memoryBlockForUsesOnlyThisRoomAndSpeaker() {
        val dir = tmp.newFolder()
        MemoryStore.add(dir, MemoryScope.PERSON, room = "동아리방", person = "민수", text = "고양이 이름은 나비", source = "user", now = 1)
        MemoryStore.add(dir, MemoryScope.PERSON, room = "다른방", person = "민수", text = "다른 방 비밀", source = "user", now = 2)
        val block = AiProviderClient.memoryBlockFor(dir, room = "동아리방", sender = "민수", usesHive = false)
        assertTrue(block.contains("나비"))
        assertFalse(block.contains("다른 방 비밀"))
        assertEquals("", AiProviderClient.memoryBlockFor(tmp.newFolder(), room = "동아리방", sender = "민수", usesHive = false))
    }
}
