package com.example.kakaotalkautobot

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class MemoryActivity : AppCompatActivity() {
    private lateinit var dir: File
    private lateinit var room: String
    private lateinit var list: LinearLayout
    private lateinit var scope: Spinner
    private lateinit var person: EditText
    private lateinit var text: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_memory)
        dir = File(filesDir, MemoryStore.DIR_NAME)
        room = intent.getStringExtra("room").orEmpty()
        findViewById<TextView>(R.id.text_memory_room).text = room
        list = findViewById(R.id.memory_list)
        scope = findViewById(R.id.spinner_memory_scope)
        person = findViewById(R.id.input_memory_person)
        text = findViewById(R.id.input_memory_text)
        scope.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, MemoryRows.SCOPE_LABELS)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        scope.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                person.visibility = if (pos == 2) View.VISIBLE else View.GONE
            }
            override fun onNothingSelected(p: AdapterView<*>?) = Unit
        }
        findViewById<View>(R.id.btn_add_memory).setOnClickListener { add() }
        refresh()
    }

    private fun add() {
        try {
            MemoryRows.addFromForm(dir, room, scope.selectedItemPosition, person.text.toString(), text.text.toString())
        } catch (e: IllegalArgumentException) {
            val msg = if (text.text.isBlank()) "기억할 내용을 입력하세요." else "사람 이름을 입력하세요."
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            return
        }
        text.setText("")
        person.setText("")
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val rows = MemoryRows.build(dir, room)
        if (rows.isEmpty()) {
            list.addView(row("아직 쌓인 기억이 없습니다. 대화가 쌓이면(원격 엔진 사용 시) 자동으로 추가되고, 아래에서 직접 넣을 수 있습니다.", null))
        }
        rows.forEach { r -> list.addView(row(r.label) { confirmRemove(r) }) }
    }

    private fun row(label: String, onClick: (() -> Unit)?) = TextView(this).apply {
        this.text = label
        textSize = 15f
        setTextColor(getColor(R.color.colorTextPrimary))
        setPadding(0, resources.getDimensionPixelSize(R.dimen.space_2), 0, resources.getDimensionPixelSize(R.dimen.space_2))
        if (onClick != null) setOnClickListener { onClick() }
    }

    private fun confirmRemove(r: MemoryRows.Row) {
        AlertDialog.Builder(this)
            .setTitle("기억 지우기")
            .setMessage(r.label)
            .setPositiveButton("지우기") { _, _ -> MemoryStore.remove(dir, r.id); refresh() }
            .setNegativeButton("취소", null)
            .show()
    }
}
