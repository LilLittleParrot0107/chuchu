package com.jossephus.chuchu.service.agents

import android.content.Context
import android.util.Log
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * Nhật ký CHẨN ĐOÁN của bubble, gửi thẳng về qsrv (`POST /diag`).
 *
 * Vì sao có file này (20/10): ba lỗi bubble liên tiếp sửa mà không hết, mà máy user
 * không bật adb nên không có logcat, không có `dumpsys`. Đoán tiếp thì chỉ tốn thời
 * gian của cả hai bên — nên app tự khai: cửa sổ bubble có được tạo không, tạo xong
 * có sống tới `onResume` không, shortcut của pane có tồn tại lúc post alert không.
 * Ba câu đó tách được "activity không chạy" khỏi "chạy mà không hiện" — hai bệnh
 * khác hẳn nhau về cách sửa.
 *
 * Chỉ gửi khi app đã cấu hình `queueUrl`; lỗi mạng thì im (không được phép làm hỏng
 * đường alert chính). Gỡ cùng lúc với endpoint `/diag` bên qsrv khi đã tìm ra bệnh.
 */
internal object BubbleDiag {
    private const val TAG = "BubbleDiag"

    private val io = Executors.newSingleThreadExecutor()

    @Volatile private var appVersion: String? = null

    fun report(context: Context, event: String, pane: String? = null, detail: String = "") {
        val app = context.applicationContext
        val settings = SettingsRepository.getInstance(app)
        val base = settings.queueUrl.value.trim().trimEnd('/')
        if (base.isBlank()) return
        if (appVersion == null) {
            appVersion = runCatching {
                app.packageManager.getPackageInfo(app.packageName, 0).versionName
            }.getOrNull() ?: "?"
        }
        val body = JSONObject()
            .put("event", event)
            .put("pane", pane ?: "")
            .put("detail", detail.take(300))
            .put("ver", appVersion)
            .toString()
        val token = settings.queueToken.value.trim()
        io.execute {
            runCatching {
                val conn = TailnetHttp.open(URL("$base/diag")).apply {
                    requestMethod = "POST"
                    connectTimeout = 2_500
                    readTimeout = 2_500
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    if (token.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer $token")
                    }
                }
                conn.outputStream.use { it.write(body.toByteArray()) }
                val code = conn.responseCode
                if (code !in 200..299) Log.w(TAG, "diag HTTP $code ($event)")
                conn.disconnect()
            }.onFailure { Log.w(TAG, "diag lỗi ($event): ${it.message}") }
        }
    }
}
