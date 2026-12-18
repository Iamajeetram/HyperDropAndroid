package com.xtremeagapps.hyperdrop.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.xtremeagapps.hyperdrop.model.NetworkDiagnostics
import java.net.Inet4Address
import java.net.NetworkInterface

class NetworkDiagnosticsManager(private val context: Context) {

    fun inspect(
        isHotspotActive: Boolean = false,
        hotspotSsid: String = "",
        hotspotPassword: String = ""
    ): NetworkDiagnostics {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

        var isVpn = false
        var frequencyMhz = 0
        var activeWifiNetwork: Network? = null

        for (network in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                isVpn = true
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                activeWifiNetwork = network
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val info = caps.transportInfo as? WifiInfo
                    if (info != null && info.frequency > 0) {
                        frequencyMhz = info.frequency
                    }
                }
            }
        }

        // CRITICAL FIX: When connected to an Offline Hotspot (no internet) while 4G/5G Mobile Data is ON,
        // Android routes traffic over 4G unless we explicitly bind sockets to the Wi-Fi network!
        try {
            if (activeWifiNetwork != null && !isVpn) {
                cm.bindProcessToNetwork(activeWifiNetwork)
            } else {
                cm.bindProcessToNetwork(null)
            }
        } catch (_: Exception) {
        }

        if (frequencyMhz == 0) {
            @Suppress("DEPRECATION")
            val legacyFreq = wm.connectionInfo?.frequency ?: 0
            if (legacyFreq > 0) frequencyMhz = legacyFreq
        }

        val (ifaceName, localIp) = findBestWifiOrHotspotIpv4(preferApInterface = isHotspotActive)
        val detectedHotspot = isHotspotActive || isApInterfaceName(ifaceName)
        val is5Ghz = frequencyMhz >= 5000 || detectedHotspot

        val warnings = mutableListOf<String>()
        if (isVpn) {
            warnings += "VPN ON hai — local transfer slow ya block ho sakta hai. Transfer ke liye VPN temporarily OFF karein."
        }
        if (localIp != "0.0.0.0" && !detectedHotspot && frequencyMhz in 2400..2500) {
            warnings += "2.4 GHz Wi-Fi connected hai (max ~10 MB/s). Full speed ke liye 5 GHz Wi-Fi ya Nearby P2P use karein."
        }

        return NetworkDiagnostics(
            localIp = localIp,
            wifiFrequencyMhz = frequencyMhz,
            is5Ghz = is5Ghz,
            isVpnActive = isVpn,
            isHotspotActive = detectedHotspot,
            hotspotSsid = hotspotSsid,
            hotspotPassword = hotspotPassword,
            warnings = warnings
        )
    }

    private fun isApInterfaceName(name: String): Boolean {
        val n = name.lowercase()
        return n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap") || n.contains("p2p")
    }

    private fun findBestWifiOrHotspotIpv4(preferApInterface: Boolean): Pair<String, String> {
        val candidates = mutableListOf<Pair<String, String>>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name.lowercase()
                val isAllowedLan = name.startsWith("wlan") ||
                    name.startsWith("ap") ||
                    name.startsWith("swlan") ||
                    name.startsWith("softap") ||
                    name.startsWith("p2p") ||
                    name.startsWith("eth") ||
                    name.startsWith("rndis")
                if (!isAllowedLan) continue

                for (addr in ni.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            candidates += name to ip
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        if (candidates.isEmpty()) return "" to "0.0.0.0"

        if (preferApInterface) {
            candidates.firstOrNull { (name, _) -> isApInterfaceName(name) }?.let { return it }
        }
        candidates.firstOrNull { (name, _) -> name.startsWith("wlan") }?.let { return it }
        return candidates.first()
    }
}
