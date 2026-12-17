package com.xtremeagapps.hyperdrop.network

import android.content.Context
import android.net.ConnectivityManager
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

        val allNetworks = cm.allNetworks
        for (network in allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                isVpn = true
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val info = caps.transportInfo as? WifiInfo
                    if (info != null && info.frequency > 0) {
                        frequencyMhz = info.frequency
                    }
                }
            }
        }

        if (frequencyMhz == 0) {
            @Suppress("DEPRECATION")
            val legacyFreq = wm.connectionInfo?.frequency ?: 0
            if (legacyFreq > 0) frequencyMhz = legacyFreq
        }

        val localIp = findBestLanIpv4(preferApInterface = isHotspotActive)
        val is5Ghz = frequencyMhz >= 5000 || isHotspotActive

        val warnings = mutableListOf<String>()
        if (isVpn) {
            warnings += "VPN active hai — Local LAN speed slow ya block ho sakti hai. Transfer ke liye VPN temporarily off karein."
        }
        if (!isHotspotActive && frequencyMhz in 2400..2500) {
            warnings += "Phone 2.4 GHz Wi-Fi par hai (max ~10 MB/s). Full speed ke liye 5 GHz Wi-Fi ya Offline Hotspot use karein."
        }
        if (localIp == "0.0.0.0") {
            warnings += "Koi local Wi-Fi ya Hotspot IP nahi mila. Wi-Fi connect karein ya Offline Hotspot start karein."
        }

        return NetworkDiagnostics(
            localIp = localIp,
            wifiFrequencyMhz = frequencyMhz,
            is5Ghz = is5Ghz,
            isVpnActive = isVpn,
            isHotspotActive = isHotspotActive,
            hotspotSsid = hotspotSsid,
            hotspotPassword = hotspotPassword,
            warnings = warnings
        )
    }

    /**
     * Finds the true local LAN or Hotspot IPv4 address while explicitly skipping
     * VPN tunnels (tun*, wg*, ppp*) and loopback interfaces.
     */
    private fun findBestLanIpv4(preferApInterface: Boolean): String {
        val candidates = mutableListOf<Pair<String, String>>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name.lowercase()
                if (name.startsWith("tun") || name.startsWith("wg") || name.startsWith("ppp") || name.startsWith("rmnet")) {
                    continue
                }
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

        if (candidates.isEmpty()) return "0.0.0.0"

        if (preferApInterface) {
            candidates.firstOrNull { (name, _) ->
                name.contains("ap") || name.contains("swlan") || name.contains("p2p")
            }?.let { return it.second }
        }

        candidates.firstOrNull { (name, _) -> name.startsWith("wlan") }?.let { return it.second }
        return candidates.first().second
    }
}
