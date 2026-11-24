package app.repulse.core.model

actual typealias Instant = java.time.Instant

actual fun Instant.epochMs(): Long = toEpochMilli()

actual fun Instant.addSeconds(seconds: Long): Instant = plusSeconds(seconds)

actual fun instantOfEpochMs(ms: Long): Instant = java.time.Instant.ofEpochMilli(ms)

actual fun randomId(): String = java.util.UUID.randomUUID().toString()

actual fun instantNow(): Instant = java.time.Instant.now()

actual class SyncLock actual constructor() {
    actual fun <T> locked(block: () -> T): T = synchronized(this, block)
}
