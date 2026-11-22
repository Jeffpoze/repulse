package app.repulse.wear

import app.repulse.core.lansync.WatchSyncClient
import app.repulse.core.lansync.WearLink
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/**
 * The phone says a workout started there: connect to it and stay connected (with heart rate for
 * it) until it ends, without opening REPULSE on the watch.
 */
class WearWakeService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WearLink.WAKE_PATH) return
        val container = (application as WearApplication).container
        container.sync.hold(WatchSyncClient.REASON_PHONE, true)
        WorkoutService.ensureRunning(this)
    }
}
