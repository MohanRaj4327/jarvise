package com.jarvisassistant.data.memory

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val timestampLabel: String,
    val statusBadge: String?,
)

/**
 * Bounded local persistence for JARVIS conversation history on Android.
 */
class LocalConversationStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConversationId(): String? = prefs.getString(KEY_CONV_ID, null)

    fun saveConversationId(id: String) {
        prefs.edit().putString(KEY_CONV_ID, id).apply()
    }

    fun loadMessages(): List<SavedChatMessage> {
        val raw = prefs.getString(KEY_MESSAGES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        SavedChatMessage(
                            id = obj.getString("id"),
                            isUser = obj.getBoolean("isUser"),
                            text = obj.getString("text"),
                            timestampLabel = obj.optString("timestampLabel", "Saved"),
                            statusBadge = if (obj.isNull("statusBadge")) null else obj.optString("statusBadge"),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveMessages(messages: List<SavedChatMessage>) {
        val bounded = messages.takeLast(MAX_SAVED_MESSAGES)
        val arr = JSONArray().apply {
            bounded.forEach { m ->
                put(
                    JSONObject()
                        .put("id", m.id)
                        .put("isUser", m.isUser)
                        .put("text", m.text)
                        .put("timestampLabel", m.timestampLabel)
                        .put("statusBadge", m.statusBadge)
                )
            }
        }
        prefs.edit().putString(KEY_MESSAGES, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "jarvis_local_history"
        private const val KEY_CONV_ID = "conversation_id"
        private const val KEY_MESSAGES = "chat_messages"
        private const val MAX_SAVED_MESSAGES = 40
    }
}
