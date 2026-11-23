package app.repulse.wear

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The watch's wrist rep counter (beta), shared by every screen: what it's counting for ([key], a
 * workout session and exercise), and the count so far. The live timer shows it, and for a phone
 * workout it's sent to the phone.
 */
internal class RepCounting(private val context: Context) {
    private val _key = MutableStateFlow<String?>(null)
    val key: StateFlow<String?> = _key.asStateFlow()
    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count.asStateFlow()
    private val _unavailable = MutableStateFlow(false)
    val unavailable: StateFlow<Boolean> = _unavailable.asStateFlow()
    private var counter: WristRepCounter? = null

    /** Starts counting from 0 for [key] (stopping any other count). */
    @Synchronized
    fun start(key: String) {
        stop()
        _count.value = 0
        val c = WristRepCounter(context) { _count.value++ }
        if (!c.start()) {
            _unavailable.value = true
            return
        }
        _unavailable.value = false
        counter = c
        _key.value = key
    }

    /** Stops counting and returns the count. */
    @Synchronized
    fun stop(): Int {
        counter?.stop()
        counter = null
        _key.value = null
        return _count.value
    }

    /** The current count when counting for a key starting with [prefix], else null. */
    fun countFor(prefix: String): Int? = _key.value?.takeIf { it.startsWith(prefix) }?.let { _count.value }
}
