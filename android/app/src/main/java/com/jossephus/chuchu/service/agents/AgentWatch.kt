package com.jossephus.chuchu.service.agents

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.Application
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.service.push.KohiFcm
import com.jossephus.chuchu.service.terminal.TerminalSessionRepository
import com.jossephus.chuchu.ui.screens.Queue.QueueClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Vòng trực agent bằng ALARM (13/10 — thay foreground service theo yêu cầu user:
 * "bỏ cái thông báo watching alert đi"). FGS bắt buộc phải có notification thường trú
 * theo luật Android, nên đổi sang alarm: KHÔNG thông báo thường trú; mỗi nhịp —
 * poll /state một phát (không long-poll), chấm chuyển trạng thái, nổ NEEDS YOU /
 * XONG, hẹn mốc kế. Từ 18/10 alarm chỉ là LƯỚI: guard long-poll sống thì 5 phút/lần,
 * process bị dọn thì 2 phút (bận) / 5 phút (rảnh) — xem [alarmIntervalMs]. Trước đó
 * 15s/60s chạy song song long-poll, tốn pin mà vẫn trễ khi OEM bóp alarm.
 *
 * MẠCH HAI (17/10, tái hiện E2E: AOSP cũng defer alarm theo app_standby ~100s,
 * ~100s, máy OEM còn hơn — user báo "không nhận được thông báo nào"): vòng trực
 * TRONG TIẾN TRÌNH. Tiến trình app sau ON_STOP vẫn sống hàng chục phút (queue
 * long-poll tiếp tục thấy được từ log mock 17/10), nên thêm một coroutine
 * long-poll /state (wait 25s) đánh giá chuyển trạng thái ngay khi server trả —
 * KHÔNG cần alarm. Tiến trình bị hệ thống dọn thì alarm còn lại là lưới dưới.
 * Hai mạch dùng chung tracker trong "agent_watch" prefs (khoá [evalLock] để
 * restore→so→save không xen nhau) nên không post trùng.
 *
 * Trạng thái trực (nhãn từng pane + rev) lưu SharedPreferences: process bị dọn giữa
 * phiên thì nhịp sau ĐỌC LẠI và so tiếp — không seed lại (seed lại = nuốt mất chuyển
 * trạng thái đã xảy ra lúc vắng mặt). ON_STOP xoá state = mở phiên mới sạch.
 */
object AgentWatch {
    private const val TAG = "AgentWatch"
    /** FCM có TTL 120s ở qsrv; quá 3 phút là push đến muộn (máy offline/Doze) —
     *  không được dựng bubble cho session đã xong từ lâu. */
    private const val PUSH_MAX_AGE_S = 180L

    private val guardScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val guardLock = Any()
    @Volatile private var guardJob: Job? = null
    /** Tăng khi start/stop: kết quả fetch đang bay của phiên cũ phải bị bỏ. */
    private val generation = AtomicInteger(0)

    /** Khoá một lượt restore→so→save tracker giữa mạch alarm và mạch trong tiến trình. */
    private val evalLock = Any()

    private fun isAppForeground(app: Context): Boolean =
        (app.applicationContext as? Application)?.let {
            TerminalSessionRepository.getInstance(it).isForeground()
        } ?: false

    fun start(context: Context) {
        val app = context.applicationContext
        synchronized(evalLock) {
            generation.incrementAndGet()
            // Phiên mới: xoá state cũ để nhịp đầu seed im lặng (trạng thái lúc này user vừa nhìn).
            AgentWatchStore(app).clear()
        }
        resume(context)
        // Seed nền ngay 1 nhịp khi dùng FCM (không có guardLoop): tránh 2 phút đầu store trống
        // làm mất transition Done nếu alarm đầu tiên mới chạy sau WATCH_FIRST_ALARM_MS.
        if (fcmReady(app)) {
            guardScope.launch { runCatching { tick(app, waitSec = 0) } }
        }
    }

