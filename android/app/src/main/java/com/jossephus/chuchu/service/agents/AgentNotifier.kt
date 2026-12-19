package com.jossephus.chuchu.service.agents

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.jossephus.chuchu.MainActivity
import com.jossephus.chuchu.R
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.ui.bubble.AgentBubbleActivity
import java.util.concurrent.ConcurrentHashMap

/**
 * Thông báo cho agent (NEEDS YOU / XONG) — đường notification-bubble, vì máy user
 * (OriginOS 7) không có app-bubble kiểu Android 17: bubble ở đây là bubble GẮN
 * THÔNG BÁO (BubbleMetadata + conversation shortcut), hoạt động từ Android 10.
 *
 * Yêu cầu kỹ thuật của bubble (dính từng cái một):
 *  · shortcut phải long-lived + có Person  → push dynamic shortcut mỗi lần báo;
 *  · notification phải setShortcutId      → hệ thống mới cho phép nổi bubble;
 *  · channel phải allowBubbles (API 29) + user bật "Cho phép bong bóng" cho app.
 *
 * Tag thông báo = pane: một pane chỉ có MỘT thông báo sống (báo mới thay báo cũ),
 * huỷ theo tag không đụng thông báo của dịch vụ khác (SSH session, export…).
 */
object AgentNotifier {
    const val EXTRA_PANE = "com.jossephus.chuchu.extra.AGENT_PANE"

    /**
     * Pane GIẢ của nút "send test bubble" (Settings). Trước 20/10 nó mượn tạm
     * `w9:p9` — một pane trông như thật. Hậu quả: bong bóng thử mở ra một hội thoại
     * không tồn tại (bấm vào chỉ thấy trống), và nếu user có phiên đúng mã đó thì
     * notification thử ghi đè lên alert thật của phiên ấy. Pane giả phải tự khai là
     * giả, và cửa sổ bubble nhận ra nó để vẽ màn "đây là bong bóng thử".
     */
    const val TEST_PANE = "kohi:test"

    private const val TAG = "AgentNotifier"
    private const val CHANNEL_ALERTS = "agent_alerts"
    private const val ALERT_ID = 4101

    /** Pane đang có alert SỐNG (NEEDS YOU / XONG chưa được xử lý). */
    private val alertedPanes = ConcurrentHashMap.newKeySet<String>()

    /**
     * Pane mà notification hiện chỉ còn là CÁI NEO của cửa sổ bubble, không còn
     * là alert. Tách khỏi [alertedPanes] vì hai thứ này có vòng đời khác nhau:
     * alert hết hiệu lực ngay khi agent rời Blocked/Done, còn cửa sổ bubble thì
     * phải sống tiếp — user bấm vào bubble để trả lời chứ không phải để nó bụp tắt.
     */
    private val anchoredPanes = ConcurrentHashMap.newKeySet<String>()

    /** Nội dung alert gần nhất của từng pane, để dựng lại notification ở dạng neo. */
    private val lastAlerts = ConcurrentHashMap<String, AlertSnapshot>()

    /**
     * Khoá tuần tự hoá mọi thay đổi trạng thái alert/neo (19/10 — rà soát bubble).
     *
     * Các đường gọi đến từ ba thread khác nhau: vòng long-poll của [AgentWatch] chạy
     * trên `Dispatchers.IO`, alarm nổ trên Thread riêng của receiver, còn cửa sổ bubble
     * đóng/mở trên main thread. Không khoá thì "quyết định hạ neo" và "cửa sổ vừa đóng"
     * chen nhau: cancel kịp quyết Anchor → onBubbleClosed chạy trước khi kịp ghi sổ →
     * nó không thấy gì để dọn → notification neo nằm lại vĩnh viễn trong shade dù không
     * còn cửa sổ nào. Khoá này biến hai bước thành một khối.
     */
    private val lock = Any()

    private data class AlertSnapshot(
        val kind: AgentAlertKind,
        val name: String,
        val body: String,
        /** Thời điểm post alert gốc — neo giữ nguyên mốc này, không tự nhận "tin mới". */
        val at: Long,
        /** Danh tính của lần post; dùng để biết "đã có alert MỚI" lúc dọn trễ. */
        val id: Long = 0,
        /** App đang mở (nhưng không ở phiên này): vào khay im lặng, không bubble — xem [postAlert]. */
        val quiet: Boolean = false,
    )

