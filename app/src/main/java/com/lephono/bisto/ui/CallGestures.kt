package com.lephono.bisto.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.lephono.bisto.core.Settings
import kotlin.math.sqrt

/**
 * Flash-on-incoming, flip-to-silence and shake-to-answer.
 *
 * This file only *detects*; acting on a gesture belongs to the in-call layer.
 * COORDINATOR WIRING (InCallActivity / LephonoInCallService, platform-owned):
 *
 *   val settings = Prefs(this).load()          // or observe AppModel.settings
 *   CallGesturesEffect(
 *       settings = settings,
 *       ringing = state == Call.STATE_RINGING,
 *       onFlipToSilence = { LephonoInCallService.instance?.silenceRinger() },
 *       onShakeToAnswer = {
 *           LephonoInCallService.current?.answer(VideoProfile.STATE_AUDIO_ONLY)
 *       }
 *   )
 *
 * (InCallService.silenceRinger() is the public API for muting the ringtone;
 * there is no per-Call silence call.) Everything is opt-in via Settings and
 * defaults off. Torch needs no CAMERA permission: CameraManager.setTorchMode
 * is permission-free, though it fails while another app holds the camera.
 */
@Composable
fun CallGesturesEffect(
    settings: Settings,
    ringing: Boolean,
    onFlipToSilence: () -> Unit,
    onShakeToAnswer: () -> Unit
) {
    val context = LocalContext.current
    DisposableEffect(
        ringing,
        settings.flashOnIncoming,
        settings.flipToSilence,
        settings.shakeToAnswer
    ) {
        val watcher = CallGestureWatcher(
            context = context.applicationContext,
            flashOnIncoming = settings.flashOnIncoming,
            flipToSilence = settings.flipToSilence,
            shakeToAnswer = settings.shakeToAnswer,
            onFlipToSilence = onFlipToSilence,
            onShakeToAnswer = onShakeToAnswer
        )
        if (ringing) watcher.start()
        onDispose { watcher.stop() }
    }
}

/** Non-Compose entry point, for use from a Service if that is ever preferred. */
class CallGestureWatcher(
    private val context: Context,
    private val flashOnIncoming: Boolean,
    private val flipToSilence: Boolean,
    private val shakeToAnswer: Boolean,
    private val onFlipToSilence: () -> Unit,
    private val onShakeToAnswer: () -> Unit
) : SensorEventListener {

    private val torch = TorchFlasher(context)
    private var sensors: SensorManager? = null
    private var running = false

    private var faceDownSince = 0L
    private var flipFired = false
    private var shakeFired = false
    private var lastMagnitude = 0f
    private val shakeHits = ArrayDeque<Long>()

    fun start() {
        if (running) return
        running = true
        flipFired = false
        shakeFired = false
        faceDownSince = 0L
        shakeHits.clear()
        if (flashOnIncoming) torch.start()
        if (flipToSilence || shakeToAnswer) {
            val manager =
                context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
            val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            sensors = manager
            manager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        if (!running) return
        running = false
        torch.stop()
        sensors?.unregisterListener(this)
        sensors = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!running || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val now = System.currentTimeMillis()

        if (flipToSilence && !flipFired) {
            // Face down on a table: gravity points almost entirely along -z.
            // Require it to hold briefly so a phone swinging in a pocket or
            // being picked up does not silence the ring by accident.
            val faceDown = z < -8.0f && kotlin.math.abs(x) < 3.5f && kotlin.math.abs(y) < 3.5f
            if (faceDown) {
                if (faceDownSince == 0L) faceDownSince = now
                if (now - faceDownSince >= 600L) {
                    flipFired = true
                    onFlipToSilence()
                }
            } else {
                faceDownSince = 0L
            }
        }

        if (shakeToAnswer && !shakeFired) {
            val magnitude = sqrt(x * x + y * y + z * z)
            val delta = kotlin.math.abs(magnitude - lastMagnitude)
            lastMagnitude = magnitude
            // Deliberately hard to trigger: three sharp jolts inside a second.
            // Answering a call by accident is worse than shaking twice.
            if (delta > 14f) {
                shakeHits.addLast(now)
                while (shakeHits.isNotEmpty() && now - shakeHits.first() > 1000L) {
                    shakeHits.removeFirst()
                }
                if (shakeHits.size >= 3) {
                    shakeFired = true
                    onShakeToAnswer()
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

/** Blinks the camera torch. Safe to start/stop repeatedly; failures are silent. */
class TorchFlasher(context: Context) {

    private val cameraManager =
        context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val handler = Handler(Looper.getMainLooper())
    private var cameraId: String? = null
    private var on = false
    private var blinking = false

    private val tick = object : Runnable {
        override fun run() {
            if (!blinking) return
            on = !on
            setTorch(on)
            handler.postDelayed(this, if (on) 180L else 320L)
        }
    }

    fun start() {
        if (blinking) return
        cameraId = findFlashCamera() ?: return
        blinking = true
        handler.post(tick)
    }

    fun stop() {
        blinking = false
        handler.removeCallbacks(tick)
        if (on) {
            on = false
            setTorch(false)
        }
    }

    private fun findFlashCamera(): String? {
        val manager = cameraManager ?: return null
        return try {
            manager.cameraIdList.firstOrNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun setTorch(enabled: Boolean) {
        val id = cameraId ?: return
        try {
            cameraManager?.setTorchMode(id, enabled)
        } catch (t: Throwable) {
            // Camera busy / torch unavailable: stop trying rather than spin.
            blinking = false
            handler.removeCallbacks(tick)
        }
    }
}
