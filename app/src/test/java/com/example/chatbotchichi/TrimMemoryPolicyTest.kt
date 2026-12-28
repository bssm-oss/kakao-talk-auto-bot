package com.example.kakaotalkautobot

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 메모리가 모자랄 때만 로컬 모델을 내린다. 화면을 나갔다는 신호(UI_HIDDEN=20)로는 내리지 않는다. */
class TrimMemoryPolicyTest {
    @Test
    fun freesOnlyUnderPressure() {
        listOf(15, 40, 60, 80).forEach { assertTrue("$it", shouldFreeLocalModel(it)) }
        listOf(5, 10, 20).forEach { assertFalse("$it", shouldFreeLocalModel(it)) }
    }
}
