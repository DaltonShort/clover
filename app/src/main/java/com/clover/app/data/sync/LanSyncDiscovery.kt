package com.clover.app.data.sync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.clover.app.domain.SyncMerger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID
import java.util.concurrent.Executors

data class DiscoveredPeer(
    val serviceName: String,
    val host: String,
    val port: Int
)

class LanSyncDiscovery(private val context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val instanceTag = UUID.randomUUID().toString().replace("-", "").take(6)
    private val callbackExecutor = Executors.newSingleThreadExecutor()

    private var multicastLock: WifiManager.MulticastLock? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registeredServiceName: String? = null
    private var activeCoupleCode: String = ""
    private var activePort: Int = 0

    // Serialized resolve queue for API < 34 to prevent FAILURE_ALREADY_ACTIVE
    private val resolveLock = Any()
    private val pendingResolves = ArrayDeque<NsdServiceInfo>()
    private var isResolving = false

    // Active ServiceInfoCallback registrations on API 34+
    private val infoCallbacks = mutableMapOf<String, Any>()

    private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

    fun start(port: Int, coupleCode: String) {
        stop()
        val manager = nsdManager ?: return
        if (port <= 0) return

        val normalizedCode = SyncMerger.normalizeCoupleCode(coupleCode)
        activeCoupleCode = normalizedCode
        activePort = port

        runCatching {
            multicastLock = wifiManager?.createMulticastLock("clover_lan_sync")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        val desiredServiceName = "Clover-$normalizedCode-$instanceTag"
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = desiredServiceName
            serviceType = SERVICE_TYPE
            setPort(port)
        }

        val regListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registeredServiceName = info.serviceName
            }
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = regListener
        runCatching {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, regListener)
        }

        val discListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                val name = serviceInfo.serviceName ?: return
                if (name == registeredServiceName || name.contains("-$instanceTag", ignoreCase = true)) return
                if (!name.startsWith("Clover-$activeCoupleCode-", ignoreCase = true)) return

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    registerInfoCallbackApi34(manager, serviceInfo, name)
                } else {
                    enqueueLegacyResolve(manager, serviceInfo)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val name = serviceInfo.serviceName ?: return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    unregisterInfoCallbackApi34(manager, name)
                }
                _peers.value = _peers.value.filterNot { it.serviceName == name }
            }
        }
        discoveryListener = discListener
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discListener)
        }
    }

    private fun registerInfoCallbackApi34(manager: NsdManager, serviceInfo: NsdServiceInfo, name: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        synchronized(resolveLock) {
            if (infoCallbacks.containsKey(name)) return
            val cb = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    synchronized(resolveLock) { infoCallbacks.remove(name) }
                }

                override fun onServiceUpdated(updated: NsdServiceInfo) {
                    val host = updated.hostAddresses
                        .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                        ?.hostAddress
                        ?: updated.hostAddresses.firstOrNull()?.hostAddress
                        ?: return
                    if (updated.port <= 0) return
                    upsertPeer(DiscoveredPeer(updated.serviceName, host, updated.port))
                }

                override fun onServiceLost() {
                    _peers.value = _peers.value.filterNot { it.serviceName == name }
                }

                override fun onServiceInfoCallbackUnregistered() {
                    synchronized(resolveLock) { infoCallbacks.remove(name) }
                }
            }
            infoCallbacks[name] = cb
            runCatching {
                manager.registerServiceInfoCallback(serviceInfo, callbackExecutor, cb)
            }.onFailure {
                infoCallbacks.remove(name)
            }
        }
    }

    private fun unregisterInfoCallbackApi34(manager: NsdManager, name: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val cb = synchronized(resolveLock) { infoCallbacks.remove(name) } as? NsdManager.ServiceInfoCallback ?: return
        runCatching { manager.unregisterServiceInfoCallback(cb) }
    }

    private fun enqueueLegacyResolve(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        val next = synchronized(resolveLock) {
            pendingResolves.addLast(serviceInfo)
            if (isResolving) null else {
                isResolving = true
                pendingResolves.removeFirst()
            }
        } ?: return
        resolveNextLegacy(manager, next)
    }

    @Suppress("DEPRECATION")
    private fun resolveNextLegacy(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        runCatching {
            manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    advanceLegacyQueue(manager)
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    val host = resolved.host?.hostAddress
                    if (!host.isNullOrBlank() && resolved.port > 0) {
                        upsertPeer(DiscoveredPeer(resolved.serviceName, host, resolved.port))
                    }
                    advanceLegacyQueue(manager)
                }
            })
        }.onFailure {
            advanceLegacyQueue(manager)
        }
    }

    private fun advanceLegacyQueue(manager: NsdManager) {
        val next = synchronized(resolveLock) {
            if (pendingResolves.isEmpty()) {
                isResolving = false
                null
            } else {
                pendingResolves.removeFirst()
            }
        } ?: return
        resolveNextLegacy(manager, next)
    }

    private fun upsertPeer(peer: DiscoveredPeer) {
        if (isSelfEndpoint(peer.host)) return
        val updated = _peers.value.filterNot { it.serviceName == peer.serviceName } + peer
        _peers.value = updated
    }

    private fun isSelfEndpoint(host: String): Boolean {
        if (host == "127.0.0.1" || host == "::1" || host.equals("localhost", ignoreCase = true)) return true
        val localAddresses = getAllLocalIpv4Addresses()
        return host in localAddresses
    }

    fun stop() {
        val manager = nsdManager
        if (manager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val callbacks = synchronized(resolveLock) {
                val copy = infoCallbacks.values.toList()
                infoCallbacks.clear()
                copy
            }
            callbacks.forEach { cb ->
                (cb as? NsdManager.ServiceInfoCallback)?.let {
                    runCatching { manager.unregisterServiceInfoCallback(it) }
                }
            }
        }
        synchronized(resolveLock) {
            pendingResolves.clear()
            isResolving = false
        }
        registrationListener?.let { listener ->
            runCatching { manager?.unregisterService(listener) }
        }
        discoveryListener?.let { listener ->
            runCatching { manager?.stopServiceDiscovery(listener) }
        }
        registrationListener = null
        discoveryListener = null
        registeredServiceName = null
        activePort = 0
        _peers.value = emptyList()
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
    }

    companion object {
        private const val SERVICE_TYPE = "_clover._tcp."

        fun getAllLocalIpv4Addresses(): Set<String> {
            return runCatching {
                val result = mutableSetOf<String>()
                val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                for (iface in interfaces) {
                    if (!iface.isUp) continue
                    for (addr in iface.inetAddresses.toList()) {
                        if (addr is Inet4Address) {
                            addr.hostAddress?.let { result.add(it) }
                        }
                    }
                }
                result
            }.getOrDefault(emptySet())
        }

        fun getLocalIpv4Address(): String? {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                val candidates = mutableListOf<Pair<Int, String>>()
                for (iface in interfaces) {
                    if (!iface.isUp || iface.isLoopback) continue
                    val name = iface.name.lowercase()
                    if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet") || name.startsWith("ccmni")) {
                        continue
                    }
                    val priority = when {
                        name.startsWith("wlan") || name.startsWith("wifi") -> 0
                        name.startsWith("eth") || name.startsWith("en") -> 1
                        else -> 2
                    }
                    for (addr in iface.inetAddresses.toList()) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            addr.hostAddress?.let { candidates.add(priority to it) }
                        }
                    }
                }
                candidates.minByOrNull { it.first }?.second
            }.getOrNull()
        }
    }
}