    /**
     * Khôi phục chuỗi alarm sau reboot / cập nhật APK mà KHÔNG xoá snapshot:
     * trạng thái đã lưu là mốc để so tiếp, xoá đi sẽ nuốt mất chuyển trạng thái
     * xảy ra trong lúc app không chạy. Settings đã persistence nên chỉ cần đọc.
     */
    fun resume(context: Context) {
        val app = context.applicationContext
        val settings = SettingsRepository.getInstance(app)
        if (settings.queueUrl.value.isBlank()) return
        if (!settings.agentAlertsEnabled.value) return
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        // KHÔNG tăng generation ở resume(): 2 FCM đến sát nhau cùng gọi resume() sẽ làm
        // tick() đang bay của push 1 bị huỷ oan thành Tick.Failed → rơi vào offline fallback.
        AgentNotifier.ensureChannels(app)
        // Dọn bubble/alert cũ hơn 24h (kể cả notification của process trước còn sót
        // trong shade) — SystemUI có thể bung lại notification cũ khi có noti mới.
        AgentNotifier.cancelStale(app)
        runCatching { KohiFcm.ensureRegistered(app) }
            .onFailure { Log.w(TAG, "FCM register failed", it) }
        AgentWatchScheduler.schedule(app, WATCH_FIRST_ALARM_MS)
        if (fcmReady(app)) Log.d(TAG, "guard bỏ: đã có FCM") else startGuard(app)
    }

    /** Có FCM token = qsrv đánh thức được app; guard long-poll nền là thừa. */
    private fun fcmReady(app: Context): Boolean = !KohiFcm.token(app).isNullOrBlank()

    fun stop(context: Context) {
        val app = context.applicationContext
        synchronized(evalLock) {
            generation.incrementAndGet()
            AgentWatchStore(app).clear()
        }
        synchronized(guardLock) {
            guardJob?.cancel()
            guardJob = null
        }
        AgentWatchScheduler.cancel(app)
    }

