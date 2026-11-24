package app.repulse.core.model

/**
 * A moment in time, shared by every platform: java.time.Instant on Android (so the apps use it
 * exactly as before) and kotlin.time.Instant on iPhone and Apple Watch.
 */
expect class Instant : Comparable<Instant>

/** Milliseconds since 1970-01-01T00:00Z. */
expect fun Instant.epochMs(): Long

expect fun Instant.addSeconds(seconds: Long): Instant

expect fun instantOfEpochMs(ms: Long): Instant

/** How many milliseconds from [from] to [to] (negative when [to] is earlier). */
fun millisBetween(from: Instant, to: Instant): Long = to.epochMs() - from.epochMs()

/** A new random ID (a UUID string). */
expect fun randomId(): String

/** Zero-padded to two digits: 7 → "07". */
internal fun pad2(n: Long): String = if (n < 10) "0$n" else n.toString()

/** The current moment. */
expect fun instantNow(): Instant

/** A simple lock for code called from more than one thread. */
expect class SyncLock() {
    fun <T> locked(block: () -> T): T
}
