package com.xtremeagapps.hyperdrop.network

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Manages Android's offline LocalOnlyHotspot so iOS, macOS, Windows, and Android devices
 * can connect directly over high-speed local Wi-Fi without any router or internet.
 */
class LocalHotspotManager(context: Context) {

    data class HotspotCredentials(
        val ssid: String,
        val password: String
    ) {
        /** Standard Wi-Fi QR format supported natively by iOS Camera, Android Camera & Windows. */
        val wifiQrPayload: String
            get() = "WIFI:T:WPA;S:$ssid;P:$password;;"
    }

    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    @SuppressLint("MissingPermission")
    fun startHotspot(
        onStarted: (HotspotCredentials) -> Unit,
        onError: (String) -> Unit
    ) {
        if (reservation != null) {
            extractCredentials(reservation!!)?.let(onStarted)
            return
        }

        try {
            wifiManager.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
                        reservation = res
                        val creds = extractCredentials(res)
                        if (creds != null) {
                            onStarted(creds)
                        } else {
                            onError("Hotspot started, lekin SSID/Password read nahi ho paya.")
                        }
                    }

                    override fun onStopped() {
                        reservation = null
                    }

                    override fun onFailed(reason: Int) {
                        reservation = null
                        val msg = when (reason) {
                            ERROR_NO_CHANNEL -> "No free Wi-Fi channel available."
                            ERROR_INCOMPATIBLE_MODE -> "Regular Mobile Hotspot ya Wi-Fi Direct pehle se ON hai — use band karein."
                            ERROR_TETHERING_DISALLOWED -> "Hotspot tethering is device/policy par disabled hai."
                            else -> "Hotspot start fail hua (code=$reason). Nearby Wi-Fi / Location permission check karein."
                        }
                        onError(msg)
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (se: SecurityException) {
            onError("Nearby Wi-Fi / Location permission missing hai: ${se.message}")
        } catch (e: Exception) {
            onError("Hotspot start error: ${e.message}")
        }
    }

    fun stopHotspot() {
        try {
            reservation?.close()
        } catch (_: Exception) {
        }
        reservation = null
    }

    val isActive: Boolean
        get() = reservation != null

    @Suppress("DEPRECATION")
    private fun extractCredentials(res: WifiManager.LocalOnlyHotspotReservation): HotspotCredentials? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cfg = res.softApConfiguration
            val ssid = cfg.ssid ?: return null
            val pass = cfg.passphrase ?: return null
            HotspotCredentials(ssid, pass)
        } else {
            val cfg = res.wifiConfiguration ?: return null
            HotspotCredentials(cfg.SSID ?: return null, cfg.preSharedKey ?: return null)
        }
    }
}
