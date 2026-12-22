package com.jossephus.chuchu.service.ssh

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.InetAddress
import java.net.NetworkInterface

class TailscaleStatusChecker(
    private val context: Context,
) {
    /**
     * Returns true if the device appears to be on a Tailscale network.
     * Checks for a Tailscale IP (100.64.0.0/10 or fd7a:115c:a1e0::/48) via network interfaces
     * first, then checks `LinkProperties.linkAddresses` on `TRANSPORT_VPN` networks so
     * non-Tailscale VPNs (AdGuard, WireGuard, corporate VPNs) do not trigger false positives.
     */
    fun isActive(): Boolean {
        if (tailnetAddress() != null) return true
        return hasTailscaleVpnTransport()
    }

    private fun hasTailscaleVpnTransport(): Boolean = findTailscaleVpnAddress() != null

    @Suppress("DEPRECATION")
    private fun findTailscaleVpnAddress(): String? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val networks = LinkedHashSet<Network>()
        connectivity.activeNetwork?.let { networks.add(it) }
        runCatching { connectivity.allNetworks }.getOrNull()?.let { networks.addAll(it) }

        for (network in networks) {
            val capabilities = connectivity.getNetworkCapabilities(network) ?: continue
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val props = connectivity.getLinkProperties(network) ?: continue
            val match = props.linkAddresses.firstOrNull { isTailnetIp(it.address) } ?: continue
            val iface = props.interfaceName ?: "vpn"
            val host = match.address.hostAddress ?: continue
            return "$iface $host"
        }
        return null
    }

    /** "iface ip" của interface đang mang địa chỉ tailnet, null nếu không có. */
    fun tailnetAddress(): String? {
        val fromInterfaces =
            try {
                NetworkInterface.getNetworkInterfaces()
                    ?.toList()
                    ?.firstNotNullOfOrNull { iface ->
                        iface.inetAddresses?.toList()?.firstOrNull { isTailnetIp(it) }?.let { "${iface.name} ${it.hostAddress}" }
                    }
            } catch (_: Exception) {
                null
            }
        return fromInterfaces ?: findTailscaleVpnAddress()
    }

    companion object {
        fun isTailnetIp(addr: InetAddress): Boolean {
            if (addr.isLoopbackAddress) return false
            val bytes = addr.address ?: return false
            return when (bytes.size) {
                // Tailscale CGNAT IPv4: 100.64.0.0/10
                4 -> {
                    val b0 = bytes[0].toInt() and 0xFF
                    val b1 = bytes[1].toInt() and 0xFF
                    b0 == 100 && b1 in 64..127
                }
                // Tailscale IPv6 ULA: fd7a:115c:a1e0::/48
                16 -> {
                    bytes[0] == 0xFD.toByte() &&
                        bytes[1] == 0x7A.toByte() &&
                        bytes[2] == 0x11.toByte() &&
                        bytes[3] == 0x5C.toByte() &&
                        bytes[4] == 0xA1.toByte() &&
                        bytes[5] == 0xE0.toByte()
                }
                else -> false
            }
        }
    }
}