    /**
     * Wakeup từ FCM. Process có thể vừa được dựng lại: resume chuỗi alarm/guard,
     * chạy một nhịp /state để tracker post transition. Nếu tracker không post
     * (state đã được seed trước đó) thì dùng payload để post đúng alert, tránh
     * mất notification chỉ vì snapshot cũ.
     */
    fun onPush(
        context: Context,
        pane: String,
        kind: AgentAlertKind,
        agentName: String,
        text: String,
        pushTs: Long = 0L,
    ) {
        val app = context.applicationContext
        val settings = SettingsRepository.getInstance(app)
        if (!settings.agentAlertsEnabled.value ||
            !NotificationManagerCompat.from(app).areNotificationsEnabled()
        ) {
            return
        }
        val nowSec = System.currentTimeMillis() / 1000
        // ts <= 0 = push kiểu cũ (qsrv trước 20/12) hoặc thiếu metadata: bỏ luôn.
        // FCM giữ tin cũ tới 4 tuần, không thể biết tin đó trẻ hay già — thà mất
        // một push hiếm (alarm/guard vẫn bù) còn hơn nổ bubble của session cũ.
        if (pushTs <= 0 || nowSec - pushTs > PUSH_MAX_AGE_S) {
            BubbleDiag.report(app, "push-old", pane, "age=${nowSec - pushTs}s kind=$kind")
            return
        }
        // App đang mở (6/11, học Paseo): chỉ nuốt khi anh đang nhìn ĐÚNG phiên đó (màn chat
        // hoặc bubble của pane). Đang ở màn khác thì vẫn báo nhưng vào khay im lặng, không
        // đầu bubble — đầu bubble đè lên chính app là lỗi 20/10. Không resume vòng trực:
        // ON_START vừa stop() nó, resume ở đây là bật lại polling nền trong lúc user đang xem.
        if (TerminalSessionRepository.getInstance(app as Application).isForeground()) {
            if (ChatPresence.isViewing(pane) || BubblePresence.isVisible(pane)) {
                BubbleDiag.report(app, "push-skip", pane, "viewing")
                return
            }
            AgentNotifier.postAlert(app, kind, pane, agentName.ifBlank { pane }, text, quiet = true)
            return
        }
        resume(app)
        val store = AgentWatchStore(app)
        val prevLabel = store.savedSnaps().firstOrNull { it.pane == pane }?.label
        val result = tick(app, waitSec = 0)
        val postedThisPane = result is Tick.Fresh && (pane to kind) in result.posted
        if (!postedThisPane) {
            val current = store.savedSnaps().firstOrNull { it.pane == pane }
            val bodyText = text.ifBlank { current?.preview.orEmpty() }
            if (result is Tick.Fresh && current != null && pushKindMatchesState(kind, current.label)) {
                // Chỉ fallback khi tick vừa seed lần đầu (prevLabel == null) hoặc trạng thái trước
                // đó chưa khớp kind (tránh re-post vô hạn trên Tick.Unchanged sau khi user đã vuốt).
                if (prevLabel == null || !pushKindMatchesState(kind, prevLabel)) {
                    AgentNotifier.postAlert(app, kind, pane, agentName.ifBlank { pane }, bodyText)
                } else {
                    BubbleDiag.report(app, "push-dup", pane, "kind=$kind")
                }
            } else if (result is Tick.Unchanged) {
                if (prevLabel == null && current != null && pushKindMatchesState(kind, current.label)) {
                    AgentNotifier.postAlert(app, kind, pane, agentName.ifBlank { pane }, bodyText)
                } else {
                    BubbleDiag.report(app, "push-unchanged", pane, "kind=$kind")
                }
            } else if (result is Tick.Failed) {
                if (isAppForeground(app)) return
                AgentNotifier.postAlert(app, kind, pane, agentName.ifBlank { pane }, bodyText)
                val label = if (kind == AgentAlertKind.NeedsYou) "blocked" else "done"
                synchronized(evalLock) {
                    val rev = store.rev() ?: ""
                    val snaps = store.savedSnaps()
                    val next = if (snaps.any { it.pane == pane }) snaps.map { if (it.pane == pane) it.copy(label = label) else it }
                    else snaps + AgentSnap(pane = pane, name = agentName.ifBlank { pane }, label = label, preview = bodyText)
                    store.save(rev, next)
                }
                BubbleDiag.report(app, "push-offline", pane, "kind=$kind")
            } else {
                BubbleDiag.report(
                    app,
                    "push-stale",
                    pane,
                    "kind=$kind state=${current?.label ?: "-"}",
                )
            }
        }
        scheduleNext(app, store.savedSnaps())
    }

    /** Một nhịp: poll → báo → hẹn nhịp kế. Chạy trên thread nền của receiver. */
    fun poll(context: Context) {
        val app = context.applicationContext
        if (isAppForeground(app)) {
            AgentWatchScheduler.cancel(app)
            return
        }
        val settings = SettingsRepository.getInstance(app)
        if (settings.queueUrl.value.isBlank() || !settings.agentAlertsEnabled.value ||
            !NotificationManagerCompat.from(app).areNotificationsEnabled()
        ) {
            stop(app)
            return
        }
        val store = AgentWatchStore(app)
        // Giữ chuỗi alarm kể cả khi tick bị hệ thống cắt giữa đường (mạng chậm).
        AgentWatchScheduler.schedule(app, WATCH_ALARM_MS)
        when (tick(app, waitSec = 0)) {
            is Tick.Fresh -> {
                val snaps = store.savedSnaps()
                scheduleNext(app, snaps)
                if (snaps.isNotEmpty()) {
                    Log.d(TAG, "poll ok: " + snaps.joinToString { it.pane + "=" + it.label })
                }
            }
            Tick.Unchanged -> {
                val snaps = store.savedSnaps()
                scheduleNext(app, snaps)
                Log.d(TAG, "poll: 304 không đổi")
            }
            // Lỗi mạng / vừa tắt alert: giữ lưới 5 phút, không đánh thức dày.
            Tick.Failed -> Log.d(TAG, "poll: fetch lỗi (chuỗi alarm vẫn giữ)")
        }
    }

