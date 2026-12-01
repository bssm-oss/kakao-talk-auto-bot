package com.example.kakaotalkautobot

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class PersonaExample(val situation: String, val reply: String)

data class PersonaSource(val title: String, val url: String)

data class PersonaPack(
    val id: String,
    val schema: Int = 1,
    val displayName: String,
    val kind: String,
    val oneLiner: String = "",
    val personality: String = "",
    val speechRules: List<String> = emptyList(),
    val examples: List<PersonaExample> = emptyList(),
    val forbidden: List<String> = emptyList(),
    val sources: List<PersonaSource> = emptyList(),
    val notice: String = ""
)

object PersonaPacks {
    val BUILTIN_IDS = listOf("heo-dongun", "nozomi", "hikari")

    private val ID_PATTERN = Regex("^[a-z0-9-]+$")
    private val KINDS = setOf("self", "character")

    fun parse(text: String): PersonaPack {
        val json = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw IllegalArgumentException("invalid persona json: ${e.message}", e)
        }
        val id = json.optString("id").trim()
        require(id.isNotEmpty()) { "id is required" }
        require(ID_PATTERN.matches(id)) { "id must match ^[a-z0-9-]+$" }
        val displayName = json.optString("displayName").trim()
        require(displayName.isNotEmpty()) { "displayName is required" }
        val kind = json.optString("kind").trim()
        require(kind in KINDS) { "kind must be self or character" }
        return PersonaPack(
            id = id,
            schema = json.optInt("schema", 1),
            displayName = displayName,
            kind = kind,
            oneLiner = json.optString("oneLiner").trim(),
            personality = json.optString("personality").trim(),
            speechRules = strings(json.optJSONArray("speechRules")),
            examples = objects(json.optJSONArray("examples")).mapNotNull {
                val situation = it.optString("situation").trim()
                val reply = it.optString("reply").trim()
                if (situation.isEmpty() || reply.isEmpty()) null else PersonaExample(situation, reply)
            },
            forbidden = strings(json.optJSONArray("forbidden")),
            sources = objects(json.optJSONArray("sources")).mapNotNull {
                val title = it.optString("title").trim()
                val url = it.optString("url").trim()
                if (url.isEmpty()) null else PersonaSource(title, url)
            },
            notice = json.optString("notice").trim()
        )
    }

    fun toJson(pack: PersonaPack): String = JSONObject().apply {
        put("id", pack.id)
        put("schema", pack.schema)
        put("displayName", pack.displayName)
        put("kind", pack.kind)
        put("oneLiner", pack.oneLiner)
        put("personality", pack.personality)
        put("speechRules", JSONArray(pack.speechRules))
        put("examples", JSONArray().also { arr ->
            pack.examples.forEach {
                arr.put(JSONObject().put("situation", it.situation).put("reply", it.reply))
            }
        })
        put("forbidden", JSONArray(pack.forbidden))
        put("sources", JSONArray().also { arr ->
            pack.sources.forEach {
                arr.put(JSONObject().put("title", it.title).put("url", it.url))
            }
        })
        put("notice", pack.notice)
    }.toString()

    fun loadBuiltins(read: (String) -> String?): List<PersonaPack> =
        BUILTIN_IDS.mapNotNull { id ->
            val text = read("personas/$id.json") ?: return@mapNotNull null
            try {
                parse(text)
            } catch (e: IllegalArgumentException) {
                null
            }
        }

    fun toPromptBlock(pack: PersonaPack, maxChars: Int, maxExamples: Int): String {
        val lines = mutableListOf<String>()
        lines += if (pack.oneLiner.isEmpty()) "[${pack.displayName}]" else "[${pack.displayName}] ${pack.oneLiner}"
        if (pack.personality.isNotEmpty()) lines += "성격: ${pack.personality}"
        if (pack.speechRules.isNotEmpty()) lines += "말투 규칙: ${pack.speechRules.joinToString(", ")}"
        if (pack.forbidden.isNotEmpty()) lines += "금지: ${pack.forbidden.joinToString(", ")}"
        pack.examples.take(maxExamples.coerceAtLeast(0)).forEach { lines += "예시: ${it.situation} → ${it.reply}" }

        // 뒤에서부터 줄을 덜어내고, 이름 줄만 남아도 넘치면 잘라낸다.
        while (lines.size > 1 && lines.joinToString("\n").length > maxChars) lines.removeAt(lines.lastIndex)
        return lines.joinToString("\n").take(maxChars.coerceAtLeast(0))
    }

    private fun strings(array: JSONArray?): List<String> =
        (0 until (array?.length() ?: 0)).map { array!!.optString(it).trim() }.filter { it.isNotEmpty() }

    private fun objects(array: JSONArray?): List<JSONObject> =
        (0 until (array?.length() ?: 0)).mapNotNull { array!!.optJSONObject(it) }
}
