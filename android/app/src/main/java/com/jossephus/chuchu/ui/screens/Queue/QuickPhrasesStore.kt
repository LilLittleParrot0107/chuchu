package com.jossephus.chuchu.ui.screens.Queue

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * SharedPreferences-backed singleton learner for short, non-sensitive phrases
 * the user sends repeatedly from the chat composer.
 *
 * All disk and JSON I/O runs on a single serialized Dispatchers.IO lane so the
 * main thread only touches the in-memory snapshot and StateFlow.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickPhrasesStore private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>()

    private val _topPhrasesFlow = MutableStateFlow<List<String>>(emptyList())
    val topPhrasesFlow: StateFlow<List<String>> = _topPhrasesFlow.asStateFlow()

    init {
        ioScope.launch {
            val fromDisk = readEntries()
            synchronized(lock) {
                if (entries.isEmpty()) {
                    entries.putAll(fromDisk)
                } else {
                    for ((phrase, diskEntry) in fromDisk) {
                        val cur = entries[phrase]
                        entries[phrase] = if (cur == null) {
                            diskEntry
                        } else {
                            Entry(
                                count = cur.count + diskEntry.count,
                                lastUsedMs = maxOf(cur.lastUsedMs, diskEntry.lastUsedMs),
                            )
                        }
                    }
                }
                trimLocked()
                publishLocked()
            }
        }
    }

    fun record(text: String) {
        val phrase = text.trim()
        if (!isRecordable(phrase)) return

        val now = System.currentTimeMillis()
        synchronized(lock) {
            val existing = entries[phrase]
            val nextCount = (existing?.count ?: 0) + 1
            entries[phrase] = Entry(count = nextCount, lastUsedMs = now)
            trimLocked()
            publishLocked()
        }

        ioScope.launch {
            val snapshot = synchronized(lock) { LinkedHashMap(entries) }
            writeEntries(snapshot)
        }
    }

    fun topPhrases(limit: Int = DEFAULT_TOP_LIMIT): List<String> {
        if (limit <= 0) return emptyList()
        return synchronized(lock) { computeTopLocked(limit) }
    }

    fun totalCount(): Int = synchronized(lock) { entries.count { it.value.count >= MIN_REPEAT_COUNT } }

    fun remove(phrase: String) {
        val removed = synchronized(lock) {
            val hit = entries.remove(phrase) != null
            if (hit) publishLocked()
            hit
        }
        if (removed) {
            ioScope.launch {
                val snapshot = synchronized(lock) { LinkedHashMap(entries) }
                writeEntries(snapshot)
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            publishLocked()
        }
        ioScope.launch {
            prefs.edit().remove(KEY_ENTRIES).apply()
        }
    }

    private fun trimLocked() {
        if (entries.size <= MAX_STORED_PHRASES) return
        val kept = entries.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Entry>> { it.value.count }
                    .thenByDescending { it.value.lastUsedMs }
                    .thenBy { it.key },
            )
            .take(MAX_STORED_PHRASES)
            .map { it.key to it.value }
        entries.clear()
        for ((k, v) in kept) entries[k] = v
    }

    private fun computeTopLocked(limit: Int): List<String> =
        entries.entries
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

    private fun publishLocked() {
        _topPhrasesFlow.value = computeTopLocked(DEFAULT_TOP_LIMIT)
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

    private fun writeEntries(snapshot: Map<String, Entry>) {
        val root = JSONObject()
        for ((phrase, entry) in snapshot) {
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
        private const val DEFAULT_TOP_LIMIT = 3
        private const val MIN_LENGTH = 4
        private const val MAX_LENGTH = 60
        private const val MIN_REPEAT_COUNT = 2
        private const val MAX_STORED_PHRASES = 100

        @Volatile
        private var instance: QuickPhrasesStore? = null

        fun getInstance(context: Context): QuickPhrasesStore {
            return instance ?: synchronized(this) {
                instance ?: QuickPhrasesStore(context.applicationContext).also { instance = it }
            }
        }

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
