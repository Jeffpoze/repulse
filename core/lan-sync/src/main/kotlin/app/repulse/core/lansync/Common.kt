package app.repulse.core.lansync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import app.repulse.core.sync.SERVICE_TYPE
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

internal const val TAG = "RepulseSync"

/** What the sync UI shows. */
sealed interface SyncStatus {
    data object NotPaired : SyncStatus
    /** Waiting for the other device to connect for pairing. */
    data object PairingWaiting : SyncStatus
    /** Both screens show [code]; the user confirms on each. */
    data class PairingCode(val code: String, val peerName: String, val confirmedHere: Boolean) : SyncStatus
    data class Paired(val peerName: String, val connected: Boolean, val lastSyncMs: Long?, val message: String? = null) : SyncStatus
    data class Failed(val message: String) : SyncStatus
}

fun deviceName(): String = listOf(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }, Build.MODEL).distinct().joinToString(" ")

/** mDNS discovery of the phone's sync service. Returns the first REPULSE service resolved. */
internal suspend fun discoverPhone(context: Context, timeoutMs: Long): Pair<InetAddress, Int>? {
    val nsd = context.getSystemService(NsdManager::class.java) ?: return null
    val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    // Some devices drop multicast packets unless a lock is held.
    val lock = wifi?.createMulticastLock("repulse-sync")?.apply { setReferenceCounted(false); acquire() }
    try {
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val done = AtomicBoolean(false)
                lateinit var discovery: NsdManager.DiscoveryListener
                fun finish(result: Pair<InetAddress, Int>?) {
                    if (done.compareAndSet(false, true)) {
                        runCatching { nsd.stopServiceDiscovery(discovery) }
                        if (cont.isActive) cont.resume(result)
                    }
                }
                discovery = object : NsdManager.DiscoveryListener {
                    private val resolving = AtomicBoolean(false)
                    override fun onDiscoveryStarted(serviceType: String) = Unit
                    override fun onDiscoveryStopped(serviceType: String) = Unit
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = finish(null)
                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                    override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
                    override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                        if (!serviceInfo.serviceName.startsWith("REPULSE") || !resolving.compareAndSet(false, true)) return
                        resolve(nsd, serviceInfo, cont, ::finish) { resolving.set(false) }
                    }
                }
                cont.invokeOnCancellation { runCatching { nsd.stopServiceDiscovery(discovery) } }
                nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery)
            }
        }
    } finally {
        runCatching { lock?.release() }
    }
}

@Suppress("DEPRECATION")
private fun resolve(
    nsd: NsdManager,
    info: NsdServiceInfo,
    cont: CancellableContinuation<Pair<InetAddress, Int>?>,
    finish: (Pair<InetAddress, Int>?) -> Unit,
    retry: () -> Unit,
) {
    nsd.resolveService(info, object : NsdManager.ResolveListener {
        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
            Log.d(TAG, "resolve failed: $errorCode")
            retry()
        }

        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
            val host = serviceInfo.host
            if (host != null && cont.isActive) finish(host to serviceInfo.port) else retry()
        }
    })
}
