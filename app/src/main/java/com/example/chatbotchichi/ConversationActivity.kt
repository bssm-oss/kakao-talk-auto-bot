package com.example.kakaotalkautobot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File

/** 방 대화 보기. room_log 를 읽기만 한다. */
class ConversationActivity : AppCompatActivity() {
    private lateinit var room: String
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var typing: TextView

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ReplyState.ACTION -> {
                    val state = ReplyState.fromExtras(
                        mapOf(
                            "room" to intent.getStringExtra("room"),
                            "generating" to intent.getBooleanExtra("generating", false),
                            "persona" to intent.getStringExtra("persona")
                        )
                    ) ?: return
                    if (state.room != room) return
                    typing.text = ConversationRows.typingLabel(state.personaName)
                    typing.visibility = if (state.generating) View.VISIBLE else View.GONE
                    if (state.generating) scrollToEnd()
                }
                else -> refresh()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_conversation)
        room = intent.getStringExtra("room").orEmpty()
        list = findViewById(R.id.conversation_list)
        scroll = findViewById(R.id.conversation_scroll)
        typing = findViewById(R.id.text_typing)
        val packs = PersonaRepository.builtins(this)
        val roomPersona = BotManager.getConfigByRoomPattern(this, room)?.personaId.orEmpty()
        val label = PersonaChoices.roomLabel(roomPersona, AppSettings.getAiConfig(this).defaultPersonaId, packs)
        val memories = MemoryStore.countRoom(File(filesDir, MemoryStore.DIR_NAME), room)
        findViewById<TextView>(R.id.text_conversation_room).text = room
        findViewById<TextView>(R.id.text_conversation_meta).text = "$label · 기억 ${memories}개"
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(ReplyState.ACTION)
            addAction("com.example.kakaotalkautobot.LOG_UPDATE")
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
    }

    override fun onStop() {
        unregisterReceiver(receiver)
        super.onStop()
    }

    private fun refresh() {
        list.removeAllViews()
        val rows = ConversationRows.build(MessageLog.read(File(filesDir, MessageLog.DIR_NAME), room))
        if (rows.isEmpty()) list.addView(label(ConversationRows.EMPTY_HINT, 14f, R.color.colorTextSecondary))
        rows.forEach { addBubble(it) }
        scrollToEnd()
    }

    private fun addBubble(r: ConversationRow) {
        val side = if (r.outgoing) Gravity.END else Gravity.START
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { gravity = side; topMargin = dp(8) }
        }
        if (!r.outgoing) box.addView(label(r.sender, 11f, R.color.colorTextSecondary))
        val bubble = label(r.text, 15f, R.color.colorTextPrimary).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(if (r.outgoing) 0xFFFEE500.toInt() else getColor(R.color.colorSurface))
                setStroke(dp(1), getColor(R.color.colorBorder))
            }
        }
        box.addView(bubble)
        box.addView(label(r.time, 10f, R.color.colorTextSecondary).apply { gravity = side })
        list.addView(box)
    }

    private fun label(text: String, size: Float, color: Int) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(getColor(color))
    }

    private fun scrollToEnd() = scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
