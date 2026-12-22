package com.jossephus.chuchu.ui.screens.Queue

import android.content.Context
import org.json.JSONObject

/**
 * SharedPreferences-backed learner for short, non-sensitive phrases the user
 * sends repeatedly from the chat composer.
 */
class QuickPhrasesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun record(text: String) {
        val phrase = text.trim()
        if (!isRecordable(phrase)) return

        val entries = readEntries()
        val existing = entries[phrase]
        val nextCount = (existing?.count ?: 0) + 1
        entries[phrase] = Entry(count = nextCount, lastUsedMs = System.currentTimeMillis())

        // Keep storage bounded to the most frequent / recent phrases.
        val trimmed = if (entries.size > MAX_STORED_PHRASES) {
            entries.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Entry>> { it.value.count }
                        .thenByDescending { it.value.lastUsedMs }
                        .thenBy { it.key },
                )
                .take(MAX_STORED_PHRASES)
                .associate { it.key to it.value }
        } else {
            entries
        }
        writeEntries(trimmed)
    }

    @Synchronized
    fun topPhrases(limit: Int = 3): List<String> {
        if (limit <= 0) return emptyList()
        return readEntries().entries
            .asSequence()
            .filter { it.value.count >= MIN_REPEAT_COUNT }
            .sortedWith(
                compareByDescending<Map.Entry<String, Entry>> { it.value.count }
                    .thenByDescending { it.value.lastUsedMs }
                    .thenBy { it.key },
            )
            .take(limit)
            .map { it.key }
            .toList()
    }

    private fun readEntries(): MutableMap<String, Entry> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return LinkedHashMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<String, Entry>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val phrase = keys.next()
                val item = obj.optJSONObject(phrase) ?: continue
                val count = item.optInt("c", 0)
                val lastUsed = item.optLong("t", 0L)
                if (count > 0) {
                    map[phrase] = Entry(count = count, lastUsedMs = lastUsed)
                }
            }
            map
        }.getOrElse { LinkedHashMap() }
    }

    private fun writeEntries(entries: Map<String, Entry>) {
        val root = JSONObject()
        for ((phrase, entry) in entries) {
            root.put(
                phrase,
                JSONObject()
                    .put("c", entry.count)
                    .put("t", entry.lastUsedMs),
            )
        }
        prefs.edit().putString(KEY_ENTRIES, root.toString()).apply()
    }

    private data class Entry(
        val count: Int,
        val lastUsedMs: Long,
    )

    companion object {
        const val PREFS_NAME = "kohi_quick_phrases"
        private const val KEY_ENTRIES = "entries"
        private const val MIN_LENGTH = 4
        private const val MAX_LENGTH = 60
        private const val MIN_REPEAT_COUNT = 2
        private const val MAX_STORED_PHRASES = 100

        internal fun isRecordable(phrase: String): Boolean {
            if (phrase.length !in MIN_LENGTH..MAX_LENGTH) return false
            if (phrase.contains('\n') || phrase.contains('\r')) return false
            if (phrase.contains("http://", ignoreCase = true)) return false
            if (phrase.contains("https://", ignoreCase = true)) return false
            if (phrase.contains("sk-")) return false
            if (phrase.contains("ghp_")) return false
            if (phrase.contains("Bearer ", ignoreCase = true)) return false
            return true
        }
    }
}