    /** Cấp số cho [AlertSnapshot.id]. */
    private val snapshotSeq = java.util.concurrent.atomic.AtomicLong()

    /**
     * Nhịp chờ trước khi dọn notification sau khi cửa sổ bubble đóng.
     *
     * `finish` → `onDestroy` KHÔNG có nghĩa là "user đã đóng bubble": hệ thống cũng
     * huỷ activity khi nó nở lại (SystemUI relaunch intent, task cũ bị thay). Nếu huỷ
     * notification ngay trong onDestroy thì cửa sổ MỚI vừa được tạo có thể chưa kịp
     * đăng ký vào [BubblePresence] — notification biến mất → SystemUI dỡ luôn bubble
     * đang nở: đúng kiểu "bấm vào thấy trống rồi mất". Chờ một nhịp, rồi hỏi lại sổ
     * presence: có cửa sổ mới thì thôi, không thì mới dọn.
     */
    private const val CLOSE_GRACE_MS = 400L

    /**
     * Chiều cao mong muốn của bubble, tính bằng dp — SystemUI dùng nó khi nhúng
     * activity vào TaskView, và tự clamp xuống ~90% chiều cao màn.
     *
     * 600 (giá trị cũ) chỉ chiếm 77% màn trên Vivo X Fold 5 (chiều cao vùng vẽ
     * đo được là 709dp), nên phần MONEY/WATCH bị cắt sớm hơn cần thiết. 900 vượt
     * 709dp nên trên máy đó SystemUI sẽ clamp về mức tối đa nó cho phép, còn máy
     * thấp hơn cũng clamp — nghĩa là "cao nhất mà hệ thống cho", không phải một
     * con số cứng.
     *
     * Lưu ý khi gặp máy không nở theo giá trị này: trên ROM mở activity thành
     * task toàn màn (Vivo/OriginOS hiện tại: log ghi h=1950px = cả màn, chưa
     * từng thấy 1500px), desiredHeight KHÔNG được tôn trọng — nó chỉ có tác dụng
     * khi SystemUI thật sự nhúng TaskView.
     */
    private const val BUBBLE_DESIRED_HEIGHT_DP = 900

    /** Thử lại một nhịp sau khi push shortcut không thành công ngay. */
    private const val SHORTCUT_RETRY_MS = 5_000L