    /**
     * Hẹn nhịp kế sau khi đã có snapshot mới. Guard long-poll còn sống thì alarm chỉ
     * là lưới; guard đã chết (process bị dọn) + có agent bận thì rút còn 2 phút để
     * NEEDS YOU không trễ quá lâu. Không hẹn nếu user vừa mở app hoặc tắt alert.
     */
    private fun scheduleNext(app: Context, snaps: List<AgentSnap>) {
        if (isAppForeground(app)) return
        val settings = SettingsRepository.getInstance(app)
        if (settings.queueUrl.value.isBlank() || !settings.agentAlertsEnabled.value) return
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        AgentWatchScheduler.schedule(app, alarmIntervalMs(snaps, guardAlive = guardJob?.isActive == true || fcmReady(app)))
    }

    private sealed interface Tick {
        /** Có trạng thái mới: đã so + đã lưu vào prefs. */
        data class Fresh(val actions: Int, val posted: Set<Pair<String, AgentAlertKind>>) : Tick
        data object Unchanged : Tick
        data object Failed : Tick
    }

    /**
     * Một lượt fetch + so chuyển trạng thái + lưu. Dùng chung cho mạch alarm
     * ([poll]) và mạch trong tiến trình ([guardLoop]) — [evalLock] chống xen.
     */
    private fun tick(context: Context, waitSec: Int): Tick {
        if (isAppForeground(context)) return Tick.Failed
        val settings = SettingsRepository.getInstance(context)
        if (settings.queueUrl.value.isBlank() || !settings.agentAlertsEnabled.value ||
            !NotificationManagerCompat.from(context).areNotificationsEnabled()
        ) {
            stop(context)
            return Tick.Failed
        }
        val store = AgentWatchStore(context)
        val client = QueueClient(settings.queueUrl.value, settings.queueToken.value)
        // Fetch NGOÀI lock: long-poll 25s không được chặn alarm/guard khác.
        val since = store.rev()
        val myGeneration = generation.get()
        val fetch = client.fetch(since?.takeIf { it.isNotBlank() }, waitSec)
        if (fetch !is QueueClient.Fetch.Fresh) {
            return if (fetch is QueueClient.Fetch.Failed) Tick.Failed else Tick.Unchanged
        }
        // herdr timeout/lỗi: /state vẫn 200 nhưng agents rỗng. Coi như fetch lỗi,
        // KHÔNG lưu rev/snap và KHÔNG cancel — nếu không một lần host chậm 3s sẽ
        // xoá sạch NEEDS YOU/XONG.
        if (!fetch.state.agentsError.isNullOrBlank()) {
            Log.w(TAG, "state: agents_error=" + fetch.state.agentsError)
            return Tick.Failed
        }
        if (client.recoveredWithoutToken && settings.queueToken.value.isNotBlank()) {
            settings.setQueueToken("")
        }
        val snaps = fetch.state.agents.map {
            AgentSnap(pane = it.pane, name = it.name, label = it.label, preview = it.preview)
        }
        return synchronized(evalLock) {
            // start/stop/foreground đã đổi phiên trong lúc fetch: bỏ kết quả.
            if (myGeneration != generation.get() || isAppForeground(context)) return@synchronized Tick.Failed
            // Tick khác đã lưu rev mới hơn; state này tính trên `since` cũ.
            if (store.rev() != since) return@synchronized Tick.Unchanged
            val tracker = AgentTransitionTracker()
            // Chỉ restore khi đã từng có snapshot (since != null); store vừa clear thì để
            // tracker ở trạng thái seeded=false để nhịp đầu seed im lặng, không spam NEEDS YOU.
            if (since != null) tracker.restore(store.savedSnaps())
            val actions = tracker.onState(snaps)
            val posted = HashSet<Pair<String, AgentAlertKind>>()
            for (action in actions) {
                when (action) {
                    is AgentAlertAction.Post -> {
                        Log.d(TAG, "post " + action.kind + " pane=" + action.pane)
                        AgentNotifier.postAlert(
                            context, action.kind, action.pane, action.agentName, action.text,
                        )
                        posted += (action.pane to action.kind)
                    }
                    is AgentAlertAction.Cancel -> {
                        Log.d(TAG, "cancel pane=" + action.pane)
                        AgentNotifier.cancel(context, action.pane)
                    }
                }
            }
            store.save(fetch.state.rev, snaps)
            AgentNotifier.cancelStale(context)
            // Tạo sẵn shortcut cho mọi pane đang thấy — bubble cần shortcut CÓ SẴN
            // từ trước lúc notification nổ (xem AgentNotifier.primeShortcuts).
            runCatching { AgentNotifier.primeShortcuts(context, snaps.map { it.pane to it.name }) }
                .onFailure { Log.w(TAG, "prime shortcuts failed", it) }
            Tick.Fresh(actions.size, posted)
        }
    }

