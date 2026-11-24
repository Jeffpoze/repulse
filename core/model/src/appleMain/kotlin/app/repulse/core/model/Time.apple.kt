package app.repulse.core.model

import kotlin.time.Duration.Companion.seconds

actual typealias Instant = kotlin.time.Instant

actual fun Instant.epochMs(): Long = toEpochMilliseconds()

actual fun Instant.addSeconds(seconds: Long): Instant = this + seconds.seconds

actual fun instantOfEpochMs(ms: Long): Instant = kotlin.time.Instant.fromEpochMilliseconds(ms)

@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
actual fun randomId(): String = kotlin.uuid.Uuid.random().toString()

actual fun instantNow(): Instant = kotlin.time.Clock.System.now()
