package com.jossephus.chuchu.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.jossephus.chuchu.data.model.dbtop.DbtopJson
import com.jossephus.chuchu.data.model.dbtop.DbtopState
import com.jossephus.chuchu.data.model.explorer.ExplorerState
import com.jossephus.chuchu.data.model.explorer.decodeExplorer
import java.io.File

/** Persists the latest dbtop snapshot so Dashboard can render before polling. */
class DbtopCacheManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun saveSnapshot(rawJson: String) {
        prefs.edit().putString(KEY_SNAPSHOT_JSON, rawJson).apply()
    }

    /** Payload gan nhat da luu, hoac null — dung de bo qua lan ghi trung lap. */
    fun lastRaw(): String? = prefs.getString(KEY_SNAPSHOT_JSON, null)

    fun loadSnapshot(): DbtopState? = prefs.getString(KEY_SNAPSHOT_JSON, null)
        ?.let { json -> runCatching { DbtopJson.decodeFromString<DbtopState>(json) }.getOrNull() }

    /**
     * explorer.json (WATCH: token + gainers, dossier dự án) bản tải được gần nhất.
     * 31/10 (user: "sao thi thoảng explorer data của watch lại chết"): số dashboard có cache
     * offline nhưng explorer thì không — app mở lại lúc mạng/tailscale chưa thông là WATCH
     * trống "NO EXPLORER DATA" trong khi phần trên vẫn có số. ~400KB nên ghi file, không
     * nhét SharedPreferences.
     */
    private val dir: File = context.filesDir
    private val explorerFile = File(dir, "explorer_cache.json")

    fun saveExplorer(raw: String) {
        if (raw.isBlank()) return
        runCatching {
            val tmp = File(explorerFile.path + ".tmp")
            tmp.writeText(raw)
            tmp.renameTo(explorerFile)
        }
    }

    fun loadExplorer(): ExplorerState? = runCatching {
        explorerFile.takeIf { it.exists() }?.readText()?.let(::decodeExplorer)
    }.getOrNull()

    /**
     * Ba file phụ còn lại (spending/flow/projects) cùng cách với explorer. 2/11 (user: "lại pending
     * scan bên watch rồi"): chỉ explorer có cache đĩa, nên mở app lúc mạng chưa thông là tab
     * PROJ/SPEND hiện "SCAN PENDING" dù server có số. Giữ body thô, decode lúc nạp.
     */
    fun saveAux(name: String, raw: String) {
        if (raw.isBlank()) return
        runCatching {
            val f = File(dir, "aux_$name.json")
            val tmp = File(f.path + ".tmp")
            tmp.writeText(raw)
            tmp.renameTo(f)
        }
    }

    fun loadAux(name: String): String? = runCatching {
        File(dir, "aux_$name.json").takeIf { it.exists() }?.readText()
    }.getOrNull()

    private companion object {
        const val PREF_NAME = "chuchu_dbtop_offline_cache"
        const val KEY_SNAPSHOT_JSON = "cached_state_json"
    }
}
