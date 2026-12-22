package com.jossephus.chuchu

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.service.push.KohiFcm
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import com.jossephus.chuchu.service.tailnet.TailnetManager
import com.jossephus.chuchu.service.terminal.ProgramStatusNotifier
import com.jossephus.chuchu.service.terminal.TerminalSessionRepository
import com.jossephus.chuchu.ui.ApplicationNavController
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTheme
import com.jossephus.chuchu.ui.theme.GhosttyThemeRegistry
import com.jossephus.chuchu.ui.theme.resolveActiveThemeName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

/**
 * Hand-off channel for deep links (Telegram notification links):
 * https://<tailnet>/kohi-open?host=<profile name>. MainActivity writes the
 * requested host name here; ApplicationNavController consumes it once the
 * app (and any app-lock) is ready.
 */
object DeepLinkBus {
    val pendingHostName = MutableStateFlow<String?>(null)

    /** herdr pane id (e.g. "w4:p1") to jump to once the terminal attaches. */
    val pendingPane = MutableStateFlow<String?>(null)

    /**
     * Agent alert (notification bubble NEEDS YOU / XONG) mở thẳng phiên chat:
     * pane cần mở trong màn Queue. NavController tiêu thụ sau gate khóa app.
     */
    val pendingChatPane = MutableStateFlow<String?>(null)
}

class MainActivity : FragmentActivity() {
    private companion object {
        const val TRUSTED_HOOK_HOST = "the-real-witch.tail26a258.ts.net"
        val PANE_RE = Regex("^w[0-9A-Za-z]+:[pt][0-9A-Za-z]+$")
        val ACP_PANE_RE = Regex("^acp:[0-9A-Za-z_-]+$")
    }


