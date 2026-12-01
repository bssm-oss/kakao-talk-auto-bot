package com.example.kakaotalkautobot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import java.io.File

/** debug 전용: 앱이 RemoteInput 으로 보낸 답장을 files/e2e/replies.log 에 "room\treply" 로 남긴다. */
class E2eReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reply = RemoteInput.getResultsFromIntent(intent)?.getCharSequence("reply") ?: return
        val room = intent.getStringExtra("room").orEmpty()
        synchronized(LOCK) {
            val dir = File(context.filesDir, "e2e").apply { mkdirs() }
            File(dir, "replies.log").appendText("$room\t$reply\n")
        }
    }

    private companion object {
        val LOCK = Any()
    }
}
