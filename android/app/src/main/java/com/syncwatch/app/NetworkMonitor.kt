package com.syncwatch.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * 默认网络状态去重追踪器（纯 Kotlin，便于单元测试）。
 */
class NetworkStateTracker {
    private var current: String? = null

    fun onState(label: String): String? {
        val prev = current
        if (prev == null) {
            current = label
            return "init=$label"
        }
        if (prev == label) return null
        current = label
        return "$prev -> $label"
    }
}

/**
 * 把传输能力布尔组合映射为简洁标签：wifi / cellular / ethernet / vpn+wifi / none 等。
 */
fun describeTransports(
    hasWifi: Boolean,
    hasCellular: Boolean,
    hasEthernet: Boolean,
    hasVpn: Boolean,
    hasNetwork: Boolean
): String {
    if (!hasNetwork) return "none"
    val base = when {
        hasWifi -> "wifi"
        hasEthernet -> "ethernet"
        hasCellular -> "cellular"
        else -> "other"
    }
    if (!hasVpn) return base
    return if (base == "other") "vpn" else "vpn+$base"
}

/**
 * 监听系统默认网络变化并写入诊断日志（复用已有 ACCESS_NETWORK_STATE，不新增权限）。
 */
class NetworkMonitor(context: Context, private val diagnostics: DiagnosticLog) {
    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val lock = Any()
    private val tracker = NetworkStateTracker()
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            recordCurrent(network, null)
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            recordCurrent(network, networkCapabilities)
        }

        override fun onLost(network: Network) {
            val manager = cm ?: return
            // 切网时新网络可能先触发 onAvailable、旧网络后触发 onLost；
            // 重新查 activeNetwork 避免把刚切好的蜂窝网络误记成 none。
            val active = manager.activeNetwork
            if (active == null || active == network) {
                emitLabel("none")
            } else {
                emitLabel(labelFor(manager.getNetworkCapabilities(active)))
            }
        }
    }

    fun start() {
        val manager = cm ?: return
        val activeCaps = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) }
        emitLabel(labelFor(activeCaps))
        synchronized(lock) {
            if (registered) return
            try {
                manager.registerDefaultNetworkCallback(callback)
                registered = true
            } catch (e: Exception) {
                diagnostics.event("network", "monitor register failed: ${e.message ?: "unknown"}")
            }
        }
    }

    fun stop() {
        val manager = cm ?: return
        synchronized(lock) {
            if (!registered) return
            registered = false
            try {
                manager.unregisterNetworkCallback(callback)
            } catch (_: Exception) {
            }
        }
    }

    private fun recordCurrent(network: Network, caps: NetworkCapabilities?) {
        val manager = cm ?: return
        val active = manager.activeNetwork
        val targetCaps = when {
            active == null -> caps
            active == network -> caps ?: manager.getNetworkCapabilities(active)
            else -> manager.getNetworkCapabilities(active)
        }
        emitLabel(labelFor(targetCaps))
    }

    private fun emitLabel(label: String) {
        val line = synchronized(lock) { tracker.onState(label) } ?: return
        diagnostics.event("network", line)
    }

    private fun labelFor(caps: NetworkCapabilities?): String {
        if (caps == null) return "none"
        return describeTransports(
            hasWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            hasCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
            hasEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
            hasVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
            hasNetwork = true
        )
    }
}
