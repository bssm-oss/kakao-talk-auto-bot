package com.example.kakaotalkautobot

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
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

        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(sender)
            .setContentText(msg)
            .addAction(action)
            .setAutoCancel(true)
        if (intent.getStringExtra("shape") == "kakao_group") {
            applyKakaoGroupShape(context, builder, room, sender, msg)
        } else {
            builder.setSubText(room)
        }
        manager.notify(id, builder.build())
    }

    /** 실제 카톡 단톡 모양: 방 이름은 알림 본문 어디에도 없고 대화 바로가기에만 있다. */
    private fun applyKakaoGroupShape(
        context: Context,
        builder: NotificationCompat.Builder,
        room: String,
        sender: String,
        msg: String
    ) {
        val person = Person.Builder().setName(sender).build()
        val shortcut = ShortcutInfoCompat.Builder(context, "e2e_$room")
            .setShortLabel(room)
            .setLongLived(true)
            .setPerson(person)
            .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN))
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
        builder
            .setStyle(
                NotificationCompat.MessagingStyle(Person.Builder().setName("나").build())
                    .setGroupConversation(false)
                    .addMessage(msg, System.currentTimeMillis(), person)
            )
            .setShortcutId(shortcut.id)
    }

    private companion object {
        const val CHANNEL = "e2e"
        val counter = AtomicInteger(1000)
    }
}
