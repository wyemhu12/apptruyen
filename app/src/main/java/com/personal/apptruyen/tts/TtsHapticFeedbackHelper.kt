package com.personal.apptruyen.tts

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import timber.log.Timber

/**
 * Helper cung cấp phản hồi xúc giác nhẹ (best-effort) khi nhận diện thao tác nhấn đúp phím âm lượng
 * trong chế độ tắt màn hình bỏ túi.
 */
class TtsHapticFeedbackHelper(
    context: Context,
) {
    private val appContext: Context = context.applicationContext

    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? by lazy {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator
            } else {
                appContext.getSystemService(Vibrator::class.java)
            }
        } catch (e: Exception) {
            Timber.w(e, "Failed to obtain system Vibrator")
            null
        }
    }

    fun vibrateDoublePressFeedback() {
        try {
            val vib = vibrator ?: return
            if (!vib.hasVibrator()) return
            val effect =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                } else {
                    VibrationEffect.createOneShot(40L, VibrationEffect.DEFAULT_AMPLITUDE)
                }
            vib.vibrate(effect)
        } catch (e: Exception) {
            // Haptic feedback is a non-critical auxiliary cue; log warning without disrupting TTS playback.
            Timber.w(e, "Failed to trigger double-press haptic feedback")
        }
    }
}
