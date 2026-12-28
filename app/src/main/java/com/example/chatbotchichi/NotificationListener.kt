package com.example.kakaotalkautobot

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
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
        // 카톡의 묶음 요약 알림(제목 없음, "새 메시지" 류 본문)은 메시지가 아니다. 그대로 두면 '알수없음' 방이 생긴다.
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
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
            val fields = readFields(sbn, extras)
            val parsed = KakaoNotificationParser.parse(fields)
            if (BuildConfig.DEBUG && sbn.packageName == "com.kakao.talk") {
                KakaoNotificationDiag.line(sbn, extras, fields, parsed?.room)?.let { line ->
                    val dir = filesDir
                    incomingQueue.submit { KakaoNotificationDiag.append(dir, line) }
                }
            }

            if (parsed == null) return
            val (room, sender, msg, isGroup) = parsed
            SessionManager.bindSession(this, room, sbn.notification, sbn.packageName)
            val replier = SessionReplier(this, room, false)
            incomingQueue.submit { processIncoming(room, msg, sender, isGroup, replier) }
        } catch (error: Throwable) {
            Log.e("AutoReply-Listener", "알림 처리 실패", error)
        }
    }

    @Suppress("DEPRECATION")
    private fun readFields(sbn: StatusBarNotification, extras: Bundle): KakaoNotificationFields {
        fun string(key: String) = extras.getCharSequence(key)?.toString()
        val last = extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? Bundle
        return KakaoNotificationFields(
            title = string(Notification.EXTRA_TITLE),
            text = string(Notification.EXTRA_TEXT),
            bigText = string(Notification.EXTRA_BIG_TEXT),
            conversationTitle = string(Notification.EXTRA_CONVERSATION_TITLE),
            hiddenConversationTitle = string("android.hiddenConversationTitle"),
            subText = string(Notification.EXTRA_SUB_TEXT),
            summaryText = string(Notification.EXTRA_SUMMARY_TEXT),
            isGroupConversation = if (extras.containsKey(Notification.EXTRA_IS_GROUP_CONVERSATION)) {
                extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)
            } else {
                null
            },
            lastMessageSender = last?.getCharSequence("sender")?.toString(),
            lastMessageText = last?.getCharSequence("text")?.toString(),
            shortcutLabel = conversationShortcutLabel(sbn.key)
        )
    }

    /** 대화 바로가기의 이름(API 31+). 읽지 못하면 null. */
    private fun conversationShortcutLabel(key: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return try {
            val ranking = Ranking()
            if (currentRanking?.getRanking(key, ranking) == true) {
                ranking.conversationShortcutInfo?.shortLabel?.toString()
            } else {
                null
            }
        } catch (_: Exception) {
            null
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
        if (!settings.usesRemote) return
        val files = filesDir
        extractExecutor.execute {
            try {
                val added = MemoryExtractor.run(
                    File(files, MessageLog.DIR_NAME),
                    File(files, MemoryStore.DIR_NAME),
                    File(files, "memory_extract_state.json"),
                    room
                ) { prompt ->
                    val engine = settings.engine ?: return@run null
                    HiveClient.complete(engine.endpoint, settings.apiKey, settings.model, prompt, 300, temperature = engine.temperature).text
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