    private fun captureDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        val isKohiScheme = data.scheme == "kohi"
        val path = data.path.orEmpty()
        // Short form https://<tailnet host>/k/<pane>: the notification link
        // has to appear UNMASKED in Telegram (a link hiding behind text
        // always draws the "open this link?" prompt), so it carries the pane
        // in the path and nothing else.
        val shortPane = Regex("""^/k/(w[0-9A-Za-z]+:[pt][0-9A-Za-z]+)$""")
            .find(path)?.groupValues?.get(1)
        val isHttpsPath =
            path.startsWith("/kohi-open") || path.startsWith("/kohi-focus/go") || shortPane != null
        if (!isKohiScheme && !isHttpsPath) return
        // Telegram sometimes leaves the href's "&amp;" un-escaped, so the
        // second parameter arrives named "amp;pane" (seen in the hook's
        // access log). Accept both spellings.
        fun param(name: String) =
            (data.getQueryParameter(name) ?: data.getQueryParameter("amp;$name"))
                ?.trim()?.ifEmpty { null }
        val pane = shortPane ?: param("pane")
        DeepLinkBus.pendingPane.value = pane
        // The short form carries no host, so fall back to the first label of
        // the domain the link came from (the-real-witch.tail26a258.ts.net →
        // "the-real-witch"), which is what the long form sends anyway.
        DeepLinkBus.pendingHostName.value =
            param("host") ?: data.host?.substringBefore('.')?.ifEmpty { null }
        // A verified App Link hands the URL straight to us, so the hook page
        // that used to focus the herdr tab on its way through the browser
        // never runs — call the hook's /focus endpoint ourselves. (kohi://
        // links come FROM that page, which already did it.)
        // CHI goi hook tren dung host tin cay. `data.host` den thang tu intent,
        // ma MainActivity la exported: mot app khac gui intent tuong minh voi
        // `http://100.x.y.z:8080/kohi-open?pane=...` la khien kohi ban GET toi
        // dia chi do — quet/kich hoat endpoint noi bo trong tailnet tu dien thoai.
        // `pane` cung phai khop dinh dang, khong duoc la chuoi tuy y.
        val trusted = data.scheme == "https" && data.host == TRUSTED_HOOK_HOST
        if (isHttpsPath && pane != null && trusted && PANE_RE.matches(pane)) {
            val focusUrl = "https://$TRUSTED_HOOK_HOST/kohi-focus/focus?pane=" + Uri.encode(pane)
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    val conn = TailnetHttp.open(URL(focusUrl))
                    conn.connectTimeout = 4000
                    conn.readTimeout = 4000
                    try {
                        conn.responseCode
                    } finally {
                        conn.disconnect()
                    }
                }
            }
        }
    }

    /**
     * Thông báo agent (từ [com.jossephus.chuchu.service.agents.AgentNotifier]) mang
     * pane trong EXTRA thay vì URL — chỉ nhận pane đúng định dạng herdr, cùng luật
     * với deep link (MainActivity exported, không tin chuỗi lạ).
     */
    private fun captureChatPaneIntent(intent: Intent?) {
        val pane = intent?.getStringExtra(com.jossephus.chuchu.service.agents.AgentNotifier.EXTRA_PANE)
            ?.trim()?.ifEmpty { null } ?: return
        if (!PANE_RE.matches(pane) && !ACP_PANE_RE.matches(pane)) return
        // Chẩn đoán: nếu bấm bubble mà lại thấy dòng này, SystemUI đã rơi về content
        // intent thay vì mở AgentBubbleActivity (xem BubbleDiag).
        com.jossephus.chuchu.service.agents.BubbleDiag
            .report(this, "open-app", pane, "action=${intent?.action}")
        DeepLinkBus.pendingChatPane.value = pane
    }

    private fun showRequestedTab(intent: Intent?) {
        val tabId = intent?.getStringExtra(ProgramStatusNotifier.EXTRA_TAB_ID) ?: return
        intent.removeExtra(ProgramStatusNotifier.EXTRA_TAB_ID)
        TerminalSessionRepository.getInstance(application).showTab(tabId)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        captureDeepLink(intent)
        captureChatPaneIntent(intent)
        showRequestedTab(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TailnetHttp.init(TailnetManager.getInstance(applicationContext).network)
        captureDeepLink(intent)
        captureChatPaneIntent(intent)
        if (savedInstanceState == null) showRequestedTab(intent)
        val settings = SettingsRepository.getInstance(this)
        // Lấy FCM token ngay khi mở app, không đợi ON_STOP. Nếu chưa bật alert
        // thì không đăng ký để tránh wakeup vô ích.
        if (settings.agentAlertsEnabled.value) {
            KohiFcm.ensureRegistered(this)
        }
        lifecycleScope.launch {
            settings.hideScreenContents.collect { hideScreenContents ->
                if (hideScreenContents) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0x00000000),
            navigationBarStyle = SystemBarStyle.dark(0x00000000),
        )
        // Foldable landscape: camera đục lỗ nằm cạnh hông — cho cửa sổ vẽ tràn để
        // từng màn tự chia inset (rememberTallSafeInsets); revert 44 chỉ bỏ phần này
        // vì exclude cả cutout dọc gây chèn noti portrait.
        // Guard API 28 (minSdk 24): field không tồn tại trên máy cũ.
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        setContent {
            AppRoot()
        }
    }
}

@Composable
fun AppRoot() {
    val context = LocalContext.current
    GhosttyThemeRegistry.init(context)
    val settings = SettingsRepository.getInstance(context)
    val fontName by settings.fontName.collectAsStateWithLifecycle()
    val themeName by settings.themeName.collectAsStateWithLifecycle()
    val themeMode by settings.themeMode.collectAsStateWithLifecycle()
    val lightThemeName by settings.lightThemeName.collectAsStateWithLifecycle()
    val resolvedThemeName = resolveActiveThemeName(
        themeMode = themeMode,
        darkThemeName = themeName,
        lightThemeName = lightThemeName,
    )

    ChuTheme(themeName = resolvedThemeName, fontName = fontName) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ChuColors.current.background),
        ) {
            ApplicationNavController()
        }
    }
}
