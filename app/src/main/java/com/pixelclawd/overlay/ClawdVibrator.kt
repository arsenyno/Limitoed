package com.pixelclawd.overlay

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

object ClawdVibrator {

    private fun getVibrator(context: Context): Vibrator? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun vibrate(context: Context, durationMs: Int, amplitude: Int = VibrationEffect.DEFAULT_AMPLITUDE) {
        if (durationMs <= 0) return
        val vib = getVibrator(context) ?: return
        if (!vib.hasVibrator()) return
        val dur = durationMs.coerceIn(1, 300).toLong()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amp = if (amplitude == VibrationEffect.DEFAULT_AMPLITUDE) {
                    VibrationEffect.DEFAULT_AMPLITUDE
                } else {
                    amplitude.coerceIn(1, 255)
                }
                vib.vibrate(VibrationEffect.createOneShot(dur, amp))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(dur)
            }
        } catch (_: Throwable) {
        }
    }
}
