package com.xtremeagapps.hyperdrop.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.xtremeagapps.hyperdrop.model.DeviceInfo
import com.xtremeagapps.hyperdrop.model.HYPERDROP_NSD_TYPE
import com.xtremeagapps.hyperdrop.model.HYPERDROP_PORT
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

class NsdDiscoveryManager(context: Context) {

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val localDeviceId = UUID.randomUUID().toString().take(8)
    private val localServiceName = "HyperDrop-${Build.MODEL.replace(" ", "_")}-$localDeviceId"

    private val _peers = MutableStateFlow<List<DeviceInfo>>(emptyList())
    val peers: StateFlow<List<DeviceInfo>> = _peers.asStateFlow()

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var isRegistered = false
    private var isDiscovering = false

    fun startAdvertising(port: Int = HYPERDROP_PORT) {
        if (isRegistered) return
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = localServiceName
            serviceType = HYPERDROP_NSD_TYPE
            setPort(port)
            setAttribute("platform", "Android")
            setAttribute("device", Build.MODEL)
            setAttribute("id", localDeviceId)
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                isRegistered = true
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                isRegistered = false
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) {
                isRegistered = false
            }

            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                isRegistered = false
            }
        }
        registrationListener = listener
        try {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            isRegistered = false
        }
    }

    fun startDiscovery() {
        if (isDiscovering) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                isDiscovering = true
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceName == localServiceName) return
                resolvePeer(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _peers.update { list -> list.filterNot { it.id == serviceInfo.serviceName } }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                isDiscovering = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                isDiscovering = false
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                isDiscovering = false
            }
        }
        discoveryListener = listener
        try {
            nsdManager.discoverServices(HYPERDROP_NSD_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            isDiscovering = false
        }
    }

    @Suppress("DEPRECATION")
    private fun resolvePeer(serviceInfo: NsdServiceInfo) {
        try {
            nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}

                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = info.host?.hostAddress ?: return
                    val platform = info.attributes["platform"]?.decodeToString() ?: "Cross-OS"
                    val displayName = info.attributes["device"]?.decodeToString() ?: info.serviceName
                    val peer = DeviceInfo(
                        id = info.serviceName,
                        name = displayName,
                        platform = platform,
                        ip = host,
                        port = info.port
                    )
                    _peers.update { current ->
                        (current.filterNot { it.ip == peer.ip && it.port == peer.port } + peer)
                    }
                }
            })
        } catch (_: Exception) {
        }
    }

    fun stopAll() {
        try {
            if (isDiscovering && discoveryListener != null) {
                nsdManager.stopServiceDiscovery(discoveryListener)
            }
        } catch (_: Exception) {
        }
        try {
            if (isRegistered && registrationListener != null) {
                nsdManager.unregisterService(registrationListener)
            }
        } catch (_: Exception) {
        }
        isDiscovering = false
        isRegistered = false
        _peers.value = emptyList()
    }
}
