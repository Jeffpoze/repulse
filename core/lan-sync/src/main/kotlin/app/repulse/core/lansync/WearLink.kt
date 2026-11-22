package app.repulse.core.lansync

import android.content.Context
import android.util.Log
import app.repulse.core.sync.FramedStream
import app.repulse.core.sync.PlainChannel
import app.repulse.core.sync.SyncChannel
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import java.io.Closeable
import java.util.concurrent.TimeUnit

/**
 * The Wear OS Data Layer link between the REPULSE phone and watch apps: it works whenever the
 * watch is connected to the phone (Bluetooth, or Wi-Fi through Google's servers), needs no pairing
 * code, and keeps working while either app is in the background. Wear OS only connects apps with
 * the same package and signing key on the user's own devices, and encrypts the link.
 *
 * Calls block on Google Play services tasks; call them off the main thread.
 */
object WearLink {
    /** Phone and watch declare these in res/values/wear.xml so each can find the other app. */
    const val PHONE_CAPABILITY = "repulse_phone"
    const val WATCH_CAPABILITY = "repulse_watch"

    /** The sync conversation (same messages as Wi-Fi sync). */
    const val LINK_PATH = "/repulse/link"

    /** Phone → watch: "a workout started on the phone, connect and stay connected". */
    const val WAKE_PATH = "/repulse/wake"

    private const val TIMEOUT_S = 10L
    private const val TAG = "RepulseWearLink"

    /** The connected device running the other REPULSE app with [capability], nearest first. */
    fun find(context: Context, capability: String): Node? = runCatching {
        val info = Tasks.await(
            Wearable.getCapabilityClient(context).getCapability(capability, CapabilityClient.FILTER_REACHABLE),
            TIMEOUT_S, TimeUnit.SECONDS,
        )
        info.nodes.sortedByDescending { it.isNearby }.firstOrNull()
    }.onFailure { Log.d(TAG, "No ${capability.removePrefix("repulse_")} on the Wear OS link: ${it.javaClass.simpleName}") }.getOrNull()

    /** Opens the sync conversation to [node]. Close the returned handle to end it. */
    fun open(context: Context, node: Node): Pair<SyncChannel, Closeable> {
        val client = Wearable.getChannelClient(context)
        val channel = Tasks.await(client.openChannel(node.id, LINK_PATH), TIMEOUT_S, TimeUnit.SECONDS)
        return wrap(context, channel)
    }

    /** Wraps a channel the other side opened (or we opened) as a sync conversation. */
    fun wrap(context: Context, channel: ChannelClient.Channel): Pair<SyncChannel, Closeable> {
        val client = Wearable.getChannelClient(context)
        val input = Tasks.await(client.getInputStream(channel), TIMEOUT_S, TimeUnit.SECONDS)
        val output = Tasks.await(client.getOutputStream(channel), TIMEOUT_S, TimeUnit.SECONDS)
        val sync = PlainChannel(FramedStream(input, output))
        return sync to Closeable {
            runCatching { input.close() }
            runCatching { output.close() }
            runCatching { Tasks.await(client.close(channel), TIMEOUT_S, TimeUnit.SECONDS) }
        }
    }

    /** Tells the watch app a phone workout started, so it connects even if it isn't open. */
    fun wakeWatch(context: Context, title: String) {
        val node = find(context, WATCH_CAPABILITY) ?: return
        runCatching {
            Tasks.await(Wearable.getMessageClient(context).sendMessage(node.id, WAKE_PATH, title.toByteArray()), TIMEOUT_S, TimeUnit.SECONDS)
        }.onFailure { Log.d(TAG, "Couldn't wake the watch: ${it.javaClass.simpleName}") }
    }

    fun nodeName(node: Node): String = node.displayName.ifBlank { "your watch" }
}