    private val main = Handler(Looper.getMainLooper())

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ALERTS) == null) {
            val channel = NotificationChannel(
                CHANNEL_ALERTS,
                "Agent alerts",
                NotificationManager.IMPORTANCE_HIGH,
            )
            channel.description = "Needs-you and finished alerts for agent sessions"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                channel.setAllowBubbles(true)
            }
            manager.createNotificationChannel(channel)
        }
        // 13/10: bỏ FGS "watching" — dọn luôn channel thường trú cũ khỏi Settings máy.
        runCatching { manager.deleteNotificationChannel("agent_watch") }
    }

    /**
     * Bubbles có đang được hệ thống cho phép cho kohi không (switch "bubbles" ở Settings
     * đọc cái này để hiện trạng thái thật). Android 11+: quyền bong bóng là PREFERENCE
     * của người dùng — app không tự bật được, chỉ mở được màn cài đặt của hệ thống
     * (giống Messenger). canBubble() của channel phản ánh cả preference cấp app.
     */
    fun bubblesAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val channel = manager.getNotificationChannel(CHANNEL_ALERTS) ?: return false
        return channel.canBubble()
    }

    /** Gửi 1 alert THỬ (đúng đường thật: channel + shortcut + BubbleMetadata) để user
     *  xem bong bóng có nổi không — nút "send test bubble" ở Settings. */
    fun postTestAlert(context: Context) {
        postAlert(
            context,
            AgentAlertKind.Done,
            TEST_PANE,
            "kohi · test",
            "Test bubble — if it floats at the screen edge, bubbles work.",
        )
    }

    fun postAlert(
        context: Context,
        kind: AgentAlertKind,
        pane: String,
        agentName: String,
        text: String,
        quiet: Boolean = false,
    ) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val snapshot = AlertSnapshot(
            quiet = quiet,
            kind = kind,
            name = agentName.ifBlank { pane },
            body = refineAlertText(text).ifBlank {
                if (kind == AgentAlertKind.NeedsYou) "Waiting for your answer" else "Finished"
            },
            at = System.currentTimeMillis(),
            id = snapshotSeq.incrementAndGet(),
        )
        // Alert thật: nội dung mới thay hẳn nội dung cũ, notification trở lại là alert
        // chứ không còn là cái neo im lặng nữa (bookkeeping nằm trong [show]).
        synchronized(lock) {
            val prev = lastAlerts[pane]
            // FCM trùng / push trùng nhịp với guard: cùng pane, cùng nội dung, trong
            // 5 giây là một lần báo. Không chặn là mỗi lần post đẩy thêm một delivery
            // vào SystemUI — nguồn của "2 đầu bubble" trên máy OEM.
            if (isDuplicateAlert(
                    prevKind = prev?.kind,
                    prevBody = prev?.body,
                    prevAt = prev?.at ?: 0L,
                    kind = kind,
                    body = snapshot.body,
                    now = snapshot.at,
                ) && pane in alertedPanes
            ) {
                Log.d(TAG, "bỏ qua alert trùng pane=$pane")
                BubbleDiag.report(context, "alert-dup", pane)
                return
            }
            lastAlerts[pane] = snapshot
            show(context, pane, snapshot, anchored = false)
        }
    }

    /**
     * Dựng (lại) notification của [pane].
     *
     * [anchored] = notification chỉ còn để giữ cửa sổ bubble: không kêu, không rung,
     * subText trung tính. Dùng khi alert vừa hết hiệu lực mà user vẫn đang mở bubble —
     * xoá notification lúc đó là SystemUI dỡ luôn cửa sổ.
     */
    private fun show(
        context: Context,
        pane: String,
        snapshot: AlertSnapshot,
        anchored: Boolean,
    ) {
        ensureChannels(context)
        val name = snapshot.name
        val shortcutId = shortcutIdFor(pane)
        val person = Person.Builder()
            .setName(name)
            .setKey(shortcutId)
            .setImportant(true)
            .build()
        ensureShortcut(context, pane, name, shortcutId, person)

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentIntent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_AGENT_CHAT)
            .setData(Uri.parse("kohi://agent/open/" + Uri.encode(pane)))
            .putExtra(EXTRA_PANE, pane)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        val contentPending = PendingIntent.getActivity(context, pane.hashCode() + 1, contentIntent, flags)

        val body = snapshot.body
        // Im tiếng khi: (a) đây là neo — nó chỉ giữ cửa sổ, kêu thêm là nhiễu; (b) cửa sổ
        // bubble của CHÍNH pane này đang nở trước mặt user — nội dung vẫn phải cập nhật
        // (notification là neo, và vẫn là NEEDS YOU/XONG) nhưng user đang nhìn thẳng vào
        // hội thoại đó, kêu lên chỉ tổ giật mình. Thu gọn thành đầu bubble là kêu lại.
        val silent = anchored || snapshot.quiet || BubblePresence.isVisible(pane)
        // 13/10 (user: "refine thông báo tin nhắn cuối cho thanh lịch hơn"): thay title
        // "✓ XONG · name" bằng notification HỘI THOẠI — tên agent là conversation title,
        // tin cuối là một message trong khung chat (MessagingStyle), trạng thái nằm ở
        // subText nhỏ ("● NEEDS YOU" / "✓ XONG"). Gọn, đúng ngữ cảnh, và vẫn là
        // conversation notification nên bubble giữ nguyên.
        val user = Person.Builder().setName("kohi").build()
        // Mốc thời gian: alert = bây giờ; neo = mốc của chính alert gốc. Dùng "bây giờ"
        // cho neo là mỗi lần hạ cấp, notification nhảy lên đầu shade như tin mới.
        val stamp = if (anchored) snapshot.at else System.currentTimeMillis()
        val style = NotificationCompat.MessagingStyle(user)
            .setConversationTitle(name)
            .addMessage(body, stamp, person)
        val builder = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setShortcutId(shortcutId)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setSubText(
                if (anchored) {
                    "· OPEN"
                } else {
                    when (snapshot.kind) {
                        AgentAlertKind.NeedsYou -> "● NEEDS YOU"
                        AgentAlertKind.Done -> "✓ DONE"
                    }
                },
            )
            // 19/10 (rà soát bubble): neo KHÔNG được autoCancel. Neo là thứ giữ cửa sổ
            // bubble; user bấm vào notification (hoặc action OPEN) mà nó tự huỷ thì
            // SystemUI dỡ luôn cửa sổ đang mở — đúng lỗi "bubble biến mất", chỉ khác
            // đường vào. Dọn neo là việc của [onBubbleClosed].
            .setAutoCancel(!anchored)
            // Báo thật thì phải kêu (mỗi lần báo một lần). Im khi [silent] — xem chỗ tính.
            .setOnlyAlertOnce(silent)
            .setSilent(silent)
            .setShowWhen(true)
            .setWhen(stamp)
            .setContentIntent(contentPending)
            .addAction(R.drawable.ic_notification, "OPEN", contentPending)
            // hideScreenContents cũng phải che preview ở lockscreen, không chỉ FLAG_SECURE.
            .setVisibility(
                if (SettingsRepository.getInstance(context).hideScreenContents.value) {
                    NotificationCompat.VISIBILITY_SECRET
                } else {
                    NotificationCompat.VISIBILITY_PRIVATE
                },
            )
        // Công tắc "bubble window" (20/10): tắt thì notification vẫn y nguyên, chỉ không
        // đính cửa sổ bubble — dùng cho máy mà SystemUI tạo được đầu bubble nhưng không
        // nở nổi activity (đầu bubble thành rác bấm không ăn).
        // quiet = app đang mở: đầu bubble đè lên chính app là lỗi 20/10, chỉ để trong khay.
        val bubbleWindow = SettingsRepository.getInstance(context).bubbleWindowEnabled.value && !snapshot.quiet
        // Alert thường tự hết hạn sau 24h; nếu app không mở lại, notification cũ
        // không nằm trong shade mãi để SystemUI bung bubble lại. Neo giữ cửa sổ
        // bubble thì KHÔNG timeout (xoá neo là dỡ bubble đang mở).
        if (!anchored) builder.setTimeoutAfter(24L * 3600_000L)
        val bubbleMetadata = if (!bubbleWindow) null else runCatching { buildBubbleMetadata(context, pane, shortcutId) }
            .onFailure { error ->
                // Dựng metadata ném lỗi (shortcut không long-lived, id lạ…) thì đường
                // ALERT vẫn phải chạy: notification không có bubble còn hơn không có
                // notification. Đồng thời báo về server vì chỉ ở đây thấy được.
                Log.w(TAG, "bubble metadata lỗi pane=$pane", error)
                BubbleDiag.report(
                    context,
                    "bubble-meta-error",
                    pane,
                    error.javaClass.simpleName + ": " + (error.message ?: ""),
                )
            }
            .getOrNull()
        if (bubbleMetadata != null) builder.setBubbleMetadata(bubbleMetadata)
        runCatching {
            NotificationManagerCompat.from(context).notify(pane, ALERT_ID, builder.build())
            // Neo và alert loại trừ nhau: một pane hoặc đang báo, hoặc chỉ còn giữ cửa
            // sổ bubble. Bookkeeping ở đây để hai tập không bao giờ chồng nhau.
            if (anchored) {
                alertedPanes -= pane
                anchoredPanes += pane
            } else {
                anchoredPanes -= pane
                alertedPanes += pane
            }
        }.onFailure {
            // NMS từ chối (thiếu quyền, bubble sai luật…) — nuốt lỗi nhưng để lại
            // vết trong logcat, đừng câm như đã từng (mutable PendingIntent, 13/10).
            Log.w(TAG, "notify failed pane=$pane", it)
        }
        // Chẩn đoán: notification ĐÃ nằm trong shade chưa, và BubbleMetadata mà hệ
        // thống thật sự nhận có mang shortcut id không. Đọc lại từ NotificationManager
        // chứ không tin builder: nếu compat không đẩy được shortcut id xuống thì đây
        // là chỗ duy nhất thấy được (máy user không có adb).
        val posted = runCatching {
            NotificationManagerCompat.from(context).activeNotifications
                .firstOrNull { it.tag == pane && it.id == ALERT_ID }
                ?.notification
        }.getOrNull()
        val bubbleInfo = when {
            !bubbleWindow -> "disabled"
            // notify() là bất đồng bộ: đọc lại ngay thường chưa thấy dù nó vẫn hiện bình
            // thường (log 27/10 01:56 ghi "no-notification" nhưng bubble vẫn mở). Ghi đúng
            // là "chưa thấy", đừng đọc như lỗi.
            posted == null -> "not-listed-yet"
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> "pre-q"
            posted.bubbleMetadata == null -> "no-meta"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                if (posted.bubbleMetadata!!.shortcutId != null) "meta-sid" else "meta-no-sid"
            else -> "meta-q"
        }
        BubbleDiag.report(
            context,
            if (anchored) "alert-anchor" else "alert",
            pane,
            "shortcut=${shortcutExists(context, shortcutId)} bubble=$bubbleInfo",
        )
    }

    /**
     * Alert của [pane] hết hiệu lực (agent rời Blocked/Done, hoặc phiên biến mất).
     *
     * Cửa sổ bubble của pane đang mở thì KHÔNG được xoá notification: notification
     * là cái neo của cửa sổ, xoá nó là SystemUI dỡ luôn bubble user đang trả lời.
     * Đây đúng là lỗi "bubble biến mất sau khi chat phản hồi lại": Blocked→Working
     * xảy ra ngay khi user vừa gửi câu trả lời, tracker bắn Cancel, notification
     * biến mất kéo theo cả cửa sổ. Thay vào đó hạ notification xuống dạng NEO im
     * lặng; cửa sổ đóng thì [onBubbleClosed] dọn nốt.
     */
    fun cancel(context: Context, pane: String) = synchronized(lock) {
        alertedPanes -= pane
        val snapshot = lastAlerts[pane]
        val bubbleOpen = BubblePresence.isOpen(pane)
        when (alertExit(bubbleOpen, notificationLive(context, pane), snapshot != null)) {
            AlertExit.Anchor -> {
                // Đọc lại cửa sổ NGAY TRONG khoá: cửa sổ có thể vừa đóng xong (onDestroy
                // trên main thread không chờ khoá này). Dựng neo lúc đó là tạo ra
                // notification "· ĐANG MỞ" không có cửa sổ nào và không ai dọn nữa.
                if (snapshot != null && BubblePresence.isOpen(pane)) {
                    show(context, pane, snapshot, anchored = true)
                } else {
                    clear(context, pane)
                }
            }
            // Neo sống tiếp nhưng không dựng lại được nội dung (process vừa restart):
            // vẫn phải nhớ để [onBubbleClosed] dọn lúc cửa sổ đóng.
            AlertExit.Leave -> anchoredPanes += pane
            AlertExit.Cancel -> clear(context, pane)
        }
    }

    /**
     * Dọn alert cũ hơn [maxAgeMs] còn sót trong shade (process trước, app không mở
     * lại). Không đụng bubble đang mở vì notification là neo của cửa sổ.
     */
    fun cancelStale(context: Context, maxAgeMs: Long = 24L * 3600_000L) = synchronized(lock) {
        val now = System.currentTimeMillis()
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
            for (status in manager.activeNotifications) {
                if (status.notification.channelId != CHANNEL_ALERTS) continue
                val pane = status.tag ?: continue
                if (now - status.postTime > maxAgeMs && !BubblePresence.isOpen(pane)) {
                    clear(context, pane)
                }
            }
        }.onFailure { Log.w(TAG, "cancelStale active scan failed", it) }
        // lastAlerts trong process (notification có thể đã bị SystemUI gỡ khỏi active).
        for ((pane, snap) in lastAlerts.toList()) {
            if (now - snap.at > maxAgeMs && !BubblePresence.isOpen(pane)) clear(context, pane)
        }
    }

    /** Xoá hẳn notification của [pane] và quên mọi trạng thái của nó. */
    private fun clear(context: Context, pane: String) {
        anchoredPanes -= pane
        lastAlerts -= pane
        runCatching { NotificationManagerCompat.from(context).cancel(pane, ALERT_ID) }
    }

    /** Notification của [pane] còn sống trong hệ thống không (đã bị user vuốt mất chưa). */
    private fun notificationLive(context: Context, pane: String): Boolean = runCatching {
        NotificationManagerCompat.from(context).activeNotifications
            .any { it.tag == pane && it.id == ALERT_ID }
        // Không đọc được thì mặc định là CÒN: giữ nguyên hành vi chống mất bubble,
        // chỉ tệ hơn ở nhánh hiếm (user vuốt mất rồi mà ta vẫn dựng lại).
    }.getOrDefault(true)

    /**
     * Cửa sổ bubble của [pane] vừa đóng hẳn (gọi từ `AgentBubbleActivity.onDestroy`).
     *
     * 20/10 — đảo lại luật sở hữu: TRƯỚC đây notification chỉ bị xoá khi nó đang là
     * neo, còn alert thật thì để lại "cho user thấy". Sai cả hai chiều: (a) alert
     * user vừa đọc trong bubble vẫn treo trong shade (đọc rồi mà vẫn báo), (b) xoá
     * notification trong lúc cửa sổ đang đóng/đang mở là SystemUI dỡ cửa sổ hoặc để
     * lại một đầu bubble mồ côi — bấm vào không ra gì. Giờ cửa sổ là chủ sở hữu:
     * cửa sổ CUỐI CÙNG của pane đóng thì notification của pane đi theo, không phân
     * biệt alert hay neo. Alert mới (agent còn chờ) sẽ tự post lại notification mới.
     */
    fun onBubbleClosed(context: Context, pane: String) {
        val app = context.applicationContext
        val postedId = synchronized(lock) { lastAlerts[pane]?.id }
        // Không dọn ngay trong onDestroy — xem [CLOSE_GRACE_MS].
        main.postDelayed({ clearIfStillClosed(app, pane, postedId) }, CLOSE_GRACE_MS)
    }

    /**
     * Dọn notification của [pane] SAU khi cửa sổ đóng, nếu tới lúc đó vẫn không có
     * cửa sổ nào cho pane này và cũng chưa có alert mới hơn [postedId].
     */
    private fun clearIfStillClosed(context: Context, pane: String, postedId: Long?) = synchronized(lock) {
        if (BubblePresence.isOpen(pane)) {
            Log.d("AgentNotifier", "bubble đóng nhưng cửa sổ mới đã mở lại pane=$pane")
            return@synchronized
        }
        if (postedId != null && lastAlerts[pane]?.id != postedId) {
            // Alert mới tới trong nhịp chờ: nó là thông báo mới, không phải thứ user vừa đóng.
            return@synchronized
        }
        clear(context, pane)
    }

    /**
     * Dọn mọi alert của agent (user về app — UI đầy đủ đã hiện trạng thái).
     *
     * [force] = true dùng khi app vào foreground: huỷ thẳng notification, để SystemUI
     * dỡ bubble theo đúng cơ chế chuẩn. Không cần app tự `finishAndRemoveTask`.
     * [force] = false giữ nguyên logic hạ alert thành neo nếu bubble còn mở.
     */
    fun cancelAll(context: Context, force: Boolean = false) = synchronized(lock) {
        for (pane in alertedPanes.toList()) {
            if (force) clear(context, pane) else cancel(context, pane)
        }
        // alertedPanes là bộ nhớ process. Process chết rồi mở lại thì set rỗng,
        // các notification cũ vẫn nằm trong shade — quét active notifications để dọn.
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
            for (status in manager.activeNotifications) {
                if (status.notification.channelId != CHANNEL_ALERTS) continue
                val tag = status.tag ?: continue
                if (force) clear(context, tag) else cancel(context, tag)
            }
        }.onFailure { Log.w("AgentNotifier", "cancelAll active scan failed", it) }
    }

    /**
     * Tạo sẵn shortcut cho MỌI pane đang thấy trong /state (gọi mỗi nhịp poll).
     *
     * Vì sao không đợi tới lúc post alert mới push: SystemUI dựng bubble ngay khi
     * notification xuất hiện, và nó tra shortcut của notification lúc đó. Shortcut
     * vừa push xong trong cùng một nhịp là đường đua; tạo sẵn từ lúc pane còn đang
     * chạy thì lúc alert nổ, shortcut đã nằm đó từ lâu.
     */
    fun primeShortcuts(context: Context, panes: List<Pair<String, String>>) {
        for ((pane, name) in panes) {
            if (pane.isBlank()) continue
            val shortcutId = shortcutIdFor(pane)
            if (shortcutExists(context, shortcutId)) continue
            val person = Person.Builder()
                .setName(name.ifBlank { pane })
                .setKey(shortcutId)
                .setImportant(true)
                .build()
            ensureShortcut(context, pane, name, shortcutId, person, retry = false)
        }
    }

    /** Dynamic shortcut id — chỉ [a-zA-Z0-9._] được phép. */
    private fun shortcutIdFor(pane: String): String =
        "agent_" + pane.map { if (it.isLetterOrDigit() || it == '_' || it == '.') it else '_' }
            .joinToString("")

    /** Nhãn đã push cho từng shortcut trong process này (null = chưa biết). */
    private val shortcutLabels = ConcurrentHashMap<String, String>()

    /** Lần push gần nhất của từng shortcut — để biết cái nào cũ nhất khi phải dọn chỗ. */
    private val shortcutPushedAt = ConcurrentHashMap<String, Long>()

    /**
     * Metadata bubble của notification theo đúng Android conversation-bubble API.
     *
     * API 30+: [NotificationCompat.BubbleMetadata.Builder] nhận shortcutId. SystemUI
     * tự lấy intent từ shortcut và tự dựng ActivityOptions; app không can thiệp BAL,
     * không tự tạo task. API 29 vẫn dùng constructor PendingIntent vì chưa có
     * shortcut-based builder.
     *
     * Shortcut phải tồn tại trước khi post notification. Thiếu shortcut thì trả null
     * để notification vẫn nổ dạng thường, thay vì tạo một bubble rỗng.
     */
    private fun buildBubbleMetadata(
        context: Context,
        pane: String,
        shortcutId: String,
    ): NotificationCompat.BubbleMetadata? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        if (!shortcutExists(context, shortcutId)) {
            BubbleDiag.report(context, "bubble-no-shortcut", pane)
            return null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return NotificationCompat.BubbleMetadata.Builder(shortcutId)
                .setDesiredHeight(BUBBLE_DESIRED_HEIGHT_DP)
                .build()
        }
        // API 29 fallback: bubble PendingIntent phải mutable.
        val bubbleIntent = Intent(context, AgentBubbleActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("kohi://agent/bubble/" + Uri.encode(pane)))
            .putExtra(EXTRA_PANE, pane)
        val bubblePending = PendingIntent.getActivity(
            context,
            pane.hashCode(),
            bubbleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.BubbleMetadata
            .Builder(bubblePending, IconCompat.createWithResource(context, R.drawable.ic_notification))
            .setDesiredHeight(BUBBLE_DESIRED_HEIGHT_DP)
            .build()
    }

    /**
     * Bảo đảm shortcut của [pane] TỒN TẠI và đúng nhãn. Đây là đường sống của bubble.
     *
     * AOSP nở bubble bằng **intent của shortcut**, không dùng PendingIntent trong
     * BubbleMetadata: xem `BubbleTaskViewHelper.onInitialized` —
     * `mTaskView.startShortcutActivity(mBubble.getShortcutInfo(), …)` khi bubble có
     * shortcut id (bubble nào tạo bằng `setShortcutId` cũng vậy). Shortcut không tra
     * được thì `ShortcutInfo` là null và lời gọi đó KHÔNG LÀM GÌ: cửa sổ bubble mở
     * ra trống, bấm vào không thấy gì, rồi tự đóng. Đúng lỗi user báo 20/10
     * ("ấn lên và nó không hiện gì").
     * (libs/WindowManager/Shell/src/com/android/wm/shell/bubbles/BubbleTaskViewHelper.java)
     *
     * Bản trước push shortcut ở MỖI lần notify. Sai: `ShortcutManager` rate-limit
     * ~10 lần/30 giây và vượt thì bỏ IM LẶNG (không exception). Một phiên agent đổi
     * Blocked↔Working vài nhịp dồn dập là hết quota; cú push cho pane MỚI rơi đúng
     * lúc đó → không có shortcut → bubble chết. Vì vậy: chỉ push khi THIẾU hoặc khi
     * nhãn đổi, dọn chỗ trước khi push, và thử lại một nhịp sau nếu vẫn chưa thấy.
     */
    private fun ensureShortcut(
        context: Context,
        pane: String,
        agentName: String,
        shortcutId: String,
        person: Person,
        retry: Boolean = true,
    ) {
        val label = agentName.ifBlank { pane }.take(40)
        val known = shortcutLabels[shortcutId]
        val exists = shortcutExists(context, shortcutId)
        if (exists && (known == null || known == label)) {
            // Đã có sẵn và nhãn không đổi (kể cả sau khi process restart) — không push.
            shortcutLabels.putIfAbsent(shortcutId, label)
            return
        }
        repeat(2) { attempt ->
            makeRoomForShortcut(context, shortcutId)
            val ok = runCatching {
                ShortcutManagerCompat.pushDynamicShortcut(
                    context,
                    buildShortcut(context, pane, label, shortcutId, person),
                )
                true
            }.getOrElse { error ->
                Log.w(TAG, "push shortcut lỗi pane=$pane (lần ${attempt + 1})", error)
                false
            }
            if (ok) {
                shortcutLabels[shortcutId] = label
                shortcutPushedAt[shortcutId] = SystemClock.elapsedRealtime()
                // Push "thành công" mà vẫn không tra được = rơi vào rate-limit im lặng.
                if (retry && !shortcutExists(context, shortcutId)) {
                    Log.w(TAG, "shortcut pane=$pane chưa thấy sau push — hẹn thử lại")
                    main.postDelayed({
                        if (notificationLive(context, pane)) {
                            ensureShortcut(context, pane, agentName, shortcutId, person, retry = false)
                        }
                    }, SHORTCUT_RETRY_MS)
                }
                return
            }
        }
        Log.w(TAG, "KHÔNG push được shortcut pane=$pane — bubble sẽ không nở được")
    }

    private fun buildShortcut(
        context: Context,
        pane: String,
        label: String,
        shortcutId: String,
        person: Person,
    ): ShortcutInfoCompat {
        val bubbleIntent = Intent(context, AgentBubbleActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            // Data URI: chính intent NÀY mở cửa sổ bubble, và document task được khớp
            // bằng filterEquals — thiếu data thì mọi pane là cùng một "document" và
            // task của pane cũ bị mở lại cho pane mới.
            .setData(Uri.parse("kohi://agent/bubble/" + Uri.encode(pane)))
            .putExtra(EXTRA_PANE, pane)
        return ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(label.take(16))
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(bubbleIntent)
            .setPerson(person)
            .setLongLived(true)
            .setCategories(setOf("android.shortcut.conversation"))
            .build()
    }

    /** Shortcut dynamic của app còn không (không đọc được thì coi như THIẾU để push lại). */
    private fun shortcutExists(context: Context, shortcutId: String): Boolean = runCatching {
        // ShortcutManager là API 25; minSdk 24. Dưới 25 thì không có shortcut nào để
        // kiểm (và cũng không có bubble — BubbleMetadata là API 29).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return@runCatching false
        context.getSystemService(ShortcutManager::class.java)
            ?.dynamicShortcuts
            // Shortcut do [buildShortcut] tạo luôn có setLongLived(true) (bắt buộc cho
            // bubble), nên chỉ cần biết id có tồn tại — SDK không phơi isLongLived().
            ?.any { it.id == shortcutId } == true
    }.getOrDefault(false)

    /**
     * Dọn chỗ trước khi push: ShortcutManager chỉ giữ ~15 shortcut dynamic, quá thì
     * nó tự đá cái rank thấp nhất ra — mà mọi shortcut của kohi cùng rank 0, nên nó
     * có thể đá đúng cái đang nuôi một bubble sống. Chủ động bỏ những cái KHÔNG còn
     * notification nào trước, cũ nhất trước.
     */
    private fun makeRoomForShortcut(context: Context, keepId: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        val max = runCatching { manager.maxShortcutCountPerActivity }.getOrDefault(0)
        if (max <= 1) return
        val dynamic = runCatching { manager.dynamicShortcuts }.getOrNull().orEmpty()
        if (dynamic.size < max - 1) return
        val live = liveShortcutIds(context) + keepId
        val removable = dynamic
            .filter { it.id !in live }
            .sortedBy { shortcutPushedAt[it.id] ?: Long.MIN_VALUE }
        val excess = dynamic.size - (max - 2)
        if (excess <= 0 || removable.isEmpty()) return
        val victims = removable.take(excess).map { it.id }
        runCatching { ShortcutManagerCompat.removeLongLivedShortcuts(context, victims) }
            .onFailure { Log.w(TAG, "dọn shortcut lỗi", it) }
        victims.forEach { shortcutLabels.remove(it); shortcutPushedAt.remove(it) }
        Log.d(TAG, "dọn ${victims.size} shortcut cũ để lấy chỗ")
    }

    /** Shortcut id của các pane đang có notification sống (không được dọn). */
    private fun liveShortcutIds(context: Context): Set<String> = runCatching {
        // Notification.getChannelId là API 26 (bubble cũng chỉ có từ 29) — dưới 26
        // không có gì để giữ chỗ.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return@runCatching emptySet()
        NotificationManagerCompat.from(context).activeNotifications
            .filter { it.notification.channelId == CHANNEL_ALERTS }
            .mapNotNull { it.tag }
            .map(::shortcutIdFor)
            .toSet()
    }.getOrDefault(emptySet())
}

const val ACTION_OPEN_AGENT_CHAT = "com.jossephus.chuchu.action.OPEN_AGENT_CHAT"
