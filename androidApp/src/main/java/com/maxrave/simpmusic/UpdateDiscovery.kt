package com.maxrave.simpmusic

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal const val UPDATE_TLS_HOST = "agplayer-update.local"

internal data class UpdateEndpoint(val origin: String, val address: InetAddress? = null)

internal fun discoveredUpdateEndpoint(address: InetAddress, port: Int): UpdateEndpoint? {
    if (address !is Inet4Address || !address.isSiteLocalAddress || port !in 1..65535) return null
    return UpdateEndpoint("https://$UPDATE_TLS_HOST:$port", address)
}

internal fun shouldOfferUpdate(version: Long, installed: Long, dismissed: Long): Boolean =
    version > installed && version > dismissed

@Suppress("DEPRECATION")
internal fun discoverUpdateEndpoint(context: Context): UpdateEndpoint? {
    val manager = context.getSystemService(NsdManager::class.java)
    val found = AtomicReference<UpdateEndpoint?>()
    val finished = CountDownLatch(1)
    val resolving = AtomicBoolean(false)
    val active = AtomicBoolean(true)
    val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStartDiscoveryFailed(type: String, error: Int) {
            finished.countDown()
        }
        override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        override fun onServiceLost(service: NsdServiceInfo) = Unit
        override fun onServiceFound(service: NsdServiceInfo) {
            if (!active.get() || !resolving.compareAndSet(false, true)) return
            val resolver = object : NsdManager.ResolveListener {
                override fun onResolveFailed(service: NsdServiceInfo, error: Int) {
                    resolving.set(false)
                }
                override fun onServiceResolved(service: NsdServiceInfo) {
                    val endpoint = service.host?.let { discoveredUpdateEndpoint(it, service.port) }
                    if (active.get() && endpoint != null) {
                        found.set(endpoint)
                        finished.countDown()
                    } else {
                        resolving.set(false)
                    }
                }
            }
            try {
                manager.resolveService(service, resolver)
            } catch (_: RuntimeException) {
                resolving.set(false)
            }
        }
    }
    var started = false
    try {
        manager.discoverServices("_agplayer-update._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
        started = true
        finished.await(3500, TimeUnit.MILLISECONDS)
        return found.get()
    } finally {
        active.set(false)
        if (started) {
            try {
                manager.stopServiceDiscovery(listener)
            } catch (_: RuntimeException) {
                // Android may already have stopped discovery after a network change.
            }
        }
    }
}
