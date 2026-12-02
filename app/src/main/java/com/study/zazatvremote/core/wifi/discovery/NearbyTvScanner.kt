package com.study.zazatvremote.core.wifi.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/**
 * Quét TV ở gần song song qua cả hai tầng mạng nội bộ:
 * 1. SSDP UDP Multicast (Samsung, LG, Roku, Sony IRCC, Panasonic Viera, DLNA RenderingControl)
 * 2. mDNS / DNS-SD qua NsdManager (_androidtvremote2._tcp, _googlecast._tcp, _viziocast._tcp, _amzn-wplay._tcp)
 * Kết quả trên cùng 1 địa chỉ IP được gộp thông minh qua [NearbyTvMerger].
 */
class NearbyTvScanner(
    private val context: Context,
    httpClient: OkHttpClient
) {
    private val ssdpScanner = SsdpDiscoveryScanner(context, httpClient)

    fun scanNearby(timeoutMs: Long = 4200L): Flow<DiscoveredWifiTv> = channelFlow {
        val merger = NearbyTvMerger()
        val emitMutex = Mutex()

        suspend fun mergeAndEmit(candidate: DiscoveredWifiTv) {
            emitMutex.withLock {
                val before = merger.snapshot().firstOrNull { it.host == candidate.host }
                val merged = merger.upsert(candidate)
                if (merged != before) {
                    send(merged)
                }
            }
        }

        coroutineScope {
            launch {
                ssdpScanner.scanLan(timeoutMs = timeoutMs).collect { tv ->
                    mergeAndEmit(tv)
                }
            }
            launch {
                scanMdnsServices(timeoutMs = timeoutMs) { tv ->
                    mergeAndEmit(tv)
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun scanMdnsServices(
        timeoutMs: Long,
        onDiscovered: suspend (DiscoveredWifiTv) -> Unit
    ) = coroutineScope {
        val nsdManager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
            ?: return@coroutineScope

        val resolveQueue = Channel<NsdServiceInfo>(capacity = Channel.UNLIMITED)
        val activeListeners = ArrayList<NsdManager.DiscoveryListener>()

        val resolverJob = launch(Dispatchers.IO) {
            for (serviceInfo in resolveQueue) {
                val resolved = resolveSingleService(nsdManager, serviceInfo) ?: continue
                @Suppress("DEPRECATION")
                val hostAddr = resolved.host?.hostAddress
                    ?.takeIf { !it.contains(":") && SsdpDiscoveryScanner.isSafeLanHost(it) }
                    ?: continue
                val attrs = extractTxtMap(resolved)
                val classified = MdnsServiceClassifier.classify(
                    serviceType = resolved.serviceType.orEmpty(),
                    serviceName = resolved.serviceName.orEmpty(),
                    host = hostAddr,
                    port = resolved.port,
                    txtAttributes = attrs
                )
                if (classified != null) {
                    onDiscovered(classified)
                }
            }
        }

        try {
            for (type in MDNS_SERVICE_TYPES) {
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                    override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                    override fun onDiscoveryStarted(serviceType: String?) = Unit
                    override fun onDiscoveryStopped(serviceType: String?) = Unit
                    override fun onServiceLost(serviceInfo: NsdServiceInfo?) = Unit
                    override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                        if (serviceInfo != null) {
                            resolveQueue.trySend(serviceInfo)
                        }
                    }
                }
                val started = runCatching {
                    nsdManager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
                    true
                }.getOrDefault(false)
                if (started) {
                    activeListeners.add(listener)
                }
            }
            delay(timeoutMs)
        } finally {
            for (listener in activeListeners) {
                runCatching { nsdManager.stopServiceDiscovery(listener) }
            }
            resolveQueue.close()
            resolverJob.join()
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveSingleService(
        nsdManager: NsdManager,
        serviceInfo: NsdServiceInfo
    ): NsdServiceInfo? {
        val deferred = CompletableDeferred<NsdServiceInfo?>()
        runCatching {
            nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) {
                    deferred.complete(null)
                }

                override fun onServiceResolved(resolvedInfo: NsdServiceInfo?) {
                    deferred.complete(resolvedInfo)
                }
            })
        }.onFailure {
            deferred.complete(null)
        }
        return withTimeoutOrNull(900L) { deferred.await() }
    }

    private fun extractTxtMap(info: NsdServiceInfo): Map<String, String> = runCatching {
        info.attributes.entries.mapNotNull { (k, bytes) ->
            if (k.isNullOrBlank() || bytes == null) null
            else k to String(bytes, Charsets.UTF_8)
        }.toMap()
    }.getOrDefault(emptyMap())

    companion object {
        val MDNS_SERVICE_TYPES = listOf(
            "_androidtvremote2._tcp.",
            "_googlecast._tcp.",
            "_viziocast._tcp.",
            "_amzn-wplay._tcp."
        )
    }
}
