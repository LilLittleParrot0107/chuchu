package com.jossephus.chuchu.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.jossephus.chuchu.data.network.normalizeQueueBaseUrl
import com.jossephus.chuchu.ui.components.KohiTab
import com.jossephus.chuchu.ui.screens.Terminal.TerminalTabMode
import com.jossephus.chuchu.ui.terminal.BuiltinShortcutStore
import com.jossephus.chuchu.ui.terminal.TerminalAccessoryLayoutStore
import com.jossephus.chuchu.ui.screens.Queue.StripCells
import com.jossephus.chuchu.ui.theme.ChuFontOption
import com.jossephus.chuchu.ui.theme.ThemeMode
import com.jossephus.chuchu.ui.terminal.TerminalCustomActionStore
import com.jossephus.chuchu.ui.terminal.TerminalCustomKeyGroup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {

    /** Giữ lại để các tầng khác (diag) ghi được log mà không phải truyền Context. */
    val appContext: Context = context.applicationContext

    /** Rev transcript đã xem theo pane (tab Queue · CHAT, 16/9): "CHAT · MỚI" khi rev đổi. */
    private val chatSeenPrefs: SharedPreferences =
        context.getSharedPreferences("queue_chat_seen", Context.MODE_PRIVATE)

    fun chatSeenRev(pane: String): String? = chatSeenPrefs.getString(pane, null)

    fun setChatSeenRev(pane: String, rev: String) {
        chatSeenPrefs.edit().putString(pane, rev).apply()
    }

    fun allChatSeenRevs(): Map<String, String> =
        chatSeenPrefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    /** Đổi server: rev đã xem của qsrv cũ là rác — xoá hết. */
    fun clearChatSeenRevs() {
        chatSeenPrefs.edit().clear().apply()
    }

    private val legacyTerminalPrefs: SharedPreferences =
        context.getSharedPreferences(LEGACY_TERMINAL_PREFS, Context.MODE_PRIVATE)

    private val prefs: SharedPreferences =
        context.getSharedPreferences("chuchu_settings", Context.MODE_PRIVATE)

    private val _themeName = MutableStateFlow(prefs.getString(KEY_THEME, DEFAULT_THEME) ?: DEFAULT_THEME)
    val themeName: StateFlow<String> = _themeName.asStateFlow()

    private val _fontName = MutableStateFlow(
        ChuFontOption.fromId(prefs.getString(KEY_FONT, DEFAULT_FONT)).id,
    )
    val fontName: StateFlow<String> = _fontName.asStateFlow()

    private val _stripCells = MutableStateFlow(loadStripCells())
    val stripCells: StateFlow<List<String>> = _stripCells.asStateFlow()
    private val _accessoryLayoutIds = MutableStateFlow(loadAccessoryLayoutIds())
    val accessoryLayoutIds: StateFlow<List<String>> = _accessoryLayoutIds.asStateFlow()

    private val _terminalCustomKeyGroups = MutableStateFlow(loadTerminalCustomKeyGroups())
    val terminalCustomKeyGroups: StateFlow<List<TerminalCustomKeyGroup>> = _terminalCustomKeyGroups.asStateFlow()

    private val _showCustomActionsFab = MutableStateFlow(prefs.getBoolean(KEY_SHOW_CUSTOM_ACTIONS_FAB, true))
    val showCustomActionsFab: StateFlow<Boolean> = _showCustomActionsFab.asStateFlow()


    private val _builtinShortcuts = MutableStateFlow(loadBuiltinShortcuts())
    val builtinShortcuts: StateFlow<Map<String, String>> = _builtinShortcuts.asStateFlow()

    private val _accessoryBarSingleRow = MutableStateFlow(prefs.getBoolean(KEY_ACCESSORY_BAR_SINGLE_ROW, false))
    val accessoryBarSingleRow: StateFlow<Boolean> = _accessoryBarSingleRow.asStateFlow()

    private val _accessoryBarOnlyWithKeyboard =
        MutableStateFlow(prefs.getBoolean(KEY_ACCESSORY_BAR_ONLY_WITH_KEYBOARD, false))
    val accessoryBarOnlyWithKeyboard: StateFlow<Boolean> = _accessoryBarOnlyWithKeyboard.asStateFlow()

    private val _webPortalUrl = MutableStateFlow(migrateWebPortalUrl())
    val webPortalUrl: StateFlow<String> = _webPortalUrl.asStateFlow()

    private val _dbtopUrl = MutableStateFlow(prefs.getString(KEY_DBTOP_URL, "") ?: "")
    val dbtopUrl: StateFlow<String> = _dbtopUrl.asStateFlow()

    /**
     * Trả về URL dbtop hiệu dụng:
     * 1. Nếu dbtopUrl được set thủ công -> dùng dbtopUrl.
     * 2. Ngược lại tự động dẫn xuất từ webPortalUrl + "/chuchu/debank/state.json".
     */
    val resolvedDbtopUrl: String
        get() {
            val custom = _dbtopUrl.value.trim()
            if (custom.isNotEmpty()) return custom
            val portal = _webPortalUrl.value.trim().trimEnd('/')
            return if (portal.isNotEmpty()) "$portal/chuchu/debank/state.json" else DEFAULT_DBTOP_URL
        }

    /** spending.json do spending-scan tren Legion sinh, phuc vu cung goc dufs voi state.json. */
    val resolvedSpendingUrl: String
        get() {
            val portal = _webPortalUrl.value.trim().trimEnd('/')
            val base = if (portal.isNotEmpty()) portal else DEFAULT_WEB_PORTAL_URL.trimEnd('/')
            return "$base/chuchu/spending/spending.json"
        }

    /** flow.json do flow-scan sinh (22/9), cùng thư mục với spending.json. */
    val resolvedFlowUrl: String
        get() {
            val portal = _webPortalUrl.value.trim().trimEnd('/')
            val base = if (portal.isNotEmpty()) portal else DEFAULT_WEB_PORTAL_URL.trimEnd('/')
            return "$base/chuchu/spending/flow.json"
        }

    /** explorer.json do mkt/explorer.py gộp cho tab EXPLORER (26/9). */
    val resolvedExplorerUrl: String
        get() {
            val portal = _webPortalUrl.value.trim().trimEnd('/')
            val base = if (portal.isNotEmpty()) portal else DEFAULT_WEB_PORTAL_URL.trimEnd('/')
            return "$base/chuchu/market/out/explorer.json"
        }

    /**
     * options_advisor.json do `debank/collect/options_advisor.js` sinh mỗi vòng quét —
     * nguồn cho tab OPT (thay cho tab PROJ đã tạm dừng).
     */
    val resolvedOptionsAdvisorUrl: String
        get() {
            val portal = _webPortalUrl.value.trim().trimEnd('/')
            val base = if (portal.isNotEmpty()) portal else DEFAULT_WEB_PORTAL_URL.trimEnd('/')
            return "$base/chuchu/debank/options_advisor.json"
        }

    /** Che do hien tien cua dashboard (USD/VND/HIDDEN) — nho qua cac lan mo app. */
    var dbtopMoneyDisplay: String
        get() = prefs.getString(KEY_DBTOP_MONEY, null) ?: "USD"
        set(value) {
            prefs.edit().putString(KEY_DBTOP_MONEY, value).apply()
        }

    private val _queueUrl = MutableStateFlow(loadQueueUrl())
    val queueUrl: StateFlow<String> = _queueUrl.asStateFlow()

    private val _queueToken = MutableStateFlow(loadQueueToken())
    val queueToken: StateFlow<String> = _queueToken.asStateFlow()

    private val _appLockEnabled = MutableStateFlow(prefs.getBoolean(KEY_APP_LOCK_ENABLED, false))
    val appLockEnabled: StateFlow<Boolean> = _appLockEnabled.asStateFlow()

    private val _requireAuthOnConnect = MutableStateFlow(prefs.getBoolean(KEY_REQUIRE_AUTH_ON_CONNECT, false))
    val requireAuthOnConnect: StateFlow<Boolean> = _requireAuthOnConnect.asStateFlow()

    private val _localShellEnabled = MutableStateFlow(prefs.getBoolean(KEY_LOCAL_SHELL_ENABLED, true))
    val localShellEnabled: StateFlow<Boolean> = _localShellEnabled.asStateFlow()

    private val _keepScreenAwake = MutableStateFlow(prefs.getBoolean(KEY_KEEP_SCREEN_AWAKE, false))
    val keepScreenAwake: StateFlow<Boolean> = _keepScreenAwake.asStateFlow()

    private val _hideStatusBar = MutableStateFlow(prefs.getBoolean(KEY_HIDE_STATUS_BAR, false))
    val hideStatusBar: StateFlow<Boolean> = _hideStatusBar.asStateFlow()

    private val _hideScreenContents = MutableStateFlow(prefs.getBoolean(KEY_HIDE_SCREEN_CONTENTS, false))
    val hideScreenContents: StateFlow<Boolean> = _hideScreenContents.asStateFlow()

    private val _remoteClipboardWriteEnabled =
        MutableStateFlow(prefs.getBoolean(KEY_REMOTE_CLIPBOARD_WRITE_ENABLED, false))
    val remoteClipboardWriteEnabled: StateFlow<Boolean> = _remoteClipboardWriteEnabled.asStateFlow()

    /**
     * Trực nền + thông báo bubble NEEDS YOU / XONG khi app không hiển thị (13/10, user
     * chốt có switch). Tắt = hành vi như app cũ: không service, không thông báo.
     */
    private val _agentAlertsEnabled = MutableStateFlow(prefs.getBoolean(KEY_AGENT_ALERTS_ENABLED, true))
    val agentAlertsEnabled: StateFlow<Boolean> = _agentAlertsEnabled.asStateFlow()

    /**
     * Có đính cửa sổ bubble vào notification agent không (20/10).
     *
     * Trên máy mà SystemUI tạo được đầu bubble nhưng không nở nổi activity (OriginOS 7),
     * đầu bubble chỉ là rác trên màn hình: bấm không ăn. Tắt cờ này thì alert vẫn nổ
     * đúng như cũ, chỉ không có đầu bubble; bấm notification vẫn mở app đúng phiên.
     */
    private val _bubbleWindowEnabled = MutableStateFlow(prefs.getBoolean(KEY_BUBBLE_WINDOW_ENABLED, true))
    val bubbleWindowEnabled: StateFlow<Boolean> = _bubbleWindowEnabled.asStateFlow()

    private val _hostLinkEnabled = MutableStateFlow(prefs.getBoolean(KEY_HOST_LINK_ENABLED, true))
    val hostLinkEnabled: StateFlow<Boolean> = _hostLinkEnabled.asStateFlow()

    private val _hostLinkHostId = MutableStateFlow(prefs.getLong(KEY_HOST_LINK_HOST_ID, -1L))
    val hostLinkHostId: StateFlow<Long> = _hostLinkHostId.asStateFlow()

    private val _terminalTabMode = MutableStateFlow(
        parseTabMode(prefs.getString(KEY_TAB_MODE, TerminalTabMode.Classic.name)),
    )
    val terminalTabMode: StateFlow<TerminalTabMode> = _terminalTabMode.asStateFlow()

    /** Tab mở khi khởi động app (user 4/10: xài QUEUE nhiều hơn nên muốn nó hiện trước).
     *  Đổi có hiệu lực từ lần mở KẾ TIẾP — NavHost chỉ đọc startDestination một lần. */
    private val _startTab = MutableStateFlow(
        parseStartTab(prefs.getString(KEY_START_TAB, KohiTab.HOSTS.name)),
    )
    val startTab: StateFlow<KohiTab> = _startTab.asStateFlow()

    private val _themeMode = MutableStateFlow(parseThemeMode(prefs.getString(KEY_THEME_MODE, DEFAULT_THEME_MODE.name)))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _lightThemeName = MutableStateFlow(
        prefs.getString(KEY_LIGHT_THEME, DEFAULT_LIGHT_THEME) ?: DEFAULT_LIGHT_THEME,
    )
    val lightThemeName: StateFlow<String> = _lightThemeName.asStateFlow()

    private val _terminalFontSize = MutableStateFlow(
        loadTerminalFontSize(),
    )
    val terminalFontSize: StateFlow<Float> = _terminalFontSize.asStateFlow()

    fun setTheme(name: String) {
        prefs.edit().putString(KEY_THEME, name).apply()
        _themeName.value = name
    }

    fun setFont(name: String) {
        val normalized = ChuFontOption.fromId(name).id
        prefs.edit().putString(KEY_FONT, normalized).apply()
        _fontName.value = normalized
    }

    /** Ô trên dải machine (28/9): toggle trong QUEUE SETTINGS, áp dụng ngay. */
    fun setStripCells(ids: List<String>) {
        val normalized = StripCells.normalize(ids)
        _stripCells.value = normalized
        prefs.edit().putString(KEY_STRIP_CELLS, normalized.joinToString(separator = ",")).apply()
    }
    fun setAccessoryLayoutIds(ids: List<String>) {
        val normalized = TerminalAccessoryLayoutStore.normalizeIds(ids)
        prefs.edit().putString(KEY_ACCESSORY_LAYOUT, normalized.joinToString(separator = ",")).apply()
        _accessoryLayoutIds.value = normalized
    }

    fun setTerminalCustomKeyGroups(groups: List<TerminalCustomKeyGroup>) {
        val normalized = TerminalCustomActionStore.normalize(groups)
        val serialized = TerminalCustomActionStore.serialize(normalized)
        prefs.edit().putString(KEY_TERMINAL_CUSTOM_ACTIONS, serialized).apply()
        _terminalCustomKeyGroups.value = normalized
    }

    fun setShowCustomActionsFab(visible: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_CUSTOM_ACTIONS_FAB, visible).apply()
        _showCustomActionsFab.value = visible
    }


    fun setBuiltinShortcuts(shortcuts: Map<String, String>) {
        val normalized = BuiltinShortcutStore.normalize(shortcuts)
        prefs.edit().putString(KEY_BUILTIN_SHORTCUTS, BuiltinShortcutStore.serialize(normalized)).apply()
        _builtinShortcuts.value = normalized
    }

    fun setAccessoryBarSingleRow(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ACCESSORY_BAR_SINGLE_ROW, enabled).apply()
        _accessoryBarSingleRow.value = enabled
    }

    fun setAccessoryBarOnlyWithKeyboard(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ACCESSORY_BAR_ONLY_WITH_KEYBOARD, enabled).apply()
        _accessoryBarOnlyWithKeyboard.value = enabled
    }

    fun setQueueUrl(value: String) {
        val v = normalizeQueueBaseUrl(value)
        prefs.edit().putString(KEY_QUEUE_URL, v).apply()
        _queueUrl.value = v
    }

    /** Migrate browser/API URLs copied into the old Queue settings field. */
    private fun loadQueueUrl(): String {
        val stored = prefs.getString(KEY_QUEUE_URL, DEFAULT_QUEUE_URL) ?: DEFAULT_QUEUE_URL
        val normalized = normalizeQueueBaseUrl(stored)
        if (normalized != stored) {
            prefs.edit().putString(KEY_QUEUE_URL, normalized).apply()
        }
        return normalized
    }

    fun setQueueToken(value: String) {
        val v = normalizeQueueToken(value)
        prefs.edit().putString(KEY_QUEUE_TOKEN, v).apply()
        _queueToken.value = v
    }

    /** Accept both a raw token and a pasted `Bearer …` header value. */
    private fun loadQueueToken(): String {
        val stored = prefs.getString(KEY_QUEUE_TOKEN, "").orEmpty()
        val normalized = normalizeQueueToken(stored)
        if (normalized != stored) {
            prefs.edit().putString(KEY_QUEUE_TOKEN, normalized).apply()
        }
        return normalized
    }

    private fun normalizeQueueToken(value: String): String {
        val trimmed = value.trim()
        return if (trimmed.startsWith("Bearer ", ignoreCase = true)) {
            trimmed.substring(7).trim()
        } else {
            trimmed
        }
    }

    /** Doi duong dufs cu (goc tailnet) sang duong moi mot lan, ngay khi mo app. */
    private fun migrateWebPortalUrl(): String {
        val cur = prefs.getString(KEY_WEB_PORTAL_URL, null) ?: return DEFAULT_WEB_PORTAL_URL
        if (cur.trim() !in LEGACY_WEB_PORTAL_URLS) return cur
        prefs.edit().putString(KEY_WEB_PORTAL_URL, DEFAULT_WEB_PORTAL_URL).apply()
        return DEFAULT_WEB_PORTAL_URL
    }

    fun setWebPortalUrl(value: String) {
        val normalized = value.trim().ifEmpty { DEFAULT_WEB_PORTAL_URL }
        prefs.edit().putString(KEY_WEB_PORTAL_URL, normalized).apply()
        _webPortalUrl.value = normalized
    }

    fun setTerminalTabMode(mode: TerminalTabMode) {
        prefs.edit().putString(KEY_TAB_MODE, mode.name).apply()
        _terminalTabMode.value = mode
    }

    fun setStartTab(tab: KohiTab) {
        prefs.edit().putString(KEY_START_TAB, tab.name).apply()
        _startTab.value = tab
    }

    fun setAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).apply()
        _appLockEnabled.value = enabled
    }

    fun setRequireAuthOnConnect(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REQUIRE_AUTH_ON_CONNECT, enabled).apply()
        _requireAuthOnConnect.value = enabled
    }

    fun setLocalShellEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOCAL_SHELL_ENABLED, enabled).apply()
        _localShellEnabled.value = enabled
    }

    fun setKeepScreenAwake(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_SCREEN_AWAKE, enabled).apply()
        _keepScreenAwake.value = enabled
    }

    fun setHideStatusBar(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_STATUS_BAR, enabled).apply()
        _hideStatusBar.value = enabled
    }

    fun setHideScreenContents(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_SCREEN_CONTENTS, enabled).apply()
        _hideScreenContents.value = enabled
    }

    fun setRemoteClipboardWriteEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REMOTE_CLIPBOARD_WRITE_ENABLED, enabled).apply()
        _remoteClipboardWriteEnabled.value = enabled
    }

    fun setAgentAlertsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AGENT_ALERTS_ENABLED, enabled).apply()
        _agentAlertsEnabled.value = enabled
    }

    fun setBubbleWindowEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BUBBLE_WINDOW_ENABLED, enabled).apply()
        _bubbleWindowEnabled.value = enabled
    }

    fun setHostLinkEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HOST_LINK_ENABLED, enabled).apply()
        _hostLinkEnabled.value = enabled
    }

    fun setHostLinkHostId(id: Long) {
        prefs.edit().putLong(KEY_HOST_LINK_HOST_ID, id).apply()
        _hostLinkHostId.value = id
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun setLightTheme(name: String) {
        prefs.edit().putString(KEY_LIGHT_THEME, name).apply()
        _lightThemeName.value = name
    }

    fun setTerminalFontSize(sizeSp: Float) {
        val clamped = sizeSp.coerceIn(MIN_TERMINAL_FONT_SIZE, MAX_TERMINAL_FONT_SIZE)
        prefs.edit()
            .putFloat(KEY_TERMINAL_FONT_SIZE, clamped)
            .putBoolean(KEY_TERMINAL_FONT_SIZE_CUSTOMIZED, true)
            .apply()
        _terminalFontSize.value = clamped
    }

    private fun loadTerminalFontSize(): Float {
        val stored =
            if (prefs.getBoolean(KEY_TERMINAL_FONT_SIZE_CUSTOMIZED, false)) {
                prefs.getFloat(KEY_TERMINAL_FONT_SIZE, DEFAULT_TERMINAL_FONT_SIZE)
            } else {
                legacyTerminalPrefs.getFloat(KEY_TERMINAL_FONT_SIZE, DEFAULT_TERMINAL_FONT_SIZE)
            }
        return stored.coerceIn(MIN_TERMINAL_FONT_SIZE, MAX_TERMINAL_FONT_SIZE)
    }

    private fun loadStripCells(): List<String> {
        val stored = prefs.getString(KEY_STRIP_CELLS, null) ?: return StripCells.DEFAULT
        if (stored.isBlank()) return emptyList()
        return StripCells.normalize(stored.split(',').map(String::trim).filter(String::isNotEmpty))
    }
    private fun loadAccessoryLayoutIds(): List<String> {
        val stored = prefs.getString(KEY_ACCESSORY_LAYOUT, null)
            ?: return TerminalAccessoryLayoutStore.defaultLayoutIds()
        if (stored.isBlank()) {
            return emptyList()
        }
        return TerminalAccessoryLayoutStore.normalizeIds(
            stored.split(',').map(String::trim).filter(String::isNotEmpty),
        )
    }

    private fun loadTerminalCustomKeyGroups(): List<TerminalCustomKeyGroup> {
        val stored = prefs.getString(KEY_TERMINAL_CUSTOM_ACTIONS, null)
        return TerminalCustomActionStore.parse(stored)
    }

    private fun loadBuiltinShortcuts(): Map<String, String> {
        val stored = prefs.getString(KEY_BUILTIN_SHORTCUTS, null)
        return BuiltinShortcutStore.parse(stored)
    }

    companion object {
        private const val KEY_THEME = "theme_name"
        private const val KEY_FONT = "font_name"
        private const val KEY_ACCESSORY_LAYOUT = "terminal_accessory_layout"
        private const val KEY_STRIP_CELLS = "queue_strip_cells"
        private const val KEY_TERMINAL_CUSTOM_ACTIONS = "terminal_custom_actions"
        private const val KEY_SHOW_CUSTOM_ACTIONS_FAB = "show_custom_actions_fab"
        private const val KEY_BUILTIN_SHORTCUTS = "builtin_shortcuts"
        private const val KEY_ACCESSORY_BAR_SINGLE_ROW = "terminal_accessory_bar_single_row"
        private const val KEY_ACCESSORY_BAR_ONLY_WITH_KEYBOARD = "terminal_accessory_bar_only_with_keyboard"
        private const val KEY_QUEUE_URL = "queue_url"
        private const val KEY_QUEUE_TOKEN = "queue_token"
        // qsrv nam sau `tailscale serve` cung host voi cong web portal.
        private const val DEFAULT_QUEUE_URL = "https://the-real-witch.tail26a258.ts.net/q"
        private const val KEY_WEB_PORTAL_URL = "web_portal_url"
        private const val KEY_DBTOP_URL = "dbtop_url"
        private const val KEY_DBTOP_MONEY = "dbtop_money_display"
        private const val DEFAULT_DBTOP_URL = "https://the-real-witch.tail26a258.ts.net/home/chuchu/debank/state.json"
        // dufs khong con serve o goc: 20/8 thu pham vi ve /home/a/chuchu va
        // gan vao `tailscale serve --set-path /chuchu` (goc phoi ca $HOME ra
        // tailnet, ke ca ~/.ssh). Duong cu gio khong co gi ánh xa -> 404.
        private const val DEFAULT_WEB_PORTAL_URL = "https://the-real-witch.tail26a258.ts.net/home/"
        // Ban da cai luu duong cu trong prefs nen doi mac dinh khong cuu duoc
        // ho; phai di tru. Chi doi khi giá trị dung y het mac dinh cu — nguoi
        // dung tu go duong khac thi khong dung vao.
        private val LEGACY_WEB_PORTAL_URLS = setOf(
            "https://the-real-witch.tail26a258.ts.net",
            "https://the-real-witch.tail26a258.ts.net/",
            // dufs da doi goc tu /home/a/chuchu sang /home/a (danh sach trang),
            // nen duyet nen bat dau o home chu khong ket trong mot du an.
            "https://the-real-witch.tail26a258.ts.net/chuchu/",
            "https://the-real-witch.tail26a258.ts.net/chuchu",
        )
        private const val KEY_TAB_MODE = "terminal_tab_mode"
        private const val KEY_START_TAB = "start_tab"
        private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
        private const val KEY_REQUIRE_AUTH_ON_CONNECT = "require_auth_on_connect"
        private const val KEY_LOCAL_SHELL_ENABLED = "local_shell_enabled"
        private const val KEY_KEEP_SCREEN_AWAKE = "keep_screen_awake"
        private const val KEY_HIDE_STATUS_BAR = "terminal_hide_status_bar"
        private const val KEY_HIDE_SCREEN_CONTENTS = "hide_screen_contents"
        private const val KEY_REMOTE_CLIPBOARD_WRITE_ENABLED = "remote_clipboard_write_enabled"
        private const val KEY_AGENT_ALERTS_ENABLED = "agent_alerts_enabled"
        private const val KEY_BUBBLE_WINDOW_ENABLED = "bubble_window_enabled"
        private const val KEY_HOST_LINK_ENABLED = "host_link_enabled"
        private const val KEY_HOST_LINK_HOST_ID = "host_link_host_id"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_LIGHT_THEME = "light_theme_name"
        private const val KEY_TERMINAL_FONT_SIZE = "terminal_font_size_sp"
        private const val KEY_TERMINAL_FONT_SIZE_CUSTOMIZED = "terminal_font_size_customized"
        private const val LEGACY_TERMINAL_PREFS = "chuchu_terminal"
        const val DEFAULT_THEME = "Catppuccin Mocha"
        const val DEFAULT_LIGHT_THEME = "Catppuccin Latte"
        val DEFAULT_THEME_MODE = ThemeMode.System
        const val DEFAULT_FONT = "jetbrains_mono"
        const val DEFAULT_TERMINAL_FONT_SIZE = 14f
        const val MIN_TERMINAL_FONT_SIZE = 6f
        const val MAX_TERMINAL_FONT_SIZE = 72f

        @Volatile
        private var instance: SettingsRepository? = null

        fun getInstance(context: Context): SettingsRepository {
            return instance ?: synchronized(this) {
                instance ?: SettingsRepository(context.applicationContext).also { instance = it }
            }
        }

        private fun parseThemeMode(value: String?): ThemeMode =
            ThemeMode.entries.find { it.name == value } ?: DEFAULT_THEME_MODE

        private fun parseTabMode(value: String?): TerminalTabMode =
            try {
                TerminalTabMode.valueOf(value ?: TerminalTabMode.Classic.name)
            } catch (_: IllegalArgumentException) {
                TerminalTabMode.Classic
            }

        private fun parseStartTab(value: String?): KohiTab =
            KohiTab.entries.find { it.name == value } ?: KohiTab.HOSTS

    }
}
