package com.example.kakaotalkautobot

import android.app.Application
import android.content.ComponentCallbacks2

/** 메모리가 모자랄 때(RUNNING_CRITICAL, BACKGROUND 이상)만 내린다. UI_HIDDEN 은 화면을 나갔다는 뜻일 뿐이다. */
internal fun shouldFreeLocalModel(level: Int): Boolean =
    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND

class KakaoTalkAutoBotApplication : Application() {
    override fun onCreate() {
        AppSettings.applySavedThemeMode(this)
        super.onCreate()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // free() 는 생성 중이면 lock 을 기다리므로 메인 스레드에서 부르지 않는다.
        if (shouldFreeLocalModel(level) && LlmEngine.isLoaded) Thread { LlmEngine.free() }.start()
    }
}
