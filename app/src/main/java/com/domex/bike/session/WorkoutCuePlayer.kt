package com.domex.bike.session

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.domex.bike.workout.WorkoutCueEvent

/**
 * Plays audio tones and haptic vibrations for [WorkoutCueEvent]s while a ride session is active.
 */
class WorkoutCuePlayer(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private var toneGenerator: ToneGenerator? = null
    private val vibrator: Vibrator? by lazy { resolveVibrator(appContext) }

    fun play(
        event: WorkoutCueEvent,
        soundEnabled: Boolean,
        vibrationEnabled: Boolean
    ) {
        if (soundEnabled) {
            playTone(event)
        }
        if (vibrationEnabled) {
            playVibration(event)
        }
    }

    fun release() {
        synchronized(lock) {
            runCatching { toneGenerator?.release() }
            toneGenerator = null
        }
    }

    private fun playTone(event: WorkoutCueEvent) {
        val (toneType, durationMs) = when (event) {
            is WorkoutCueEvent.CountdownTick -> ToneGenerator.TONE_PROP_BEEP to 100
            is WorkoutCueEvent.SegmentChanged -> if (event.isHarder) {
                ToneGenerator.TONE_PROP_BEEP2 to 220
            } else {
                ToneGenerator.TONE_PROP_ACK to 200
            }
            WorkoutCueEvent.WorkoutCompleted -> ToneGenerator.TONE_PROP_PROMPT to 350
        }
        synchronized(lock) {
            val generator = toneGenerator ?: runCatching {
                ToneGenerator(AudioManager.STREAM_MUSIC, TONE_VOLUME)
            }.getOrNull()?.also { toneGenerator = it } ?: return
            runCatching {
                generator.stopTone()
                generator.startTone(toneType, durationMs)
            }
        }
    }

    private fun playVibration(event: WorkoutCueEvent) {
        val target = vibrator ?: return
        val hasVibrator = runCatching { target.hasVibrator() }.getOrDefault(false)
        if (!hasVibrator) return
        val effect = when (event) {
            is WorkoutCueEvent.CountdownTick ->
                VibrationEffect.createOneShot(40L, VibrationEffect.DEFAULT_AMPLITUDE)
            is WorkoutCueEvent.SegmentChanged -> if (event.isHarder) {
                VibrationEffect.createWaveform(longArrayOf(0L, 90L, 60L, 110L), -1)
            } else {
                VibrationEffect.createOneShot(120L, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            WorkoutCueEvent.WorkoutCompleted ->
                VibrationEffect.createWaveform(longArrayOf(0L, 120L, 90L, 180L), -1)
        }
        runCatching {
            target.vibrate(effect)
        }
    }

    private fun resolveVibrator(context: Context): Vibrator? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    private companion object {
        const val TONE_VOLUME = 95
    }
}