    /** Bật vòng trực trong tiến trình (mạch hai). Đang chạy thì bỏ qua. */
    private fun startGuard(app: Context) {
        synchronized(guardLock) {
            if (guardJob?.isActive == true) return
            guardJob = guardScope.launch { guardLoop(app) }
        }
    }

    /**
     * Long-poll /state liên tục (wait 25s) trong khi tiến trình sống. Server trả
     * state mới thì tick() so + post ngay; 304 thì lấp nhịp ngắn rồi lần lại;
     * lỗi mạng thì nghỉ 30s. Tiến trình chết = vòng chết — alarm còn lại gánh.
     */
    private suspend fun guardLoop(app: Context) {
        Log.d(TAG, "guard bật (mạch trong tiến trình)")
        var guardFailures = 0
        while (currentCoroutineContext().isActive) {
            when (val t = tick(app, waitSec = 25)) {
                is Tick.Fresh -> {
                    guardFailures = 0
                    if (t.actions > 0) Log.d(TAG, "guard: " + t.actions + " hành động")
                }
                Tick.Unchanged -> {
                    guardFailures = 0
                    delay(1_500)
                }
                Tick.Failed -> {
                    if (!currentCoroutineContext().isActive) return
                    guardFailures = (guardFailures + 1).coerceAtMost(5)
                    val backoff = minOf(30_000L * (1L shl (guardFailures - 1)), 300_000L)
                    Log.d(TAG, "guard: lỗi, thử lại sau ${backoff / 1000}s")
                    delay(backoff)
                }
            }
        }
    }
}

/** Nhận alarm trực: chạy một nhịp poll trên thread nền (goAsync — ngân sách ~10s). */
class AgentWatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_POLL) return
        val pending = goAsync()
        Thread {
            try {
                AgentWatch.poll(context.applicationContext)
            } catch (e: Exception) {
                Log.w("AgentWatch", "alarm poll failed", e)
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val ACTION_POLL = "com.jossephus.chuchu.action.AGENT_WATCH_POLL"
    }
}

/**
 * AlarmManager mất sạch alarm sau reboot; cài APK mới cũng giết process và
 * thường xoá alarm. Không có receiver này thì alert nền chết im lặng cho tới
 * lần user mở app rồi xuống nền lại.
 */
class AgentBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        runCatching { AgentWatch.resume(context.applicationContext) }
            .onFailure { Log.w(TAG, "resume after boot/update failed", it) }
    }

    private companion object {
        const val TAG = "AgentBootReceiver"
    }
}
