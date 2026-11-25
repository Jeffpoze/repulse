package app.repulse.core.lansync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import app.repulse.core.database.SyncStore
import app.repulse.core.sync.Ack
import app.repulse.core.sync.FramedStream
import app.repulse.core.sync.Handshake
import app.repulse.core.sync.PairConfirm
import app.repulse.core.sync.PeerInfo
import app.repulse.core.sync.PendingPairing
import app.repulse.core.sync.Ping
import app.repulse.core.sync.SecureChannel
import app.repulse.core.sync.Snapshot
import app.repulse.core.sync.StartResult
import app.repulse.core.sync.StartRoutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.net.Socket

/**
 * The watch side of home Wi-Fi sync. While the app is in use it finds the paired phone over
 * mDNS, exchanges snapshots (watch workouts up, phone templates down) and listens for "start"
 * commands. Away from the phone's Wi-Fi it keeps working and retries with backoff.
 */
class WatchSyncClient(
    private val context: Context,
    private val store: SyncStore,
    private val scope: CoroutineScope,
    /** Starts the routine on this watch; returns an error message or null on success. */
    private val liveHeartRate: (String?) -> app.repulse.core.sync.HeartRateDto? = { null },
    /** The watch's calorie total for the phone's live workout [String], if it measures one. */
    private val liveCalories: (String?) -> app.repulse.core.sync.CaloriesDto? = { null },
    /** Reps the watch is counting for the phone's live workout [String], if any. */
    private val liveReps: (String?) -> app.repulse.core.sync.LiveRepsDto? = { null },
    private val startRoutine: suspend (routineId: String) -> String?,
) {
    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.NotPaired)
    val status: StateFlow<SyncStatus> = _status
    private val _remoteStarts = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Emits routine IDs started from the phone, so the UI can open the workout. */
    val remoteStarts: SharedFlow<String> = _remoteStarts

    private val _followRoute = MutableStateFlow<String?>(null)
    /** The saved route the phone wants followed, as SavedRoutes JSON ("" = none, null = not heard yet). */
    val followRoute: StateFlow<String?> = _followRoute

    private val _phoneWorkout = MutableStateFlow<String?>(null)
    val phoneWorkout: StateFlow<String?> = _phoneWorkout

    /** The phone's live workout as the watch should show it, or null. */
    data class PhoneLive(
        val sessionId: String,
        val title: String,
        val paused: Boolean,
        /** The phone's running time when received, and when (SystemClock.elapsedRealtime). */
        val elapsedMs: Long? = null,
        val receivedAtElapsed: Long = android.os.SystemClock.elapsedRealtime(),
        /** When the phone's rest ends (wall clock) and how long it is. */
        val restEndMs: Long? = null,
        val restSec: Int? = null,
        val set: String? = null,
    ) {
        /** The phone workout's running time now. */
        fun elapsedNow(): Long? = elapsedMs?.let { if (paused) it else it + (android.os.SystemClock.elapsedRealtime() - receivedAtElapsed) }

        fun restRemainingMs(): Long? = restEndMs?.let { (it - System.currentTimeMillis()).coerceAtLeast(0) }?.takeIf { it > 0 }
    }
    private val _phoneLive = MutableStateFlow<PhoneLive?>(null)
    val phoneLive: StateFlow<PhoneLive?> = _phoneLive

    @Volatile private var liveChannel: app.repulse.core.sync.SyncChannel? = null
    private val waitingControls = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<app.repulse.core.sync.ControlResult>>()

    /** Pause, resume or end the phone's workout. Returns why not, or null when the phone did it. */
    suspend fun controlPhone(action: String): String? {
        val live = _phoneLive.value ?: return "No workout is running on the phone"
        val channel = liveChannel ?: return "Not connected to the phone"
        val id = java.util.UUID.randomUUID().toString()
        val waiter = CompletableDeferred<app.repulse.core.sync.ControlResult>()
        waitingControls[id] = waiter
        return try {
            kotlinx.coroutines.withContext(Dispatchers.IO) { channel.send(app.repulse.core.sync.ControlWorkout(id, live.sessionId, action)) }
            val result = withTimeoutOrNull(8_000) { waiter.await() } ?: return "The phone didn't answer"
            if (result.ok) null else result.reason ?: "The phone couldn't do that"
        } catch (e: Exception) {
            "Lost connection to the phone"
        } finally {
            waitingControls.remove(id)
        }
    }

    private var loop: Job? = null
    private val trigger = Channel<Unit>(Channel.CONFLATED)
    private var localConfirm = CompletableDeferred<Boolean>()
    @Volatile private var pending: PendingPairing? = null
    private var wifi: ConnectivityManager.NetworkCallback? = null

    init {
        scope.launch { refresh() }
    }

    /** The phone's name when connected over the Wear OS link (no pairing needed), else null. */
    @Volatile private var linkName: String? = null

    private suspend fun refresh(message: String? = null, connected: Boolean = false) {
        val p = store.pairing()
        val linked = linkName
        _status.value = when {
            linked != null && connected -> SyncStatus.Paired(linked, true, store.lastSyncMs(), message ?: "Connected through Wear OS")
            p == null -> if (linked != null) SyncStatus.Paired(linked, false, store.lastSyncMs(), message) else SyncStatus.NotPaired
            else -> SyncStatus.Paired(p.peer.deviceName, connected, store.lastSyncMs(), message)
        }
    }

    private suspend fun me() = PeerInfo(store.installationId(), deviceName())

    private val reasons = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** Call with true while the app is visible. Workouts hold the link with [hold]. */
    fun setActive(active: Boolean) = hold(REASON_UI, active)

    /**
     * Keeps the link to the phone up while any reason holds it: the app on screen, a workout on
     * the watch, or a phone workout the watch follows. It stays up in the background.
     */
    fun hold(reason: String, on: Boolean) {
        if (on) reasons += reason else reasons -= reason
        val active = reasons.isNotEmpty()
        if (active) {
            if (loop?.isActive == true) return
            loop = scope.launch(Dispatchers.IO) { runLoop() }
        } else {
            val job = loop ?: return
            loop = null
            scope.launch {
                // One last exchange so a just-finished workout reaches the phone.
                trigger.trySend(Unit)
                delay(8_000)
                job.cancelAndJoin()
                releaseWifi()
                refresh()
            }
        }
    }

    /** Ask for an exchange now (e.g. right after finishing a workout). */
    fun syncSoon() {
        trigger.trySend(Unit)
    }

    private suspend fun runLoop() {
        var backoff = 5_000L
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            // First choice: the Wear OS link (works whenever the watch is connected to the phone).
            val node = WearLink.find(context, WearLink.PHONE_CAPABILITY)
            if (node != null) {
                try {
                    val (channel, handle) = WearLink.open(context, node)
                    backoff = 5_000L
                    linkName = WearLink.nodeName(node)
                    refresh(connected = true)
                    session(channel, handle)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, "Wear OS link ended: ${e.message}")
                    refresh()
                }
                delay(2_000)
                continue
            }
            // Fallback: home Wi-Fi with the pairing code.
            val pairing = store.pairing()
            if (pairing == null) {
                refresh("Phone not connected")
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30_000)
                continue
            }
            requestWifi()
            val address = discoverPhone(context, DISCOVERY_TIMEOUT_MS)
            if (address == null) {
                refresh("Phone not found on this Wi-Fi")
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(60_000)
                continue
            }
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(address.first, address.second), 5_000)
                    val io = FramedStream(socket.getInputStream(), socket.getOutputStream())
                    val channel = Handshake.clientSync(io, me(), pairing.key, pairing.peer.installationId)
                    backoff = 5_000L
                    linkName = null
                    refresh(connected = true)
                    session(channel, socket)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "Sync connection ended: ${e.message}")
                refresh(e.message?.takeIf { it.startsWith("Update") || it.contains("different") })
            }
            delay(backoff)
        }
    }

    private suspend fun session(channel: app.repulse.core.sync.SyncChannel, socket: java.io.Closeable) = coroutineScope {
        val reader = launch(Dispatchers.IO) {
            while (isActive) {
                when (val msg = runInterruptible { channel.receive() }) {
                    is Snapshot -> {
                        _phoneWorkout.value = msg.liveWorkout
                        msg.followRoute?.let { if (it.length <= 200_000) _followRoute.value = it }
                        _phoneLive.value = msg.liveWorkout?.let {
                            PhoneLive(it, msg.liveTitle ?: "Phone workout", msg.livePaused, msg.liveElapsedMs, restEndMs = msg.liveRestEndMs, restSec = msg.liveRestSec, set = msg.liveSet)
                        }
                        if (msg.liveOnly) continue
                        val result = store.apply(msg, acceptTemplates = true)
                        channel.send(Ack(result.sessions, result.setRevisions))
                        store.setLastSync(System.currentTimeMillis())
                        refresh(connected = true)
                    }
                    is StartRoutine -> {
                        val error = startRoutine(msg.routineId)
                        channel.send(StartResult(msg.requestId, error == null, error))
                        if (error == null) _remoteStarts.tryEmit(msg.routineId)
                        trigger.trySend(Unit)
                    }
                    is app.repulse.core.sync.ControlResult -> waitingControls.remove(msg.requestId)?.complete(msg)
                    is Ack, Ping -> Unit
                    else -> Unit
                }
            }
        }
        liveChannel = channel
        try {
            var lastFullSync = 0L
            var forceFullSync = true
            while (isActive && reader.isActive) {
                val now = android.os.SystemClock.elapsedRealtime()
                val sample = liveHeartRate(_phoneWorkout.value)
                val kcal = liveCalories(_phoneWorkout.value)
                val reps = liveReps(_phoneWorkout.value)
                if (forceFullSync || now - lastFullSync >= EXCHANGE_INTERVAL_MS) {
                    channel.send(store.exportSessions().copy(liveHeartRate = sample, liveCalories = kcal, liveReps = reps))
                    lastFullSync = now
                } else {
                    channel.send(Snapshot(emptyList(), liveOnly = true, liveHeartRate = sample, liveCalories = kcal, liveReps = reps))
                }
                forceFullSync = withTimeoutOrNull(if (_phoneWorkout.value == null) 10_000L else 2_000L) {
                    trigger.receive()
                    true
                } ?: false
            }
        } finally {
            if (liveChannel === channel) liveChannel = null
            _phoneWorkout.value = null
            _phoneLive.value = null
            // Closing the socket (or link) is what unblocks the reader thread.
            runCatching { socket.close() }
            reader.cancel()
        }
    }

    // ---- Pairing ----

    fun beginPairing() {
        loop?.cancel()
        loop = null
        localConfirm = CompletableDeferred()
        _status.value = SyncStatus.PairingWaiting
        scope.launch(Dispatchers.IO) {
            requestWifi()
            val address = discoverPhone(context, DISCOVERY_TIMEOUT_MS)
            if (address == null) {
                _status.value = SyncStatus.Failed("Phone not found. Open Watch sync on the phone, tap Pair a watch, and use the same Wi-Fi.")
                return@launch
            }
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(address.first, address.second), 5_000)
                    val io = FramedStream(socket.getInputStream(), socket.getOutputStream())
                    val p = Handshake.clientPair(io, me())
                    pending = p
                    _status.value = SyncStatus.PairingCode(p.code, p.peer.deviceName, confirmedHere = false)
                    val ok = withTimeoutOrNull(120_000) {
                        coroutineScope {
                            val remote = async(Dispatchers.IO) { runInterruptible { p.channel.receive() } == PairConfirm }
                            if (!localConfirm.await()) { remote.cancel(); return@coroutineScope false }
                            p.channel.send(PairConfirm)
                            remote.await()
                        }
                    } ?: false
                    pending = null
                    if (ok) {
                        store.savePairing(p.peer, p.pairKey)
                        refresh("Paired with ${p.peer.deviceName}")
                        setActive(true)
                    } else {
                        _status.value = SyncStatus.Failed("Pairing was not confirmed on both devices")
                    }
                }
            } catch (e: Exception) {
                pending = null
                _status.value = SyncStatus.Failed(e.message ?: "Pairing failed")
            }
        }
    }

    fun confirmPairing() {
        val p = pending ?: return
        localConfirm.complete(true)
        _status.value = SyncStatus.PairingCode(p.code, p.peer.deviceName, confirmedHere = true)
    }

    fun cancelPairing() {
        localConfirm.complete(false)
        pending = null
        scope.launch { refresh() }
    }

    suspend fun unpair() {
        loop?.cancel()
        loop = null
        store.clearPairing()
        releaseWifi()
        refresh()
    }

    // ---- Wi-Fi ----

    /** Watches often keep Wi-Fi off; ask for it while syncing and route our sockets over it. */
    private fun requestWifi() {
        if (wifi != null) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cm.bindProcessToNetwork(network)
            }
        }
        runCatching {
            cm.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), callback)
            wifi = callback
        }
    }

    private fun releaseWifi() {
        val cb = wifi ?: return
        wifi = null
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.bindProcessToNetwork(null)
            cm.unregisterNetworkCallback(cb)
        }
    }

    companion object {
        const val REASON_UI = "ui"
        const val REASON_WORKOUT = "workout"
        const val REASON_PHONE = "phone"
        private const val DISCOVERY_TIMEOUT_MS = 12_000L
        private const val EXCHANGE_INTERVAL_MS = 60_000L
    }
}
