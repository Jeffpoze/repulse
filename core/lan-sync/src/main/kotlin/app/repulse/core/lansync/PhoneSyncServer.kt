package app.repulse.core.lansync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import app.repulse.core.database.SyncStore
import app.repulse.core.sync.Ack
import app.repulse.core.sync.FramedStream
import app.repulse.core.sync.Handshake
import app.repulse.core.sync.Modes
import app.repulse.core.sync.PairConfirm
import app.repulse.core.sync.PeerInfo
import app.repulse.core.sync.PendingPairing
import app.repulse.core.sync.Ping
import app.repulse.core.sync.SERVICE_TYPE
import app.repulse.core.sync.SecureChannel
import app.repulse.core.sync.Snapshot
import app.repulse.core.sync.StartResult
import app.repulse.core.sync.StartRoutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The phone side of home Wi-Fi sync. Listens on a random port and advertises it over mDNS while
 * the app process is alive. Accepts pairing only after the user taps "Pair a watch", and syncs
 * only with the paired watch. Every message after the hello is encrypted and authenticated.
 */
class PhoneSyncServer(
    private val context: Context,
    private val store: SyncStore,
    private val scope: CoroutineScope,
    /** Called after a watch snapshot was merged, e.g. to refresh insights. */
    private val onMerged: () -> Unit = {},
    private val liveWorkout: () -> String? = { null },
    private val onLiveHeartRate: suspend (app.repulse.core.sync.HeartRateDto) -> Unit = {},
    /** The watch's running calorie total for the phone's live workout. */
    private val onLiveCalories: suspend (app.repulse.core.sync.CaloriesDto) -> Unit = {},
    /** Title and paused state of the phone's live workout (shown on the watch). */
    private val liveTitle: () -> String? = { null },
    private val livePaused: () -> Boolean = { false },
    /** Applies a watch command to the phone's workout; returns an error message or null. The phone stays in charge. */
    private val onControl: suspend (sessionId: String, action: String) -> String? = { _, _ -> "Not supported" },
    /** Reps the watch counts for the phone's live workout. */
    private val onLiveReps: suspend (app.repulse.core.sync.LiveRepsDto) -> Unit = {},
    /** The live workout's timer, rest and set for the watch: (elapsedMs, restEndMs, restSec, set). */
    private val liveTimer: () -> LiveTimer? = { null },
    /** The saved route to follow, as SavedRoutes JSON ("" = none). */
    private val followRoute: () -> String = { "" },
) {
    data class LiveTimer(val elapsedMs: Long, val restEndMs: Long?, val restSec: Int?, val set: String?)

    private fun liveSnapshot(base: Snapshot = Snapshot(emptyList(), liveOnly = true)): Snapshot {
        val t = liveTimer()
        return base.copy(
            liveWorkout = liveWorkout(), liveTitle = liveTitle(), livePaused = livePaused(),
            liveElapsedMs = t?.elapsedMs, liveRestEndMs = t?.restEndMs, liveRestSec = t?.restSec, liveSet = t?.set,
            followRoute = followRoute(),
        )
    }

    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.NotPaired)
    val status: StateFlow<SyncStatus> = _status

    @Volatile private var acceptingPairing = false
    @Volatile private var pending: PendingPairing? = null
    private var localConfirm = CompletableDeferred<Boolean>()
    @Volatile private var live: app.repulse.core.sync.SyncChannel? = null
    /** Name of the watch on the Wear OS link, when it connected that way (no pairing needed). */
    @Volatile private var linkPeer: String? = null
    private val waitingStarts = ConcurrentHashMap<String, CompletableDeferred<StartResult>>()
    private var server: ServerSocket? = null
    private var registration: NsdManager.RegistrationListener? = null

    fun start() {
        if (server != null) return
        scope.launch(Dispatchers.IO) {
            refreshStatus()
            try {
                val socket = ServerSocket(0)
                server = socket
                advertise(socket.localPort)
                while (!socket.isClosed) {
                    val client = runInterruptible { socket.accept() }
                    launch { handle(client) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Sync server stopped: ${e.javaClass.simpleName}")
            }
        }
    }

    private suspend fun refreshStatus(message: String? = null) {
        val pairing = store.pairing()
        val linked = linkPeer
        _status.value = when {
            linked != null && live != null -> SyncStatus.Paired(linked, true, store.lastSyncMs(), message ?: "Connected through Wear OS")
            pairing == null -> if (linked != null) SyncStatus.Paired(linked, false, store.lastSyncMs(), message) else SyncStatus.NotPaired
            else -> SyncStatus.Paired(pairing.peer.deviceName, live != null, store.lastSyncMs(), message)
        }
    }

    private fun advertise(port: Int) {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return
        scope.launch {
            val id = store.installationId()
            val info = NsdServiceInfo().apply {
                serviceName = "REPULSE-${id.take(8)}"
                serviceType = SERVICE_TYPE
                setPort(port)
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { Log.w(TAG, "mDNS registration failed: $errorCode") }
                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            }
            registration = listener
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private suspend fun me() = PeerInfo(store.installationId(), deviceName())

    private suspend fun handle(socket: Socket) = withContext(Dispatchers.IO) {
        socket.use {
            try {
                socket.soTimeout = 0
                val io = FramedStream(socket.getInputStream(), socket.getOutputStream())
                val hello = Handshake.readClientHello(io)
                when (hello.mode) {
                    Modes.PAIR -> pair(io, hello)
                    Modes.SYNC -> serve(io, hello)
                }
            } catch (e: Exception) {
                Log.d(TAG, "Connection ended: ${e.message}")
            } finally {
                refreshStatus()
            }
        }
    }

    // ---- Pairing ----

    fun beginPairing() {
        acceptingPairing = true
        localConfirm = CompletableDeferred()
        _status.value = SyncStatus.PairingWaiting
    }

    fun confirmPairing() {
        val p = pending ?: return
        localConfirm.complete(true)
        _status.value = SyncStatus.PairingCode(p.code, p.peer.deviceName, confirmedHere = true)
    }

    fun cancelPairing() {
        acceptingPairing = false
        localConfirm.complete(false)
        pending = null
        scope.launch { refreshStatus() }
    }

    private suspend fun pair(io: FramedStream, hello: app.repulse.core.sync.ClientHello) {
        val p = Handshake.serverPair(io, hello, me(), acceptingPairing)
        acceptingPairing = false
        pending = p
        _status.value = SyncStatus.PairingCode(p.code, p.peer.deviceName, confirmedHere = false)
        coroutineScopeWithTimeout(PAIRING_TIMEOUT_MS) {
            val remote = async(Dispatchers.IO) { p.channel.receive() == PairConfirm }
            if (localConfirm.await()) {
                p.channel.send(PairConfirm)
                if (remote.await()) {
                    store.savePairing(p.peer, p.pairKey)
                    pending = null
                    refreshStatus("Paired with ${p.peer.deviceName}")
                    return@coroutineScopeWithTimeout
                }
            }
            remote.cancel()
        }
        if (pending != null) {
            pending = null
            _status.value = SyncStatus.Failed("Pairing was not confirmed on both devices")
        }
    }

    private suspend fun coroutineScopeWithTimeout(ms: Long, block: suspend CoroutineScope.() -> Unit) {
        withTimeoutOrNull(ms) { kotlinx.coroutines.coroutineScope { block() } }
    }

    suspend fun unpair() {
        store.clearPairing()
        live = null
        refreshStatus()
    }

    // ---- Sync session ----

    private suspend fun serve(io: FramedStream, hello: app.repulse.core.sync.ClientHello) {
        val pairing = store.pairing()
        val channel = Handshake.serverSync(io, hello, me(), pairing?.key, pairing?.peer?.installationId)
        live = channel
        refreshStatus()
        try {
            serveLoop(channel)
        } finally {
            if (live === channel) live = null
        }
    }

    /**
     * The watch opened the Wear OS link (Bluetooth or Wi-Fi via Google). Serves it like a Wi-Fi
     * session; no pairing code is needed because Wear OS only links the user's own REPULSE apps.
     */
    fun acceptLink(channel: com.google.android.gms.wearable.ChannelClient.Channel, peerName: String) {
        scope.launch(Dispatchers.IO) {
            val (sync, handle) = try {
                WearLink.wrap(context, channel)
            } catch (e: Exception) {
                Log.d(TAG, "Wear OS link failed: ${e.javaClass.simpleName}")
                return@launch
            }
            linkPeer = peerName
            live = sync
            refreshStatus()
            try {
                serveLoop(sync)
            } catch (e: Exception) {
                Log.d(TAG, "Wear OS link ended: ${e.message}")
            } finally {
                if (live === sync) live = null
                handle.close()
                refreshStatus()
            }
        }
    }

    private suspend fun serveLoop(channel: app.repulse.core.sync.SyncChannel) {
        while (true) {
            when (val msg = channel.receive()) {
                is Snapshot -> {
                    val point = msg.liveHeartRate
                    if (point != null && point.sessionId == liveWorkout() && app.repulse.core.sync.SyncRules.validHeartRate(point)) {
                        onLiveHeartRate(point)
                    }
                    msg.liveReps?.let { r ->
                        if (r.sessionId == liveWorkout() && r.reps in 0..999) onLiveReps(r)
                    }
                    val kcal = msg.liveCalories
                    if (kcal != null && kcal.sessionId == liveWorkout() && app.repulse.core.sync.SyncRules.validCalories(kcal)) {
                        onLiveCalories(kcal)
                    }
                    if (msg.liveOnly) {
                        channel.send(liveSnapshot())
                        continue
                    }
                    val result = store.apply(msg, acceptTemplates = false)
                    val mine = liveSnapshot(store.exportSessions().copy(templates = store.exportTemplates()))
                    channel.send(mine)
                    channel.send(Ack(result.sessions, result.setRevisions))
                    store.setLastSync(System.currentTimeMillis())
                    if (result.sessions > 0 || result.setRevisions > 0) onMerged()
                    refreshStatus()
                }
                is StartResult -> waitingStarts.remove(msg.requestId)?.complete(msg)
                is app.repulse.core.sync.ControlWorkout -> {
                    val error = runCatching { onControl(msg.sessionId, msg.action) }.getOrElse { "Couldn't apply that on the phone" }
                    channel.send(app.repulse.core.sync.ControlResult(msg.requestId, error == null, error))
                    // Send the new state straight away so the watch updates without waiting.
                    channel.send(liveSnapshot())
                }
                is Ack, Ping -> Unit
                else -> Unit
            }
        }
    }

    /** Asks the connected watch to start [routineId]. Returns why not, or null on success. */
    suspend fun startOnWatch(routineId: String): String? {
        val channel = live ?: return "The watch isn't connected. Open REPULSE on the watch."
        val id = UUID.randomUUID().toString()
        val waiter = CompletableDeferred<StartResult>()
        waitingStarts[id] = waiter
        return try {
            withContext(Dispatchers.IO) { channel.send(StartRoutine(id, routineId)) }
            val result = withTimeoutOrNull(10_000) { waiter.await() } ?: return "The watch didn't answer"
            if (result.started) null else result.reason ?: "The watch couldn't start the workout"
        } catch (e: Exception) {
            "Lost connection to the watch"
        } finally {
            waitingStarts.remove(id)
        }
    }

    private companion object {
        const val PAIRING_TIMEOUT_MS = 120_000L
    }
}
