package app.repulse.core.model

import kotlin.jvm.JvmInline

/**
 * Stable identifiers. These are durable user/session identity and are never derived from
 * device or Wear node IDs.
 */
@JvmInline value class ExerciseId(val value: String) { override fun toString(): String = value }
@JvmInline value class RoutineId(val value: String) { override fun toString(): String = value }
@JvmInline value class SessionId(val value: String) { override fun toString(): String = value }
@JvmInline value class SetId(val value: String) { override fun toString(): String = value }
@JvmInline value class RodId(val value: String) { override fun toString(): String = value }
@JvmInline value class PresetId(val value: String) { override fun toString(): String = value }
