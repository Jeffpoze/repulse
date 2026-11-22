package app.repulse.mobile

import android.util.Log
import app.repulse.core.lansync.WearLink
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.util.concurrent.TimeUnit

/**
 * Accepts the watch's sync link over Wear OS, even when REPULSE isn't open on the phone: Android
 * starts the app for it, and the link carries finished workouts, live heart rate and controls.
 */
class RepulseWearService : WearableListenerService() {
    override fun onChannelOpened(channel: ChannelClient.Channel) {
        if (channel.path != WearLink.LINK_PATH) return
        val name = runCatching {
            Tasks.await(Wearable.getNodeClient(this).connectedNodes, 5, TimeUnit.SECONDS)
                .firstOrNull { it.id == channel.nodeId }?.let(WearLink::nodeName)
        }.getOrNull() ?: "your watch"
        Log.d("RepulseWearLink", "Watch connected over Wear OS")
        (application as RepulseApplication).container.sync.acceptLink(channel, name)
    }
}
