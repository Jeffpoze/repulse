package app.repulse.wear

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import app.repulse.core.activity.FollowState
import app.repulse.core.activity.LatLon
import app.repulse.core.activity.RouteFollower
import app.repulse.core.activity.SavedRoute
import app.repulse.core.activity.SavedRoutes
import app.repulse.core.model.RoutePoint
import app.repulse.core.model.SessionId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Follows the saved route picked on the phone (sent over the Wi-Fi sync) with the watch's own GPS:
 * progress, a buzz when you go off route or come back, and one when you finish. The route is kept
 * on the watch, so it still works away from home Wi-Fi.
 */
internal class WearRouteFollow(context: Context, scope: CoroutineScope, fromPhone: StateFlow<String?>) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("route-follow", Context.MODE_PRIVATE)

    private val _following = MutableStateFlow(parse(prefs.getString("route", "").orEmpty()))
    /** The route to follow, or null. */
    val following: StateFlow<SavedRoute?> = _following.asStateFlow()
    private val _follow = MutableStateFlow<FollowState?>(null)
    /** Progress on [following] during the current outdoor workout. */
    val follow: StateFlow<FollowState?> = _follow.asStateFlow()

    private var follower: RouteFollower? = null
    private var session: SessionId? = null

    init {
        scope.launch {
            fromPhone.collect { json ->
                if (json == null || json == prefs.getString("route", "")) return@collect
                prefs.edit().putString("route", json).apply()
                val route = parse(json)
                if (route?.id != _following.value?.id) {
                    _following.value = route
                    follower = null
                    _follow.value = null
                }
            }
        }
    }

    private fun parse(json: String): SavedRoute? = if (json.isEmpty()) null else SavedRoutes.fromJson(json).firstOrNull()

    /** Every GPS fix of the watch's outdoor workout. */
    fun onFix(id: SessionId, p: RoutePoint) {
        val route = _following.value ?: return
        if (session != id || follower == null) {
            follower = RouteFollower(route)
            session = id
            _follow.value = null
        }
        val st = follower?.update(LatLon(p.latitude, p.longitude), p.accuracyM.toDouble()) ?: return
        val wasFinished = _follow.value?.finished == true
        _follow.value = st
        when {
            st.justWentOff -> buzz(longArrayOf(0, 400, 150, 400, 150, 400))
            st.justCameBack -> buzz(longArrayOf(0, 120, 80, 120))
            st.finished && !wasFinished -> buzz(longArrayOf(0, 250, 120, 250, 120, 600))
        }
    }

    private fun buzz(pattern: LongArray) {
        appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }
}

/** The one-line status for the route tile, or null when no route is being followed. */
internal fun followLine(route: SavedRoute?, st: FollowState?): Pair<String, Boolean>? {
    route ?: return null
    st ?: return "${route.name} · go to start" to false
    return when {
        st.finished -> "Route complete!" to false
        st.offRoute -> "Off route · ${st.distanceFromRouteM.toInt()} m" to true
        else -> "%.2f km to go · %d%%".format(st.remainingM / 1000, st.percent) to false
    }
}
