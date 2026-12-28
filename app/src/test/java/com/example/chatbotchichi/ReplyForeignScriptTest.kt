package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 원격 모델이 «뭐» 를 «啥» 로 쓰는 일이 있다(2026-12-28 실측). 그런 답은 방에 보내지 않는다. */
class ReplyForeignScriptTest {
    private fun best(reply: String, message: String = "오늘 저녁 뭐 먹을래?") =
        ReplyQualityEvaluator.selectBest(
            listOf(
                ReplyQualityEvaluator.evaluate(
                    source = "nvidia", raw = reply, reply = reply,
                    config = AutoReplyConfig(name = "방", roomPattern = "방"),
                    message = message, history = emptyList()
                )
            )
        )?.reply

    @Test
    fun repliesWithChineseOrJapaneseAreNeverSelected() {
        listOf("啥还没想好", "啥에서 먹는데", "うん 좋아", "カレー 먹자").forEach { assertNull(it, best(it)) }
    }

    @Test
    fun koreanRepliesStillPass() {
        listOf("ㅇㅋ 어디", "라면", "ok 갈게", "ㅋㅋㅋ 헐").forEach { assertEquals(it, best(it)) }
    }

    @Test
    fun hanCharactersAreAllowedWhenTheIncomingMessageUsesThem() {
        assertEquals("大 는 큰 대", best("大 는 큰 대", message = "大 이거 뭐라고 읽어?"))
    }
}
