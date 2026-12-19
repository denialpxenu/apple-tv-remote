package com.onyxmoon.appletvremote.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.onyxmoon.appletvremote.protocol.AppleTvDevice
import com.onyxmoon.appletvremote.protocol.AppleTvRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Discovers modern Apple TVs (tvOS 15–18+ / 26+) on the connected Wi-Fi network via Android NSD
 * (`_companion-link._tcp.`) while holding a [WifiManager.MulticastLock].
 */
class NsdDiscoverySource(
    context: Context,
    private val pairedIdsProvider: () -> Set<String>,
) : AppleTvDiscoverySource {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val registry = AppleTvRegistry()
    private val resolveExecutor = Executors.newSingleThreadExecutor()
    private val pendingResolves = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val resolving = AtomicBoolean(false)

    private var multicastLock: WifiManager.MulticastLock? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val activeCallbacks = mutableListOf<Any>()

    private val _devices = MutableStateFlow<List<AppleTvDevice>>(emptyList())
    override val devices: StateFlow<List<AppleTvDevice>> = _devices

    override fun start() {
        if (discoveryListener != null) return
        acquireMulticastLock()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                stop()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                discoveryListener = null
            }

            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType.contains("_companion-link")) {
                    enqueueResolve(serviceInfo)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                registry.removeByServiceName(serviceInfo.serviceName)
                emitDevices()
            }
        }
        discoveryListener = listener
        runCatching {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            discoveryListener = null
        }
    }

    override fun stop() {
        val listener = discoveryListener
        discoveryListener = null
        if (listener != null) {
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            synchronized(activeCallbacks) {
                for (cb in activeCallbacks) {
                    runCatching {
                        nsdManager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback)
                    }
                }
                activeCallbacks.clear()
            }
        }
        releaseMulticastLock()
    }

    override fun refresh() {
        stop()
        start()
        emitDevices()
    }

    override fun addManualDevice(name: String, host: String, port: Int): AppleTvDevice {
        val device = registry.upsertManual(name, host, port)
        emitDevices()
        return device
    }

    override fun removeDevice(id: String) {
        registry.removeById(id)
        emitDevices()
    }

    fun refreshPairedBadges() {
        emitDevices()
    }

    private fun enqueueResolve(serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val cb = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                override fun onServiceUpdated(info: NsdServiceInfo) {
                    val host = info.hostAddresses.firstOrNull { !it.isLinkLocalAddress }?.hostAddress
                        ?: info.hostAddresses.firstOrNull()?.hostAddress
                        ?: return
                    val txt = info.attributes.mapValues { (_, v) -> v?.decodeToString().orEmpty() }
                    if (isAppleTvCandidate(txt)) {
                        registry.upsertDiscovered(info.serviceName, host, info.port, txt)
                        emitDevices()
                    }
                }

                override fun onServiceLost() {
                    registry.removeByServiceName(serviceInfo.serviceName)
                    emitDevices()
                }

                override fun onServiceInfoCallbackUnregistered() {}
            }
            synchronized(activeCallbacks) { activeCallbacks.add(cb) }
            runCatching {
                nsdManager.registerServiceInfoCallback(serviceInfo, resolveExecutor, cb)
            }
            return
        }

        pendingResolves.add(serviceInfo)
        drainLegacyResolves()
    }

    @Suppress("DEPRECATION")
    private fun drainLegacyResolves() {
        if (!resolving.compareAndSet(false, true)) return
        val next = pendingResolves.poll()
        if (next == null) {
            resolving.set(false)
            return
        }
        nsdManager.resolveService(
            next,
            object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    resolving.set(false)
                    drainLegacyResolves()
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = info.host?.hostAddress
                    if (host != null) {
                        val txt = info.attributes.mapValues { (_, v) -> v?.decodeToString().orEmpty() }
                        if (isAppleTvCandidate(txt)) {
                            registry.upsertDiscovered(info.serviceName, host, info.port, txt)
                            emitDevices()
                        }
                    }
                    resolving.set(false)
                    drainLegacyResolves()
                }
            },
        )
    }

    private fun isAppleTvCandidate(txt: Map<String, String>): Boolean {
        val model = txt["rpMd"].orEmpty()
        // Keep AppleTV models and unknown/generic Companion devices; filter out Macs/iPhones/iPads if advertised
        if (model.isBlank()) return true
        return model.startsWith("AppleTV", ignoreCase = true) ||
            model.startsWith("AudioAccessory", ignoreCase = true)
    }

    private fun emitDevices() {
        _devices.value = registry.devices(pairedIdsProvider())
    }

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        runCatching {
            val lock = wifiManager.createMulticastLock("OnyxMoonAppleTvNsd").apply {
                setReferenceCounted(false)
                acquire()
            }
            multicastLock = lock
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
    }

    companion object {
        const val SERVICE_TYPE = "_companion-link._tcp."
    }
}
