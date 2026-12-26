package my.aksara.nativeapp.core.design

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlin.math.abs

/**
 * Pure tilt filter: device pitch/roll (radians) to a smoothed, bounded -1..1 offset.
 *
 * The neutral pose follows the way the phone is being held, so holding it at any angle comes back to the centre and
 * the parallax never drifts. A small dead zone absorbs hand tremor; the low-pass removes sensor jitter.
 */
internal class TiltFilter(private val rangeRadians: Float = 0.35f, private val smoothing: Float = 0.12f,
                          private val recentre: Float = 0.004f, private val deadZone: Float = 0.006f) {
    private var basePitch = Float.NaN
    private var baseRoll = 0f
    var x = 0f; private set
    var y = 0f; private set

    fun update(pitch: Float, roll: Float): Boolean {
        if (pitch.isNaN() || roll.isNaN()) return false
        if (basePitch.isNaN()) { basePitch = pitch; baseRoll = roll }
        basePitch += (pitch - basePitch) * recentre
        baseRoll += (roll - baseRoll) * recentre
        val targetX = ((roll - baseRoll) / rangeRadians).coerceIn(-1f, 1f)
        val targetY = ((pitch - basePitch) / rangeRadians).coerceIn(-1f, 1f)
        val nextX = x + (targetX - x) * smoothing
        val nextY = y + (targetY - y) * smoothing
        if (abs(nextX - x) < deadZone && abs(nextY - y) < deadZone) return false
        x = nextX; y = nextY
        return true
    }

    /** Forgets how the phone was held; the offset goes on from where the scene is now. */
    fun reset(fromX: Float = 0f, fromY: Float = 0f) { basePitch = Float.NaN; x = fromX; y = fromY }
}

/**
 * One shared motion source for wallpaper parallax and glass light. Uses the fused game rotation vector (gyroscope +
 * accelerometer, no magnetometer drift) and falls back to gravity from the accelerometer; with neither, it stays 0.
 * State is read in draw/layer blocks, so tilt redraws layers without recomposing screens.
 */
internal object AksaraTilt {
    private const val SETTLE_MILLIS = 420
    private val xState = mutableFloatStateOf(0f)
    private val yState = mutableFloatStateOf(0f)
    val x: Float get() = xState.floatValue
    val y: Float get() = yState.floatValue
    private val filter = TiltFilter()
    private var users = 0
    private var manager: SensorManager? = null
    private val rotation = FloatArray(9)
    private val angles = FloatArray(3)

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val pitch: Float
            val roll: Float
            if (event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
                SensorManager.getRotationMatrixFromVector(rotation, event.values)
                SensorManager.getOrientation(rotation, angles)
                pitch = angles[1]; roll = angles[2]
            } else {
                val (gx, gy, gz) = Triple(event.values[0], event.values[1], event.values[2])
                pitch = kotlin.math.atan2(-gy, kotlin.math.sqrt(gx * gx + gz * gz))
                roll = kotlin.math.atan2(gx, gz)
            }
            if (filter.update(pitch, roll)) { xState.floatValue = filter.x; yState.floatValue = filter.y }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun start(context: Context) {
        if (users++ > 0) return
        filter.reset(x, y)
        val sensors = context.getSystemService(SensorManager::class.java) ?: return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        manager = sensors
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stop() {
        if (users == 0 || --users > 0) return
        manager?.unregisterListener(listener)
        manager = null
    }

    private fun centre() { if (users == 0) { xState.floatValue = 0f; yState.floatValue = 0f } }

    /** Brings the scene back to its middle without a jump; a listener that starts meanwhile takes over from there. */
    private suspend fun settle() {
        val fromX = x; val fromY = y
        if (fromX == 0f && fromY == 0f) return
        animate(1f, 0f, animationSpec = tween(SETTLE_MILLIS)) { left, _ ->
            if (users == 0) { xState.floatValue = fromX * left; yState.floatValue = fromY * left }
        }
    }

    /** Listens only while [on], the host is resumed and system animations are enabled; otherwise the scene stays still. */
    @Composable
    fun Provide(on: Boolean) {
        val context = LocalContext.current.applicationContext
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        // First, so that it is disposed last: a scene that leaves the screen leaves no tilt behind.
        DisposableEffect(Unit) { onDispose { centre() } }
        if (!on) { LaunchedEffect(Unit) { settle() }; return }
        DisposableEffect(lifecycle) {
            var active = false
            fun sync() {
                val wanted = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && aksaraAnimationsWanted(context)
                if (wanted && !active) { start(context); active = true }
                else if (!wanted && active) { stop(); centre(); active = false }
            }
            val observer = LifecycleEventObserver { _, _ -> sync() }
            lifecycle.addObserver(observer)
            sync()
            onDispose { lifecycle.removeObserver(observer); if (active) stop() }
        }
    }
}
