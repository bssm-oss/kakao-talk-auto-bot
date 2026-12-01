package com.example.kakaotalkautobot

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import java.util.concurrent.atomic.AtomicInteger

/** debug 전용: 답장 버튼이 달린 가짜 카카오톡 알림을 앱 자신의 패키지로 띄운다. */
class E2eNotifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val room = intent.getStringExtra("room").orEmpty()
        val sender = intent.getStringExtra("sender").orEmpty()
        val msg = intent.getStringExtra("msg").orEmpty()
        if (room.isBlank() || sender.isBlank() || msg.isBlank()) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "e2e", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val id = counter.incrementAndGet()
        val replyIntent = Intent(context, E2eReplyReceiver::class.java).putExtra("room", room)
        val pending = PendingIntent.getBroadcast(
            context,
            id,
            replyIntent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val action = NotificationCompat.Action.Builder(
            R.drawable.ic_launcher_foreground,
            "답장",
            pending
        ).addRemoteInput(RemoteInput.Builder("reply").setLabel("답장").build()).build()

        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(sender)
            .setContentText(msg)
            .setSubText(room)
            .addAction(action)
            .setAutoCancel(true)
            .build()
        manager.notify(id, notification)
    }

    private companion object {
        const val CHANNEL = "e2e"
        val counter = AtomicInteger(1000)
    }
}
