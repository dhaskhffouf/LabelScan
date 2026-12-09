package com.shan.labelscan

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

object Beep {
    fun ok(c: Context) {
        play(ToneGenerator.TONE_PROP_BEEP, 300)
        vibrate(c, longArrayOf(0, 120))
    }

    fun duplicate(c: Context) {
        play(ToneGenerator.TONE_SUP_ERROR, 700)
        vibrate(c, longArrayOf(0, 200, 120, 200))
    }

    private fun play(tone: Int, ms: Int) {
        try {
            val g = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
            g.startTone(tone, ms)
            Handler(Looper.getMainLooper()).postDelayed({ g.release() }, ms + 300L)
        } catch (_: Exception) {
        }
    }

    private fun vibrate(c: Context, pattern: LongArray) {
        try {
            val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
                (c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } catch (_: Exception) {
        }
    }
}