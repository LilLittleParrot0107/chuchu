package com.jossephus.chuchu.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jossephus.chuchu.service.agents.AgentNotifier

/**
 * Chỉ tồn tại trong bản DEBUG (20/10): bắn một alert thử để kiểm tra đường bubble
 * trên emulator mà không phải đi qua UI Settings.
 *
 *     adb shell am broadcast -n com.jossephus.chuchu/.debug.DebugBubbleReceiver \
 *         -a com.jossephus.chuchu.DEBUG_BUBBLE
 *
 * Bản release không có file này (source set src/debug).
 */
class DebugBubbleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AgentNotifier.postTestAlert(context)
    }
}
