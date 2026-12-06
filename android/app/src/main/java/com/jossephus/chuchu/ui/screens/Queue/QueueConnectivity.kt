package com.jossephus.chuchu.ui.screens.Queue

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

private const val NET_TAG = "QueueConnectivity"

/**
 * Nghe mạng ở tầng UI rồi đẩy vào QueueViewModel. VM không giữ NetworkCallback
 * (không rò sau khi VM chết, unit-test được). Dùng chung cho màn Queue đầy đủ
 * và bubble — trước đây bubble hard-code setOnline(true) nên offline vẫn poll.
 */
@Composable
internal fun ObserveQueueConnectivity(vm: QueueViewModel) {
    val context = LocalContext.current.applicationContext
    DisposableEffect(context, vm) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm == null) {
            vm.setOnline(true)
            onDispose {}
        } else {
            fun currentOnline(excluding: Network? = null): Boolean {
                val net = cm.activeNetwork?.takeIf { it != excluding } ?: return false
                val caps = cm.getNetworkCapabilities(net) ?: return false
                return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
            vm.setOnline(currentOnline())
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val caps = cm.getNetworkCapabilities(network)
                    vm.setOnline(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: currentOnline())
                }

                override fun onLost(network: Network) {
                    // Mất một mạng chưa chắc mất hết (wifi rớt còn mobile), nhưng bỏ qua chính
                    // network vừa mất để tránh race cm.activeNetwork vẫn trả lại nó.
                    vm.setOnline(currentOnline(excluding = network))
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val hasNet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    vm.setOnline(if (network == cm.activeNetwork) hasNet else (hasNet || currentOnline()))
                }
            }
            runCatching { cm.registerDefaultNetworkCallback(cb) }
                .onFailure { Log.w(NET_TAG, "registerDefaultNetworkCallback failed", it) }
            onDispose {
                runCatching { cm.unregisterNetworkCallback(cb) }
                    .onFailure { Log.w(NET_TAG, "unregisterNetworkCallback failed", it) }
            }
        }
    }
}
