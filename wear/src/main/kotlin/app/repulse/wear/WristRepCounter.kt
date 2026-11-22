package app.repulse.wear

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sqrt

/** Wrist-motion heuristic. It proposes counts only during an explicitly started set. */
internal class WristRepCounter(context: Context, private val onRep: () -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val acceleration = manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyro = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gravity = FloatArray(3)
    private var initialized = false
    private var start = 0L
    private var axis = 0
    private var sign = 0f
    private var opposite = false
    private var angular = 0f
    private var maxAngular = 0f
    private var lastRep = 0L

    fun start(): Boolean {
        val accel = acceleration ?: return false
        val rotation = gyro ?: return false
        val okay = manager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME) &&
            manager.registerListener(this, rotation, SensorManager.SENSOR_DELAY_GAME)
        if (!okay) stop()
        return okay
    }

    fun stop() = manager.unregisterListener(this)

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        if (v.size < 3) return
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            angular = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            return
        }
        val linear = event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION
        if (!linear && !initialized) {
            for (i in 0..2) gravity[i] = v[i]
            initialized = true
        }
        val signal = FloatArray(3) { i ->
            if (linear) v[i] else {
                gravity[i] = .93f * gravity[i] + .07f * v[i]
                v[i] - gravity[i]
            }
        }
        val now = event.timestamp
        if (start != 0L && now - start > 3_500_000_000L) start = 0L
        if (start == 0L) {
            if (lastRep != 0L && now - lastRep < 550_000_000L) return
            axis = (0..2).maxBy { abs(signal[it]) }
            if (abs(signal[axis]) < .75f) return
            sign = if (signal[axis] > 0f) 1f else -1f
            start = now
            opposite = false
            maxAngular = angular
            return
        }
        maxAngular = maxOf(maxAngular, angular)
        val age = now - start
        val along = signal[axis] * sign
        if (age >= 220_000_000L && along < -.65f) opposite = true
        if (opposite && age >= 650_000_000L && abs(along) < .35f) {
            start = 0L
            if (maxAngular >= .10f) {
                lastRep = now
                onRep()
            }
        }
    }
}
