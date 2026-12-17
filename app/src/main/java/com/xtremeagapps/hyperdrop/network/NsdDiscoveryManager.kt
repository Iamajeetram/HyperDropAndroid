package com.xtremeagapps.hyperdrop.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.xtremeagapps.hyperdrop.model.DeviceInfo
import com.xtremeagapps.hyperdrop.model.HYPERDROP_NSD_TYPE
import com.xtremeagapps.hyperdrop.model.HYPERDROP_PORT
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Dual-Engine Local Device Discovery:
 * 1. Fast UDP Broadcast Beacon (port 53318 every 1.5s) — works reliably across Wi-Fi routers & Android Hotspots
 * 2. Android NSD / mDNS (_hyperdrop._tcp.) with WifiManager.MulticastLock
 */
class NsdDiscoveryManager(context: Context) {

    @Serializable
    private data class UdpBeacon(
        val id: String,
        val name: String,
        val platform: String,
        val ip: String,
        val port: Int
    )

    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val json = Json { ignoreUnknownKeys = true }

    private val localDeviceId = UUID.randomUUID().toString().take(8)
    private val localDeviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
    private val localServiceName = "HyperDrop-${Build.MODEL.replace(" ", "_")}-$localDeviceId"

    private val _peers = MutableStateFlow<List<DeviceInfo>>(emptyList())
    val peers: StateFlow<List<DeviceInfo>> = _peers.asStateFlow()

    private val lastSeenMap = ConcurrentHashMap<String, Pair<DeviceInfo, Long>>()

    private var multicastLock: WifiManager.MulticastLock? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var isRegistered = false
    private var isDiscovering = false

    private var scope: CoroutineScope? = null
    private var udpListenSocket: DatagramSocket? = null
    @Volatile private var currentLocalIp: String = "0.0.0.0"

    fun updateLocalIp(ip: String) {
        currentLocalIp = ip
    }

    fun startAdvertising(port: Int = HYPERDROP_PORT) {
        acquireMulticastLock()
        startUdpEngine(port)

        if (isRegistered) return
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = localServiceName
            serviceType = HYPERDROP_NSD_TYPE
            setPort(port)
            setAttribute("platform", "Android")
            setAttribute("device", localDeviceName)
            setAttribute("id", localDeviceId)
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) { isRegistered = true }
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) { isRegistered = false }
            override fun onServiceUnregistered(info: NsdServiceInfo) { isRegistered = false }
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) { isRegistered = false }
        }
        registrationListener = listener
        try {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            isRegistered = false
        }
    }

    fun startDiscovery() {
        acquireMulticastLock()
        startUdpEngine(HYPERDROP_PORT)

        if (isDiscovering) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) { isDiscovering = true }
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceName == localServiceName) return
                resolvePeer(serviceInfo)
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                lastSeenMap.remove(serviceInfo.serviceName)
                publishPeers()
            }
            override fun onDiscoveryStopped(serviceType: String) { isDiscovering = false }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { isDiscovering = false }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { isDiscovering = false }
        }
        discoveryListener = listener
        try {
            nsdManager.discoverServices(HYPERDROP_NSD_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            isDiscovering = false
        }
    }

    private fun startUdpEngine(httpPort: Int) {
        if (scope != null) return
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope

        // 1. UDP Listener (receives beacons from any HyperDrop device on same Wi-Fi/Hotspot)
        newScope.launch {
            try {
                val socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(UDP_DISCOVERY_PORT))
                }
                udpListenSocket = socket
                val buf = ByteArray(2048)
                while (isActive) {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val beacon = runCatching { json.decodeFromString<UdpBeacon>(raw) }.getOrNull() ?: continue
                    if (beacon.id == localDeviceId) continue
                    val senderIp = packet.address?.hostAddress ?: beacon.ip
                    if (senderIp == currentLocalIp || senderIp == "0.0.0.0") continue

                    val peer = DeviceInfo(
                        id = beacon.id,
                        name = beacon.name,
                        platform = beacon.platform,
                        ip = senderIp,
                        port = beacon.port
                    )
                    lastSeenMap[peer.ip] = peer to System.currentTimeMillis()
                    publishPeers()
                }
            } catch (_: Exception) {
            }
        }

        // 2. UDP Broadcaster + Stale Peer Cleaner (every 1.5s)
        newScope.launch {
            while (isActive) {
                val ip = currentLocalIp
                if (ip != "0.0.0.0") {
                    try {
                        val payload = json.encodeToString(
                            UdpBeacon(
                                id = localDeviceId,
                                name = localDeviceName,
                                platform = "Android",
                                ip = ip,
                                port = httpPort
                            )
                        ).toByteArray(Charsets.UTF_8)

                        DatagramSocket().use { sendSocket ->
                            sendSocket.broadcast = true
                            // Global broadcast
                            sendSocket.send(
                                DatagramPacket(payload, payload.size, InetAddress.getByName("255.255.255.255"), UDP_DISCOVERY_PORT)
                            )
                            // Subnet directed broadcast (e.g. 192.168.43.255)
                            val parts = ip.split(".")
                            if (parts.size == 4) {
                                val subnetBcast = "${parts[0]}.${parts[1]}.${parts[2]}.255"
                                sendSocket.send(
                                    DatagramPacket(payload, payload.size, InetAddress.getByName(subnetBcast), UDP_DISCOVERY_PORT)
                                )
                            }
                        }
                    } catch (_: Exception) {
                    }
                }

                // Prune peers silent for > 9 seconds
                val now = System.currentTimeMillis()
                var changed = false
                for ((key, pair) in lastSeenMap.entries) {
                    if (now - pair.second > 9000L) {
                        lastSeenMap.remove(key)
                        changed = true
                    }
                }
                if (changed) publishPeers()
                delay(1500)
            }
        }
    }

    private fun publishPeers() {
        _peers.value = lastSeenMap.values
            .map { it.first }
            .distinctBy { "${it.ip}:${it.port}" }
            .sortedBy { it.name }
    }

    @Suppress("DEPRECATION")
    private fun resolvePeer(serviceInfo: NsdServiceInfo) {
        try {
            nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = info.host?.hostAddress ?: return
                    if (host == currentLocalIp) return
                    val platform = info.attributes["platform"]?.decodeToString() ?: "Cross-OS"
                    val displayName = info.attributes["device"]?.decodeToString() ?: info.serviceName
                    val peer = DeviceInfo(
                        id = info.serviceName,
                        name = displayName,
                        platform = platform,
                        ip = host,
                        port = info.port
                    )
                    lastSeenMap[peer.ip] = peer to System.currentTimeMillis()
                    publishPeers()
                }
            })
        } catch (_: Exception) {
        }
    }

    private fun acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                multicastLock = wifiManager.createMulticastLock("HyperDrop::DiscoveryLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        } catch (_: Exception) {
        }
    }

    fun stopAll() {
        try { udpListenSocket?.close() } catch (_: Exception) {}
        udpListenSocket = null
        scope?.cancel()
        scope = null

        try {
            if (isDiscovering && discoveryListener != null) nsdManager.stopServiceDiscovery(discoveryListener)
        } catch (_: Exception) {}
        try {
            if (isRegistered && registrationListener != null) nsdManager.unregisterService(registrationListener)
        } catch (_: Exception) {}
        try {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        } catch (_: Exception) {}

        isDiscovering = false
        isRegistered = false
        lastSeenMap.clear()
        _peers.value = emptyList()
    }

    companion object {
        const val UDP_DISCOVERY_PORT = 53318
    }
}
