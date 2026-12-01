package com.example.kakaotalkautobot

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.Executors

class NotificationListener : NotificationListenerService() {
    companion object {
        private val extractExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "memory-extract").apply { isDaemon = true } }
        private val incomingQueue = SerialQueue("kakao-incoming") {
            Log.e("AutoReply-Listener", "알림 처리 실패", it)
        }
    }

    private val processedNotifications = mutableMapOf<String, Long>()

    internal data class IncomingHandlingPlan(
        val shouldCapture: Boolean,
        val shouldAttemptReply: Boolean,
        val skippedReason: String? = null
    )

    private val debugReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != "com.example.kakaotalkautobot.DEBUG_MSG") return
            val room = intent.getStringExtra("room") ?: "디버그방"
            val msg = intent.getStringExtra("msg") ?: return
            val sender = intent.getStringExtra("sender") ?: "테스터"
            val replier = SessionReplier(this@NotificationListener, room, true)
            incomingQueue.submit { processIncoming(room, msg, sender, room != sender, replier) }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        updateStatus("알림 리스너 연결됨", true)
        val filter = IntentFilter("com.example.kakaotalkautobot.DEBUG_MSG")
        ContextCompat.registerReceiver(this, debugReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        updateStatus("연결 끊김", false)
        try {
            unregisterReceiver(debugReceiver)
        } catch (_: Exception) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        if (sbn.packageName != "com.kakao.talk" && sbn.packageName != packageName && sbn.packageName != "com.android.shell") return
        Log.d("AutoReply-Listener", "callback main=${Looper.myLooper() == Looper.getMainLooper()}")

        val lastTime = processedNotifications[sbn.key] ?: 0L
        if (sbn.postTime <= lastTime) return
        processedNotifications[sbn.key] = sbn.postTime
        if (processedNotifications.size > 200) {
            val iterator = processedNotifications.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }

        try {
            val extras = sbn.notification.extras ?: return
            var msg = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            if (msg.isNullOrBlank()) {
                msg = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            }
            val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            var room = conversationTitle?.trim()
            var sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "알수없음"

            val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (!messages.isNullOrEmpty()) {
                val last = messages.last()
                if (last is Bundle) {
                    val text = last.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                    val senderName = last.getCharSequence("sender")?.toString()
                    if (!text.isNullOrBlank()) msg = text
                    if (!senderName.isNullOrBlank()) sender = senderName
                }
            }
            if (room.isNullOrBlank()) room = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim()
            if (room.isNullOrBlank()) room = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.trim()
            if (room.isNullOrBlank()) room = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
            if (!msg.isNullOrBlank() && room == sender) {
                val idx = msg.indexOf(": ")
                if (idx in 1..40) {
                    val possibleSender = msg.substring(0, idx).trim()
                    val possibleMsg = msg.substring(idx + 2).trim()
                    if (possibleSender.isNotBlank() && possibleMsg.isNotBlank()) {
                        sender = possibleSender
                        msg = possibleMsg
                    }
                }
            }

            if (msg.isNullOrBlank()) return
            if (room.isNullOrBlank()) room = sender
            SessionManager.bindSession(this, room, sbn.notification, sbn.packageName)
            val incomingRoom = room
            val incomingMsg = msg
            val replier = SessionReplier(this, incomingRoom, false)
            incomingQueue.submit { processIncoming(incomingRoom, incomingMsg, sender, incomingRoom != sender, replier) }
        } catch (error: Throwable) {
            Log.e("AutoReply-Listener", "알림 처리 실패", error)
        }
    }

    private fun processIncoming(room: String, msg: String, sender: String, isGroupChat: Boolean, replier: SessionReplier) {
        val startedAt = System.currentTimeMillis()
        try {
            processIncomingInner(room, msg, sender, isGroupChat, replier)
        } finally {
            Log.d("AutoReply-Listener", "processIncoming ${System.currentTimeMillis() - startedAt}ms roomLen=${room.length}")
        }
    }

    private fun processIncomingInner(room: String, msg: String, sender: String, isGroupChat: Boolean, replier: SessionReplier) {
        val roomConfig = BotManager.findRoomConfig(this, room, sender)
        val handlingPlan = incomingHandlingPlan(roomConfig, AppSettings.isAiReplyEnabled(this))
        if (handlingPlan.shouldCapture) {
            AppSettings.ensureRoomTargetExists(this, room, enabled = false)
            RoomStore.recordIncoming(this, room, sender, msg)
            extractMemoryInBackground(room)
        }
        UiLogger.log(
            this,
            "IN",
            "[$room] $sender: $msg",
            roomName = room,
            speaker = sender,
            serverMessage = msg
        )
        if (!handlingPlan.shouldAttemptReply || roomConfig == null) {
            handlingPlan.skippedReason?.let { reason ->
                UiLogger.log(
                    this,
                    "OUT_SKIP",
                    "[$room] $reason",
                    roomName = room,
                    speaker = "시스템",
                    serverMessage = reason,
                    eventReason = reason
                )
            }
            return
        }
        AutoReplyEngine.onIncoming(this, room, msg, sender, isGroupChat, replier, roomConfig)
    }

    private fun extractMemoryInBackground(room: String) {
        val settings = RemoteProvider.load(this)
        if (!settings.usesHive) return
        val files = filesDir
        extractExecutor.execute {
            try {
                val added = MemoryExtractor.run(
                    File(files, MessageLog.DIR_NAME),
                    File(files, MemoryStore.DIR_NAME),
                    File(files, "memory_extract_state.json"),
                    room
                ) { prompt ->
                    HiveClient.complete(HiveClient.DEFAULT_ENDPOINT, settings.hiveApiKey, settings.hiveModel, prompt, 300).text
                }
                if (added > 0) Log.d("AutoReply-Memory", "기억 자동 추가 $added 개")
            } catch (error: Throwable) {
                Log.e("AutoReply-Memory", "기억 추출 실패", error)
            }
        }
    }

    internal fun incomingHandlingPlan(
        roomConfig: AutoReplyConfig?,
        aiReplyEnabled: Boolean
    ): IncomingHandlingPlan {
        val shouldCapture = roomConfig?.captureEnabled ?: true
        val shouldAttemptReply = aiReplyEnabled && roomConfig?.replyEnabled == true
        val skippedReason = when {
            shouldAttemptReply -> null
            !aiReplyEnabled -> "AI 답장 OFF 상태입니다."
            roomConfig == null -> "응답 설정이 없는 방입니다."
            !roomConfig.replyEnabled -> "방별 답장이 OFF 상태입니다."
            else -> "답장 조건을 충족하지 못했습니다."
        }
        return IncomingHandlingPlan(
            shouldCapture = shouldCapture,
            shouldAttemptReply = shouldAttemptReply,
            skippedReason = skippedReason
        )
    }

    private fun updateStatus(msg: String, isConnected: Boolean) {
        StatusStore.save(this, msg, isConnected)
        val intent = Intent("com.example.kakaotalkautobot.STATUS_UPDATE")
        intent.putExtra("status", msg)
        intent.putExtra("connected", isConnected)
        intent.setPackage(packageName)
        sendBroadcast(intent)
    }
}
